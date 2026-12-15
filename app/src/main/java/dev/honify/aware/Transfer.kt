package dev.honify.aware

import android.net.Uri
import android.util.JsonWriter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.time.ZoneId
import java.util.zip.*

private val localProviders = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")
private fun checkLocal(uri: Uri) {
    require(uri.scheme == "content" && uri.authority in localProviders) {
        "Choose Internal storage or Downloads in the system file picker."
    }
}

fun Journal.backup(stream: OutputStream) {
    val c = requireNotNull(coverage()) { "No recorded history yet" }
    DataOutputStream(BufferedOutputStream(GZIPOutputStream(stream))).use { out ->
        out.writeUTF("Aware/1")
        out.writeLong(c.installed)
        out.writeLong(c.first)
        out.writeLong(c.synced)
        entries(0).forEach {
            out.writeByte(1)
            out.writeLong(it.time)
            out.writeUTF(it.kind)
            out.writeUTF(it.pkg)
            out.writeUTF(it.activity)
        }
        history().forEach {
            out.writeByte(2)
            out.writeUTF(it.name)
            out.writeLong(it.first)
            out.writeLong(it.last)
            out.writeLong(it.duration)
            out.writeInt(it.bucket)
        }
        gaps().forEach {
            out.writeByte(3)
            out.writeLong(it.first)
            out.writeLong(it.last)
            out.writeUTF(it.reason)
        }
        out.writeByte(0)
    }
}

fun AwareDb.restore(stream: InputStream) {
    val dao = journal()
    DataInputStream(BufferedInputStream(GZIPInputStream(stream))).use { input ->
        require(input.readUTF() == "Aware/1") { "Unsupported backup" }
        val installed = input.readLong()
        val first = input.readLong()
        val synced = input.readLong()
        val now = System.currentTimeMillis()
        require(installed in 1..synced && first in 1..synced && synced <= now)
        runInTransaction {
            val current = dao.coverage()
            val batch = mutableListOf<Entry>()
            while (true) {
                when (input.readUnsignedByte()) {
                    0 -> break
                    1 -> {
                        val entry = Entry(input.readLong(), input.readUTF(), input.readUTF(), input.readUTF())
                        require(entry.time in 0..synced && !entry.pkg.startsWith("@"))
                        entry.signal()
                        batch.add(entry)
                        if (batch.size == 1000) { dao.append(batch); batch.clear() }
                    }
                    2 -> {
                        val h = Historical(input.readUTF(), input.readLong(), input.readLong(), input.readLong(), input.readInt())
                        require(h.first >= 0 && h.last >= h.first && h.duration >= 0 && h.bucket in 0..3)
                        dao.archive(listOf(h))
                    }
                    3 -> dao.gap(Gap(input.readLong(), input.readLong(), input.readUTF()))
                    else -> error("Invalid backup record")
                }
            }
            require(input.read() == -1) { "Invalid backup checksum or trailing data" }
            dao.append(batch)
            if (current != null && current.first > synced) {
                dao.append(listOf(Entry(synced, "SHUTDOWN")))
                dao.gap(Gap(synced, current.first, "Between devices or installations"))
            }
            val until = maxOf(synced, current?.synced ?: 0L)
            dao.rebuild(0, until)
            dao.saveCoverage(Coverage(installed = minOf(installed, current?.installed ?: installed),
                first = minOf(first, current?.first ?: first), synced = until, zone = ZoneId.systemDefault().id))
        }
    }
}

private fun Journal.export(stream: OutputStream, json: Boolean) {
    stream.bufferedWriter().use { out ->
        val writer = if (json) JsonWriter(out).beginArray() else null
        if (!json) out.write("type,package,start_epoch_ms,end_epoch_ms,duration_ms,state\n")
        fun row(type: String, name: String, first: Long, last: Long, ms: Long, state: String) {
            if (writer != null) writer.beginObject().name("type").value(type).name("package").value(name)
                .name("startEpochMs").value(first).name("endEpochMs").value(last)
                .name("durationMs").value(ms).name("state").value(state).endObject()
            else out.write(listOf(type, name, first, last, ms, state).joinToString(",") {
                val value = it.toString().replace("\"", "\"\"")
                val safe = if (value.firstOrNull() in listOf('=', '+', '-', '@')) "'$value" else value
                "\"$safe\""
            } + "\n")
        }
        period(0, Long.MAX_VALUE).forEach {
            val type = when(it.name) { PHONE -> "screen"; UNLOCK -> "unlock"; else -> "app" }
            row(type, it.name.takeUnless { n -> n.startsWith("@") }.orEmpty(), it.start, it.end, it.end - it.start, it.state)
        }
        history().forEach { row("historical", it.name, it.first, it.last, it.duration, "bucket-${it.bucket}") }
        gaps().forEach { row("coverage", "", it.first, it.last, 0, it.reason) }
        writer?.endArray()?.flush()
    }
}

@Composable fun TransferPanel(app: Aware) {
    var message by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    val scope = rememberCoroutineScope()
    fun execute(uri: Uri?, format: String) {
        if (uri == null) return
        scope.launch {
            message = "Working…"
            message = try {
                withContext(Dispatchers.IO) {
                    checkLocal(uri)
                    app.writes.withLock {
                        val resolver = app.contentResolver
                        if (format == "restore") checkNotNull(resolver.openInputStream(uri)).use { app.db.restore(it) }
                        else checkNotNull(resolver.openOutputStream(uri, "wt")).use {
                            if (format == "aware") app.dao.backup(it) else app.dao.export(it, format == "json")
                        }
                    }
                    if (format == "restore" && app.allowed()) app.collect()
                }
                if (format == "restore") "History merged" else "Saved on this device"
            } catch (e: Exception) { "Could not finish • ${e.message ?: "Invalid file"}" }
        }
    }
    val backup = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { execute(it,"aware") }
    val csv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { execute(it,"csv") }
    val json = rememberLauncherForActivityResult(CreateDocument("application/json")) { execute(it,"json") }
    val restore = rememberLauncherForActivityResult(OpenDocument()) { restoreUri = it }
    Panel {
        Label("Local files")
        Caption("Use Internal storage or Downloads. Files contain private usage history in readable form. Keep them safe.")
        TextButton(onClick = { backup.launch("Aware-${System.currentTimeMillis()}.aware") }) { Text("Save backup") }
        TextButton(onClick = { restore.launch(arrayOf("*/*")) }) { Text("Restore backup") }
        TextButton(onClick = { csv.launch("Aware.csv") }) { Text("Export CSV") }
        TextButton(onClick = { json.launch("Aware.json") }) { Text("Export JSON") }
        Caption(message)
    }
    if (restoreUri != null) AlertDialog(onDismissRequest = { restoreUri = null }, title = { Text("Merge this backup?") },
        text = { Text("Use only your own Aware backups. Matching events are imported once. Use backups from one phone at a time.") },
        confirmButton = { TextButton(onClick = { execute(restoreUri,"restore"); restoreUri = null }) { Text("Merge") } },
        dismissButton = { TextButton(onClick = { restoreUri = null }) { Text("Cancel") } })
}

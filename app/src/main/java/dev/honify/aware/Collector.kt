package dev.honify.aware

import android.app.*
import android.app.usage.*
import android.app.usage.UsageEvents.Event
import android.content.Context
import android.os.Process
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import java.time.ZoneId

val Context.aware get() = applicationContext as Aware
fun Context.allowed() = getSystemService(AppOpsManager::class.java)
    .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED

class Aware : Application() {
    val db by lazy { Room.databaseBuilder(this, AwareDb::class.java, "aware.db").build() }
    val dao get() = db.journal()
    val prefs by lazy { getSharedPreferences("aware", MODE_PRIVATE) }
    val focus by lazy { FocusStore(this) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val writes = Mutex()
    val status = MutableStateFlow("Waiting for usage access")
    val service = MutableStateFlow(false)
    val popupStatus by lazy { MutableStateFlow(prefs.getString("popup", null) ?: "No popup yet") }
    fun reportPopup(message: String) {
        val value = System.currentTimeMillis().date("HH:mm:ss") + " • " + message
        popupStatus.value = value
        prefs.edit().putString("popup", value).apply()
    }
    @Volatile var latest: Snapshot? = null
    val overlayEnabled get() = prefs.getBoolean("enabled", false)

    suspend fun collect(extra: List<Entry> = emptyList()): Boolean = withContext(Dispatchers.IO) {
        writes.withLock {
            if (!allowed()) {
                status.value = "Usage access unavailable"
                if (!prefs.contains("lost")) prefs.edit().putLong("lost", System.currentTimeMillis()).apply()
                return@withLock false
            }
            try {
                val now = System.currentTimeMillis()
                val old = dao.coverage()
                val start = old?.let { (it.synced - 10 * 60_000).coerceAtLeast(0) } ?: 0L
                val manager = getSystemService(UsageStatsManager::class.java)
                if (old == null) status.value = "Importing Android history…"
                val events = manager.queryEvents(start, now) ?: error("Android usage history is unavailable")
                val rows = readEvents(events)
                val earliest = rows.minOfOrNull { it.time } ?: now
                val first = old?.first ?: earliest
                // Without a fresh display signal, do not extend an orphaned session through a long outage.
                val stale = old != null && now - old.synced > DAY &&
                    rows.none { it.time >= old.synced && it.time <= old.synced + DAY }
                val archive = if (old == null) manager.historical(now) else emptyList()
                val lost = prefs.getLong("lost", 0)
                val gaps = mutableListOf<Gap>()
                if (old != null && stale) {
                    val next = rows.firstOrNull { it.time > old.synced }?.time ?: now
                    gaps += Gap(old.synced, next, "No retained events — coverage uncertain")
                    rows.add(0, Entry(old.synced, "GAP"))
                }
                if (old != null && lost > 0) gaps += Gap(lost, now, "Access interrupted • recovered available events")
                if (old != null && now < old.synced) error("Clock moved backwards. Review system time.")
                val coverage = Coverage(installed = old?.installed ?: now, first = first, synced = now,
                    zone = ZoneId.systemDefault().id)
                check(allowed()) { "Usage access revoked" }
                db.runInTransaction {
                    dao.append(rows + extra)
                    if (archive.isNotEmpty()) dao.archive(archive)
                    gaps.forEach(dao::gap)
                    dao.rebuild(start, now)
                    dao.saveCoverage(coverage)
                }
                prefs.edit().remove("lost").apply()
                status.value = "Up to date"
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.value = "Sync paused • " + (e.message ?: e.javaClass.simpleName)
                false
            }
        }
    }
}

private fun readEvents(events: UsageEvents): MutableList<Entry> {
    val rows = mutableListOf<Entry>()
    val e = Event()
    while (events.hasNextEvent()) {
        events.getNextEvent(e)
        val kind = when (e.eventType) {
            Event.SCREEN_INTERACTIVE -> Kind.ON
            Event.SCREEN_NON_INTERACTIVE -> Kind.OFF
            Event.KEYGUARD_HIDDEN -> Kind.UNLOCKED
            Event.KEYGUARD_SHOWN -> Kind.LOCK
            Event.DEVICE_STARTUP -> Kind.BOOT
            Event.DEVICE_SHUTDOWN -> Kind.SHUTDOWN
            Event.ACTIVITY_RESUMED -> Kind.RESUME
            Event.ACTIVITY_PAUSED, Event.ACTIVITY_STOPPED -> Kind.PAUSE
            else -> continue
        }
        val app = kind == Kind.RESUME || kind == Kind.PAUSE
        rows.add(Entry(e.timeStamp, kind.name, if (app) e.packageName ?: continue else "",
            if (app) e.className.orEmpty().hashCode().toString() else ""))
    }
    return rows
}

private fun UsageStatsManager.historical(now: Long): List<Historical> {
    // Android expands requests to full buckets. Preserve the bounds, never add different granularities.
    return (UsageStatsManager.INTERVAL_DAILY..UsageStatsManager.INTERVAL_YEARLY).flatMap { bucket ->
        val apps = queryUsageStats(bucket, 0, now).orEmpty().filter { it.totalTimeInForeground > 0 }
            .map { Historical(it.packageName, it.firstTimeStamp, it.lastTimeStamp, it.totalTimeInForeground, bucket) }
        val screen = queryEventStats(bucket, 0, now).orEmpty()
            .filter { it.eventType == Event.SCREEN_INTERACTIVE && it.totalTime > 0 }
            .map { Historical("@interactive", it.firstTimeStamp, it.lastTimeStamp, it.totalTime, bucket) }
        apps + screen
    }
}

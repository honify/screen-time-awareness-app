package dev.honify.aware

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

val Ink = Color(0xFF0C1116)
val Slate = Color(0xFF172028)
val Mint = Color(0xFF90E5CB)
val Amber = Color(0xFFF4C190)
val Muted = Color(0xFFA8B7C3)

@Composable fun AwareTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Mint, onPrimary = Ink, background = Ink,
        surface = Ink, surfaceContainer = Slate, secondary = Amber, onSurfaceVariant = Muted), content = content)
}

fun Long.duration(): String = when {
    this >= HOUR -> "%,dh %02dm".format(this / HOUR, this / 60000 % 60)
    this >= 60000 -> "%dm %02ds".format(this / 60000, this / 1000 % 60)
    else -> "${this / 1000}s"
}
fun Long.date(pattern: String = "d MMM yyyy"): String =
    local(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern))

data class Summary(val rows: List<Ranked>) {
    val apps = rows.filterNot { it.name.startsWith("@") }
    val screen = rows.find { it.name == PHONE }?.duration ?: 0L
    val unlocks = rows.find { it.name == UNLOCK }?.count ?: 0
    val launches = apps.sumOf { it.count }
}

data class Snapshot(val today: Summary, val life: Summary, val yesterday: Long?, val coverage: Coverage,
                    val gaps: Boolean) {
    val daily get() = (life.screen * DAY.toDouble() / (coverage.synced - coverage.first).coerceAtLeast(DAY)).toLong()
}

fun Aware.summaries() = dao.changes().filterNotNull().map { c ->
    val z = ZoneId.systemDefault()
    val now = c.synced
    val start = now.local(z).toLocalDate().millis(z)
    val yesterday = yesterdayToNow(now, z)
    val gaps = dao.gaps()
    val prev = if (c.first <= yesterday.start && gaps.none { it.last >= yesterday.start && it.first < now })
        Summary(dao.rank(yesterday.start, yesterday.end)).screen else null
    Snapshot(Summary(dao.rank(start, now + 1)), Summary(dao.rank(0, now + 1)), prev, c, gaps.isNotEmpty())
}.onEach { latest = it }.flowOn(Dispatchers.IO)

@Composable fun Caption(value: String, color: Color = Muted) {
    Text(value, fontSize = 13.sp, color = color, lineHeight = 18.sp)
}
@Composable fun Label(value: String) {
    Text(value.uppercase(), color = Mint, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 1.6.sp)
}
@Composable fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Slate).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
}
@Composable fun WideButton(text: String, click: () -> Unit) {
    Button(onClick = click, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

private data class Branding(val title: String, val icon: ImageBitmap?)
@Composable fun AppRow(row: Ranked, max: Long = 0, click: (() -> Unit)? = null) {
    val pm = LocalContext.current.packageManager
    val info by produceState(Branding(row.name, null), row.name) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val ai = pm.getApplicationInfo(row.name, 0)
                Branding(ai.loadLabel(pm).toString(), ai.loadIcon(pm).toBitmap(72, 72).asImageBitmap())
            }.getOrDefault(Branding(row.name, null))
        }
    }
    Column(if (click != null) Modifier.clickable(onClick = click).padding(vertical = 9.dp) else Modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 27.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = info.icon
            if (icon != null) Image(icon, null, Modifier.size(21.dp))
            else Box(Modifier.size(20.dp).background(Muted.copy(alpha = .25f), CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(info.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            Text(row.duration.duration(), fontSize = 14.sp, color = Mint)
        }
        if (max > 0) {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).background(Slate)) {
                Box(Modifier.fillMaxWidth((row.duration.toFloat()/max).coerceIn(0f,1f)).fillMaxHeight().background(Mint))
            }
        }
    }
}

@Composable fun Comparison(s: Snapshot) {
    val delta = s.yesterday?.let { s.today.screen - it }
    when {
        delta == null -> Caption("Yesterday at this time unavailable")
        abs(delta) < 60_000 -> Caption("Within a minute of yesterday at this time")
        else -> Caption(abs(delta).duration() + (if (delta > 0) " more" else " less") +
            " than yesterday at this time", if (delta > 0) Amber else Mint)
    }
}

@Composable fun UnlockDashboard(app: Aware, dismiss: () -> Unit) {
    val data by remember(app) { app.summaries() }.collectAsState(app.latest)
    val zone = ZoneId.systemDefault()
    val current = data?.takeIf {
        it.coverage.zone == zone.id && it.coverage.synced.local(zone).toLocalDate() == LocalDate.now(zone)
    }
    DashboardContent(current, dismiss)
}

@Composable fun DashboardContent(data: Snapshot?, dismiss: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = Ink) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 22.dp, vertical = 14.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (data == null) Caption("Reading your on-device history…")
                else {
                    val today = data.today
                    val life = data.life
                    Label("Today")
                    Text(today.screen.duration(), fontSize = 42.sp, fontWeight = FontWeight.Medium)
                    Caption("${today.unlocks} unlocks    ·    ${today.launches} app launches")
                    Comparison(data)
                    today.apps.take(5).forEach { key("today", it.name) { AppRow(it) } }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Slate)
                    Label("Recorded lifetime")
                    Text("%,.1f hours".format(life.screen / HOUR.toDouble()), fontSize = 29.sp)
                    Text("${life.screen / DAY} complete days of your life", color = Amber, fontSize = 17.sp)
                    Caption("${life.unlocks} unlocks   ·   ${life.launches} launches   ·   ${data.daily.duration()}/day")
                    life.apps.take(5).forEach { key("life", it.name) { AppRow(it) } }
                    Caption("Since ${data.coverage.first.date()}  ·  Tracking from ${data.coverage.installed.date()}" +
                        if (data.gaps) " • gaps" else "")
                }
            }
            Text("What are you opening your phone for right now?", Modifier.fillMaxWidth().padding(vertical = 12.dp),
                fontSize = 18.sp, textAlign = TextAlign.Center, lineHeight = 23.sp)
            WideButton("Continue", dismiss)
        }
    }
}

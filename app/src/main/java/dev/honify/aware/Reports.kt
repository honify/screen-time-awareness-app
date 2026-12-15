package dev.honify.aware

import android.app.DatePickerDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.time.*
import kotlin.math.*

private val filters = listOf("Today", "Yesterday", "7 days", "30 days", "This month", "This year", "Lifetime", "Custom")
private data class Detail(val sessions: List<Span>, val totals: Totals, val trend: List<Long>,
    val unlocks: List<Long>, val hours: List<Long>, val ranking: Summary, val step: Int)

private fun Journal.details(range: Window, name: String, z: ZoneId): Detail {
    val rows = period(range.start, range.end, if (name == PHONE) "" else name).map { it.span() }
    val sessions = rows.filter { it.name == name && range.overlap(it) > 0 }
    val first = range.start.local(z).toLocalDate()
    val days = (range.end - 1).local(z).toLocalDate().toEpochDay() - first.toEpochDay() + 1
    val step = ceil(days / 42.0).toInt().coerceAtLeast(1)
    val buckets = (0L until days step step.toLong()).map {
        Window(max(range.start, first.plusDays(it).millis(z)), min(range.end, first.plusDays(it + step).millis(z)))
    }
    val counts = rows.filter { it.name == UNLOCK }
    return Detail(sessions, measure(rows, range, name),
        buckets.map { w -> sessions.sumOf { w.overlap(it) } },
        buckets.map { w -> counts.count { it.start in w }.toLong() }, distribution(sessions, range, name, z),
        Summary(rank(range.start, range.end)), step)
}

@Composable fun ReportPage(app: Aware, tab: Int, pkg: String?, select: (String) -> Unit, archive: () -> Unit) {
    val data by remember(app) { app.summaries() }.collectAsState(null)
    val snap = data ?: return Caption("Waiting for recorded history…")
    val z = ZoneId.systemDefault()
    val now = snap.coverage.synced
    val today = now.local(z).toLocalDate()
    var filter by rememberSaveable { mutableIntStateOf(2) }
    var a by rememberSaveable { mutableLongStateOf(today.minusDays(6).toEpochDay()) }
    var b by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val index = when { pkg != null || tab == 1 -> 6; tab == 0 -> 0; else -> filter }
    val start = when(index) {
        0 -> today
        1 -> today.minusDays(1)
        2 -> today.minusDays(6)
        3 -> today.minusDays(29)
        4 -> today.withDayOfMonth(1)
        5 -> today.withDayOfYear(1)
        6 -> snap.coverage.first.local(z).toLocalDate()
        else -> LocalDate.ofEpochDay(a)
    }
    val last = when(index) { 1 -> start; 7 -> LocalDate.ofEpochDay(b); else -> today }
    val calendar = calendarRange(start, last, z)
    val range = Window(calendar.start, min(calendar.end, now + 1))
    val name = pkg ?: PHONE
    val context = LocalContext.current
    fun choose(date: LocalDate, next: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, y, m, d -> next(LocalDate.of(y,m+1,d)) },
            date.year, date.monthValue-1, date.dayOfMonth).apply { datePicker.maxDate = now }.show()
    }
    val detail by produceState<Detail?>(null, range, name) {
        value = null
        value = withContext(Dispatchers.IO) { app.dao.details(range, name, z) }
    }
    key(index, pkg, a, b) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 28.dp)) {
            item {
                if (tab == 2 && pkg == null) Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    filters.forEachIndexed { i, label ->
                        FilterChip(selected = i == index, onClick = {
                            if (i == 7) choose(LocalDate.ofEpochDay(a)) { first ->
                                choose(today) { end ->
                                    a = min(first.toEpochDay(), end.toEpochDay())
                                    b = max(first.toEpochDay(), end.toEpochDay())
                                    filter = 7
                                }
                            } else filter = i
                        }, label = { Text(label) })
                    }
                }
                Text(if (pkg == null) filters[index] else "App lifetime", fontSize = 30.sp)
                Caption("${start.millis(z).date()} – ${last.millis(z).date()}")
            }
            val report = detail
            if (report != null && range.end > snap.coverage.first) {
                val t = report.totals
                item {
                    Panel {
                        if (pkg != null) AppRow(Ranked(pkg, t.duration, t.count))
                        Label(if (pkg == null) "Unlocked screen time" else "Foreground time")
                        Text(t.duration.duration(), fontSize = 38.sp)
                        if (index == 0) Comparison(snap)
                        if (index == 6) {
                            Text("${t.days} complete days of your life", fontSize = 20.sp, color = Amber)
                            Caption("%,d min  ·  %,.2f hours  ·  %.2f weeks".format(t.duration/60000, t.duration / HOUR.toDouble(), t.weeks))
                            val elapsed = now - snap.coverage.first
                            t.percentage(elapsed)?.let { Caption("%.2f%% of elapsed recorded period".format(it)) }
                            val daily = (t.duration * DAY.toDouble() / elapsed.coerceAtLeast(DAY)).toLong()
                            Caption("Daily average  ·  ${daily.duration()}")
                            Caption("Tracking started ${snap.coverage.installed.date()}\nDetailed records from ${snap.coverage.first.date()}")
                        }
                        if (pkg == null) Caption("${report.ranking.unlocks} unlocks   ·   ${t.launches} inferred launches")
                        else Caption("${t.launches} inferred launches")
                        Caption("${t.count} sessions   ·   ${t.average.duration()} average   ·   ${t.longest.duration()} longest")
                        if (t.intervals.isNotEmpty()) Caption("Average between unlocks  ·  ${t.intervals.average().toLong().duration()}")
                        if (snap.gaps || (index != 6 && range.start < snap.coverage.first))
                            Caption("Partial coverage. Missing periods can lower totals.", Amber)
                    }
                }
                item { Chart("By hour", report.hours, "00:00", "23:00", Mint) }
                if (report.trend.size > 1) item {
                    Chart("Trend • ${report.step}d per bar", report.trend, start.toString(), last.toString(), Mint)
                }
                if (pkg == null) {
                    item {
                        val hourly = report.unlocks.size == 1
                        val values = if (hourly) unlockHours(app, range, z) else report.unlocks
                        Chart("Phone unlocks", values, if (hourly) "00:00" else start.toString(),
                            if (hourly) "23:00" else last.toString(), Amber, true)
                    }
                    item { Label("Apps • tap for lifetime history") }
                    val apps = report.ranking.apps
                    items(apps) { row -> AppRow(row, apps.first().duration) { select(row.name) } }
                }
                item { TextButton(onClick = archive) { Text("View imported Android summaries") } }
                item { Label(if (pkg == null) "Phone sessions" else "App sessions") }
                items(report.sessions) {
                    val left = max(it.start, range.start)
                    val right = min(it.end, range.end)
                    Caption("${left.date("d MMM HH:mm:ss")} – ${right.date("d MMM HH:mm:ss")}\n${(right-left).duration()}  ·  ${it.state}")
                }
                if (pkg == null) {
                    item { Label("Time between unlocks") }
                    items(t.intervals.reversed()) { Caption(it.duration()) }
                }
            } else if (range.end <= snap.coverage.first) item {
                Caption("No detailed records for these dates. Android may have retained summaries.")
                TextButton(onClick = archive) { Text("View imported Android summaries") }
            } else item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
    }
}

@Composable private fun unlockHours(app: Aware, range: Window, zone: ZoneId): List<Long> {
    val hours by produceState(List(24) { 0L }, range) {
        value = withContext(Dispatchers.IO) {
            val result = LongArray(24)
            app.dao.period(range.start, range.end, UNLOCK).forEach { result[it.start.local(zone).hour]++ }
            result.toList()
        }
    }
    return hours
}

@Composable private fun Chart(title: String, bars: List<Long>, left: String, right: String, tint: Color, count: Boolean = false) {
    val peak = bars.maxOrNull() ?: 0L
    Panel {
        Text(title, fontSize = 18.sp)
        Caption("Peak  ·  " + if (count) peak.toString() else peak.duration())
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val step = size.width / bars.size.coerceAtLeast(1)
            bars.forEachIndexed { i, v ->
                val h = size.height * v.toFloat() / peak.coerceAtLeast(1)
                drawRoundRect(if (v > 0) tint else Muted.copy(alpha = .25f),
                    Offset(i*step, size.height - max(h,2f)), Size(step*.74f,max(h,2f)), CornerRadius(4f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Caption(left); Caption(right) }
    }
}

@Composable fun HistoryPage(app: Aware, pkg: String?) {
    val rows by produceState(emptyList<Historical>(), pkg) {
        value = withContext(Dispatchers.IO) { app.dao.history().filter { pkg == null || it.name == pkg } }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Android summaries", fontSize = 28.sp)
            Caption("Imported at setup. Periods can overlap. Interactive time includes lock screens. These summaries stay separate from recorded lifetime totals.", Amber)
            if (rows.isEmpty()) Caption("No available summaries.")
        }
        items(rows) { h ->
            val label = listOf("Daily","Weekly","Monthly","Yearly").getOrNull(h.bucket).orEmpty()
            Caption("$label   ·   ${h.first.date()} – ${h.last.date()}")
            if (h.name == "@interactive") Text("Interactive  ·  ${h.duration.duration()}")
            else AppRow(Ranked(h.name,h.duration,0))
        }
    }
}

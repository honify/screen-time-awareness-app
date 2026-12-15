package dev.honify.aware

import android.app.TimePickerDialog
import android.content.Intent
import android.os.SystemClock
import android.provider.Telephony
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.*
import java.time.*

private fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

@Composable private fun Countdown(left: () -> Long) {
    var seconds by remember { mutableLongStateOf(0) }
    LaunchedEffect(left) {
        while (true) {
            seconds = (left().coerceAtLeast(0) + 999) / 1000
            if (seconds == 0L) break
            delay(500)
        }
    }
    Text("%02d:%02d".format(seconds / 60, seconds % 60), fontSize = 46.sp, color = Mint)
}

@Composable fun BreakScreen(app: Aware, block: Block, leave: (Intent) -> Unit, proceed: () -> Unit) {
    val data by remember(app) { app.summaries() }.collectAsState(app.latest)
    val today = LocalDate.now()
    val summary = data?.takeIf { it.coverage.synced.local(ZoneId.systemDefault()).toLocalDate() == today }?.today
    Surface(Modifier.fillMaxSize(), color = Ink) {
        Column(Modifier.safeDrawingPadding().padding(24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Label(if (block.night) "Aware   /   Quiet hours" else "Aware   /   Phone break")
            Text(if (block.night) "Time to switch off" else "Give yourself a moment", fontSize = 28.sp)
            if (block.night) {
                Text("Until " + block.until.date("HH:mm"), color = Mint, fontSize = 42.sp)
                Caption("This app is paused for the night.")
            } else {
                Countdown { block.until - System.currentTimeMillis() }
                Caption("Remaining in your break  •  Checking again won’t restart it.")
            }
            Panel {
                Label("Today")
                if (summary != null) {
                    Text(summary.screen.duration(), fontSize = 27.sp)
                    Caption("${summary.unlocks} unlocks   ·   ${summary.launches} app launches")
                }
                if (!block.night) Caption("${app.focus.attempts(today.toString())} early checks today", Amber)
            }
            Text("What are you opening your phone for right now?", fontSize = 19.sp)
            WideButton("Go home") { leave(homeIntent()) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ leave(Intent(Intent.ACTION_DIAL)) }, Modifier.weight(1f)) { Text("Phone") }
                OutlinedButton({
                    val sms = Telephony.Sms.getDefaultSmsPackage(app)?.let { app.packageManager.getLaunchIntentForPackage(it) }
                    leave(sms ?: Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING))
                }, Modifier.weight(1f)) { Text("Messages") }
            }
            if (block.mindful) {
                var ready by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { delay(10_000); ready = true }
                TextButton(onClick = proceed, enabled = ready) {
                    Text(if (ready) "End this break" else "Pause for 10 seconds…")
                }
            }
        }
    }
}

@Composable fun FocusPage(app: Aware, settings: () -> Unit) {
    val store = app.focus
    val rules by store.rules.collectAsState()
    val running by app.service.collectAsState()
    val timer by store.timer.collectAsState()
    val context = LocalContext.current
    var picker by remember { mutableStateOf<Boolean?>(null) }
    val nightPicker = picker
    if (nightPicker != null) {
        val chosen = if (nightPicker) rules.blocked else rules.allowed
        PackagePicker(app, nightPicker, chosen, { picker = null }) { packages ->
            store.save(if (nightPicker) rules.copy(blocked = packages) else rules.copy(allowed = packages))
        }
    }
    fun choose(start: Boolean) {
        val at = if (start) rules.start else rules.end
        TimePickerDialog(context, { _, h, m ->
            val time = h * 60 + m
            store.save(if (start) rules.copy(start = time) else rules.copy(end = time))
        }, at / 60, at % 60, true).show()
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Focus", fontSize = 30.sp)
        if (!running) {
            Caption("Focus is inactive. Enable the unlock dashboard and both access permissions.", Amber)
            WideButton("Open settings", settings)
        } else if (timer.resting && rules.mode != FocusMode.Off) {
            Label("Break remaining")
            Countdown { timer.deadline(rules) - SystemClock.elapsedRealtime() }
        }
        Panel {
            Label("Between sessions")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FocusMode.entries.forEach { mode ->
                    FilterChip(rules.mode == mode, { store.save(rules.copy(mode = mode)) }, { Text(mode.name) })
                }
            }
            Caption(when (rules.mode) {
                FocusMode.Off -> "Choose Strict for a break with no skip button. Mindful allows you to continue after 10 seconds."
                FocusMode.Mindful -> "Unlock early and pause for 10 seconds before you can end your break."
                FocusMode.Strict -> "Only calls, SMS, essential system functions, Aware and your exceptions stay available during a break."
            })
            Text("Phone-free interval  ·  ${rules.minutes} min")
            Minutes(listOf(5, 10, 15, 20, 30, 45, 60, 90, 120), rules.minutes) {
                store.save(rules.copy(minutes = it))
            }
            Caption("Starts when you switch the screen off. An early unlock won’t extend your break. Swipe for longer intervals.")
            Text("Maximum session")
            Minutes(listOf(0, 5, 10, 15, 20, 30, 45, 60), rules.sessionLimit) {
                store.save(rules.copy(sessionLimit = it))
            }
            Caption("A session limit starts a break even if the screen stays on.")
            OutlinedButton({ picker = false }) { Text("Extra allowed apps  ·  ${rules.allowed.size}") }
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Quiet hours")
                Spacer(Modifier.weight(1f))
                Switch(rules.night, { store.save(rules.copy(night = it)) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ choose(true) }, Modifier.weight(1f)) { Text("From " + clock(rules.start)) }
                OutlinedButton({ choose(false) }, Modifier.weight(1f)) { Text("To " + clock(rules.end)) }
            }
            Row(Modifier.fillMaxWidth()) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { index, label ->
                    val day = index + 1
                    val on = day in rules.days
                    TextButton({
                        if (!on || rules.days.size > 1)
                            store.save(rules.copy(days = if (on) rules.days - day else rules.days + day))
                    }, Modifier.weight(1f), contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.textButtonColors(containerColor = if (on) Mint else Ink,
                            contentColor = if (on) Ink else Muted)) { Text(label) }
                }
            }
            Caption(if (rules.start == rules.end) "All day on selected days, starting at " + clock(rules.start)
                else "Local time  ·  Select the days the schedule starts.")
            Text(if (rules.blocked == SOCIAL_APPS) "Instagram & Telegram" else "${rules.blocked.size} selected packages")
            Caption("Quiet hours take priority over your extra allowed apps, even when breaks are off. No skip button.")
            OutlinedButton({ picker = true }) { Text("Choose paused apps") }
            if (rules.blocked != SOCIAL_APPS) TextButton({
                store.save(rules.copy(blocked = SOCIAL_APPS))
            }) { Text("Reset to Instagram & Telegram") }
        }
        HabitPanel(app, rules.minutes)
        Caption("Aware covers apps after Android reports them. They may appear briefly or keep running underneath. Calls, protected screens and split screen can interrupt coverage. Websites and notification previews are unaffected.")
    }
}

@Composable private fun Minutes(values: List<Int>, selected: Int, choose: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { m ->
            FilterChip(selected == m, { choose(m) }, { Text(if (m == 0) "Unlimited" else "$m min") })
        }
    }
}

@Composable private fun HabitPanel(app: Aware, minutes: Int) {
    val coverage by remember { app.dao.changes() }.collectAsState(null)
    val day = LocalDate.now()
    val stats by produceState<CheckStats?>(null, coverage, day) {
        val now = coverage?.synced ?: return@produceState
        val start = day.millis(ZoneId.systemDefault())
        value = withContext(Dispatchers.IO) {
            checkStats(app.dao.period(start, now + 1, PHONE).map { it.span() }.filter { it.start >= start })
        }
    }
    Panel {
        Label("Checking habits today")
        Text("${app.focus.attempts(day.toString())} early unlocks", fontSize = 24.sp)
        Caption("Counts checks during an active break, including calls and messages.")
        stats?.let { s ->
            val count = s.gaps.size
            if (count > 0) {
                val met = s.met(minutes)
                Text("$met of $count gaps reached $minutes min  ·  ${met * 100 / count}%")
                Caption("Average ${s.gaps.average().toLong().duration()}  ·  Longest ${s.gaps.max().duration()}")
            }
            Caption("${s.quick} sessions under a minute  ·  Based on today’s recorded phone sessions, including time before Focus.")
        }
    }
}

private data class Choice(val pkg: String, val label: String)

@Composable private fun PackagePicker(app: Aware, night: Boolean, chosen: Set<String>,
                                      close: () -> Unit, save: (Set<String>) -> Unit) {
    val pm = app.packageManager
    var selected by remember { mutableStateOf(chosen) }
    var query by remember { mutableStateOf("") }
    val choices by produceState<List<Choice>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            val essential = app.essentials()
            val apps = pm.queryIntentActivities(launcherIntent(), 0).map {
                Choice(it.activityInfo.packageName, it.loadLabel(pm).toString())
            }.distinctBy { it.pkg }.filterNot { it.pkg in essential }
            val missing = chosen - apps.map { it.pkg }.toSet()
            apps.sortedBy { it.label.lowercase() } + missing.map { Choice(it, "Unavailable") }
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(if (night) "Quiet hours" else "Allowed during breaks") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search apps") })
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(choices.filter { it.label.contains(query, true) || it.pkg.contains(query, true) },
                        key = { it.pkg }) { choice ->
                        val pkg = choice.pkg
                        val checked = pkg in selected
                        Row(Modifier.fillMaxWidth().clickable {
                            selected = if (checked) selected - pkg else selected + pkg
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, pkg) {
                                value = withContext(Dispatchers.IO) {
                                    runCatching { pm.getApplicationIcon(pkg).toBitmap(72, 72).asImageBitmap() }.getOrNull()
                                }
                            }
                            icon?.let { Image(it, null, Modifier.size(24.dp)) }
                            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                Text(choice.label)
                                Caption(pkg)
                            }
                            Checkbox(checked, null)
                        }
                    }
                }
            }
        }, confirmButton = {
            TextButton({ save(selected); close() }, enabled = !night || selected.isNotEmpty()) { Text("Save") }
        }, dismissButton = { TextButton(close) { Text("Cancel") } })
}

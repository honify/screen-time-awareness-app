package dev.honify.aware

import android.app.usage.UsageEvents.Event
import android.app.usage.UsageStatsManager
import android.content.*
import android.os.SystemClock
import android.provider.Telephony
import android.telecom.TelecomManager
import kotlinx.coroutines.*
import java.time.ZoneId

fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
fun launcherIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

fun Context.essentials(): Set<String> = setOfNotNull(
    packageName, "android", "com.android.systemui", "com.android.settings", "com.android.server.telecom",
    "com.android.phone", "com.android.incallui", "com.samsung.android.incallui",
    "com.samsung.android.dialer", "com.android.dialer", "com.google.android.dialer",
    Telephony.Sms.getDefaultSmsPackage(this), getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
    homeIntent().resolveActivity(packageManager)?.packageName,
    Intent(Intent.ACTION_DIAL).resolveActivity(packageManager)?.packageName
)

// This reader never writes usage records. The journal and unlock gate stay independent.
private class FrontApp(private val app: Aware) {
    private val usage = app.getSystemService(UsageStatsManager::class.java)
    private var since = 0L
    private var current = ""
    private val essential = app.essentials()
    private val launchable = app.packageManager.queryIntentActivities(launcherIntent(), 0)
        .map { it.activityInfo.packageName }.toSet()

    fun read(now: Long, rules: FocusRules, until: Long, window: Window?): Block? {
        // Seed once, including apps already open at the scheduled start. Overlap subsequent
        // reads slightly because Android can publish a resume event after its timestamp.
        val events = usage.queryEvents(if (since == 0L) now - DAY else since, now + 1)
            ?: error("No usage events")
        val event = Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                Event.ACTIVITY_RESUMED -> current = event.packageName.orEmpty()
                Event.DEVICE_SHUTDOWN, Event.DEVICE_STARTUP -> current = ""
            }
        }
        since = now - 3000
        val exempt = current in essential || (current !in launchable && current !in rules.blocked)
        return rules.block(current, exempt, until, window, now)
    }
}

class FocusWatch(
    private val app: Aware, private val scope: CoroutineScope,
    private val unlocked: () -> Boolean, private val display: (Block?) -> Unit
) {
    private val store = app.focus
    private var watch: Job? = null

    fun stop() {
        watch?.cancel()
        watch = null
    }

    fun screenOff() {
        stop()
        store.update(store.timer.value.screenOff(SystemClock.elapsedRealtime(), store.rules.value))
    }

    fun resume() {
        stop()
        if (!unlocked()) return
        val rules = store.rules.value
        watch = scope.launch {
            var reader: FrontApp? = null
            while (isActive && unlocked()) {
                val now = System.currentTimeMillis()
                val elapsed = SystemClock.elapsedRealtime()
                val timer = store.timer.value.awake(elapsed, rules)
                store.update(timer)
                val due = timer.deadline(rules)
                val until = if (timer.resting) now + (due - elapsed) else 0L
                val window = rules.nextWindow(now, ZoneId.systemDefault())
                val active = timer.resting || (window != null && now in window)
                if (active) {
                    try {
                        val block = withContext(Dispatchers.IO) {
                            val probe = reader ?: FrontApp(app).also { reader = it }
                            probe.read(now, rules, until, window)
                        }
                        if (!unlocked()) return@launch
                        display(block)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RuntimeException) {
                        display(null)
                        app.reportPopup("Focus unavailable • " + e.javaClass.simpleName)
                        delay(5000)
                        continue
                    }
                } else {
                    display(null)
                    reader = null
                }
                // Outside a restriction, sleep until the next boundary or a system event.
                val boundary = listOfNotNull(
                    due.takeIf { it > elapsed }?.minus(elapsed),
                    window?.let { (if (now in it) it.end else it.start) - now },
                    if (active) 600L else null
                ).minOrNull() ?: return@launch
                delay((boundary - (SystemClock.elapsedRealtime() - elapsed)).coerceAtLeast(100))
            }
        }
    }
}

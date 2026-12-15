package dev.honify.aware

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow

class FocusStore(context: Context) {
    private val prefs = context.getSharedPreferences("focus", Context.MODE_PRIVATE)
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    val rules = MutableStateFlow(FocusRules(
        mode = FocusMode.valueOf(prefs.getString("mode", null) ?: FocusMode.Off.name),
        minutes = prefs.getInt("minutes", 15),
        sessionLimit = prefs.getInt("limit", 0),
        allowed = prefs.getStringSet("allowed", null).orEmpty(),
        night = prefs.getBoolean("night", false),
        start = prefs.getInt("start", 1320),
        end = prefs.getInt("end", 420),
        days = prefs.getStringSet("days", null)?.map { it.toInt() }?.toSet() ?: (1..7).toSet(),
        blocked = prefs.getStringSet("blocked", null) ?: SOCIAL_APPS
    ))

    fun save(r: FocusRules) {
        prefs.edit().putString("mode", r.mode.name).putInt("minutes", r.minutes)
            .putInt("limit", r.sessionLimit).putStringSet("allowed", r.allowed)
            .putBoolean("night", r.night).putInt("start", r.start).putInt("end", r.end)
            .putStringSet("days", r.days.map { it.toString() }.toSet())
            .putStringSet("blocked", r.blocked).apply()
        if (r.mode == FocusMode.Off) update(FocusTimer())
        rules.value = r
    }

    // Elapsed time survives wall clock adjustments. Only carry a break across boots.
    val timer = MutableStateFlow(when {
        boot >= 0 && prefs.getInt("boot", -2) == boot ->
            FocusTimer(prefs.getLong("since", 0), prefs.getBoolean("resting", false))
        prefs.getBoolean("resting", false) -> {
            val age = (System.currentTimeMillis() - prefs.getLong("wall", 0)).coerceAtLeast(0)
            FocusTimer(SystemClock.elapsedRealtime() - age, true)
        }
        else -> FocusTimer()
    })

    fun update(next: FocusTimer) {
        if (next == timer.value) return
        prefs.edit().putLong("since", next.since).putInt("boot", boot)
            .putLong("wall", System.currentTimeMillis() - SystemClock.elapsedRealtime() + next.since)
            .putBoolean("resting", next.resting).apply()
        timer.value = next
    }

    fun recordUnlock(day: String, early: Boolean) {
        val count = attempts(day)
        prefs.edit().putString("day", day).putInt("early", count + if (early) 1 else 0).apply()
    }

    fun attempts(day: String): Int = if (prefs.getString("day", null) == day) prefs.getInt("early", 0) else 0
}

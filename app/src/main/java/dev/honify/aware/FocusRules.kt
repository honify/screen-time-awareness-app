package dev.honify.aware

import java.time.*

const val MINUTE = 60_000L
val SOCIAL_APPS = setOf("com.instagram.android", "com.instagram.lite", "org.telegram.messenger",
    "org.telegram.messenger.web", "org.thunderdog.challegram")

enum class FocusMode { Off, Mindful, Strict }

data class FocusRules(
    val mode: FocusMode = FocusMode.Off,
    val minutes: Int = 15,
    val sessionLimit: Int = 0,
    val allowed: Set<String> = emptySet(),
    val night: Boolean = false,
    val start: Int = 22 * 60,
    val end: Int = 7 * 60,
    val days: Set<Int> = (1..7).toSet(),
    val blocked: Set<String> = SOCIAL_APPS
) {
    // The weekday belongs to the evening on which an overnight window starts.
    fun nextWindow(now: Long, zone: ZoneId): Window? {
        if (!night || blocked.isEmpty()) return null
        val today = now.local(zone).toLocalDate()
        fun at(day: LocalDate, minute: Int) = day.atTime(minute / 60, minute % 60).atZone(zone)
        for (offset in -1L..7L) {
            val day = today.plusDays(offset)
            if (day.dayOfWeek.value !in days) continue
            val from = at(day, start).toInstant().toEpochMilli()
            val until = at(if (end <= start) day.plusDays(1) else day, end)
                .withLaterOffsetAtOverlap().toInstant().toEpochMilli()
            if (until > now && until > from) return Window(from, until)
        }
        return null
    }

    fun block(pkg: String, essential: Boolean, restUntil: Long, window: Window?, now: Long): Block? {
        if (essential) return null
        if (window != null && now in window && pkg in blocked) return Block(window.end, night = true)
        if (mode == FocusMode.Off || now >= restUntil || pkg in allowed) return null
        return Block(restUntil, mindful = mode == FocusMode.Mindful)
    }
}

data class Block(val until: Long, val night: Boolean = false, val mindful: Boolean = false)

// Either a regular session or a break. Early checks leave the original start untouched.
data class FocusTimer(val since: Long = 0, val resting: Boolean = false) {
    fun deadline(rules: FocusRules): Long = when {
        since == 0L || rules.mode == FocusMode.Off -> 0
        resting -> since + rules.minutes * MINUTE
        rules.sessionLimit > 0 -> since + rules.sessionLimit * MINUTE
        else -> 0
    }

    fun awake(now: Long, rules: FocusRules): FocusTimer {
        if (rules.mode == FocusMode.Off) return FocusTimer()
        if (since == 0L) return FocusTimer(now)
        val due = deadline(rules)
        if (due == 0L || now < due) return this
        if (!resting && now < due + rules.minutes * MINUTE) return FocusTimer(due, true)
        return FocusTimer(now)
    }

    fun screenOff(now: Long, rules: FocusRules): FocusTimer = when {
        rules.mode == FocusMode.Off -> FocusTimer()
        resting || since == 0L -> this
        else -> FocusTimer(now, true)
    }
}

data class CheckStats(val gaps: List<Long>, val quick: Int) {
    fun met(minutes: Int) = gaps.count { it >= minutes * MINUTE }
}

fun checkStats(sessions: List<Span>): CheckStats {
    val ordered = sessions.filter { it.name == PHONE }.sortedBy { it.start }
    val gaps = ordered.zipWithNext { a, b ->
        if (a.state == "closed" && b.start >= a.end) b.start - a.end else null
    }.filterNotNull()
    return CheckStats(gaps, ordered.count { it.state == "closed" && it.end - it.start < MINUTE })
}

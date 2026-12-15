package dev.honify.aware

import java.time.*
import kotlin.math.*

const val PHONE = "@phone"
const val UNLOCK = "@unlock"
const val HOUR = 3_600_000L
const val DAY = 24 * HOUR

enum class Kind { OFF, LOCK, SHUTDOWN, BOOT, ON, UNLOCKED, PAUSE, RESUME, GAP }
data class Signal(val time: Long, val kind: Kind, val pkg: String = "", val activity: String = "")
data class Span(val name: String, val start: Long, val end: Long, val state: String = "closed")
data class Window(val start: Long, val end: Long) {
    fun overlap(s: Span) = (min(end, s.end) - max(start, s.start)).coerceAtLeast(0)
    operator fun contains(time: Long) = time >= start && time < end
}

fun LocalDate.millis(zone: ZoneId) = atStartOfDay(zone).toInstant().toEpochMilli()
fun Long.local(zone: ZoneId): ZonedDateTime = Instant.ofEpochMilli(this).atZone(zone)
fun calendarRange(first: LocalDate, last: LocalDate, zone: ZoneId) =
    Window(first.millis(zone), last.plusDays(1).millis(zone))

fun yesterdayToNow(now: Long, zone: ZoneId): Window {
    val yesterday = now.local(zone).minusDays(1)
    return Window(yesterday.toLocalDate().millis(zone), yesterday.toInstant().toEpochMilli())
}

/** A wake cycle is consumed once, even if Android sends USER_PRESENT twice. */
class UnlockGate(private var armed: Boolean = true) {
    val waiting get() = armed
    fun screenOff() { armed = true }
    fun accept(interactive: Boolean, locked: Boolean): Boolean {
        if (!armed || !interactive || locked) return false
        armed = false
        return true
    }
}

/** Rebuild a suffix of the timeline starting at a known screen-off boundary. */
fun reconstruct(input: List<Signal>, until: Long): List<Span> {
    val result = mutableListOf<Span>()
    val active = mutableMapOf<String, MutableSet<String>>()
    val starts = mutableMapOf<String, Long>()
    val previous = mutableMapOf<String, Int>()
    var interactive = false
    var unlocked = false
    var screen: Long? = null
    var last = 0L

    fun finish(pkg: String, at: Long, state: String = "closed") {
        val start = starts.remove(pkg) ?: return
        if (at > start) {
            previous[pkg] = result.size
            result.add(Span(pkg, start, at, state))
        }
    }
    fun closeScreen(at: Long, state: String = "closed") {
        starts.keys.toList().forEach { finish(it, at, state) }
        screen?.let { if (at > it) result.add(Span(PHONE, it, at, state)) }
        screen = null
        previous.clear()
    }
    fun openScreen(time: Long) {
        if (interactive && unlocked && screen == null) {
            screen = time
            active.keys.forEach { starts[it] = time }
        }
    }
    for (event in input.distinct().sortedBy { it.time }) {
        val (t, kind, pkg, activity) = event
        if (t > until) break
        when (kind) {
            Kind.BOOT, Kind.GAP, Kind.SHUTDOWN -> {
                closeScreen(if (kind == Kind.SHUTDOWN) t else last, "incomplete")
                active.clear()
                interactive = false
                unlocked = false
            }
            Kind.OFF, Kind.LOCK -> {
                closeScreen(t)
                if (kind == Kind.OFF) interactive = false
                unlocked = false
                active.clear()
            }
            Kind.ON -> { interactive = true; openScreen(t) }
            Kind.UNLOCKED -> {
                if (!unlocked) result.add(Span(UNLOCK, t, t))
                unlocked = true
                openScreen(t)
            }
            Kind.RESUME -> {
                active.getOrPut(pkg) { mutableSetOf() }.add(activity)
                if (screen != null && pkg !in starts) {
                    val index = previous.remove(pkg)
                    // Merge navigation between activities of one app.
                    if (index != null && t - result[index].end <= 750 &&
                        result.subList(index + 1, result.size).none { it.name != pkg } &&
                        starts.values.none { it >= result[index].end }) {
                        starts[pkg] = result[index].start
                        result[index] = result[index].copy(end = result[index].start)
                    } else starts[pkg] = t
                }
            }
            Kind.PAUSE -> {
                val set = active[pkg]
                set?.remove(activity)
                if (set.isNullOrEmpty()) {
                    active.remove(pkg)
                    finish(pkg, t)
                }
            }
        }
        last = t
    }
    closeScreen(until, "ongoing")
    return result.filter { it.name == UNLOCK || it.end > it.start }
}

data class Totals(
    val duration: Long = 0, val count: Int = 0, val longest: Long = 0,
    val launches: Int = 0, val intervals: List<Long> = emptyList()
) {
    val average get() = if (count > 0) duration / count else 0
    val days get() = duration / DAY
    val weeks get() = duration / (7.0 * DAY)
    fun percentage(elapsed: Long): Double? = if (elapsed > 0) duration * 100.0 / elapsed else null
}

fun measure(rows: List<Span>, range: Window, name: String = PHONE): Totals {
    val durations = rows.asSequence().filter { it.name == name }.map { range.overlap(it) }.filter { it > 0 }.toList()
    val unlocks = rows.filter { it.name == UNLOCK && it.start in range }.map { it.start }.sorted()
    return Totals(durations.sum(), durations.size, durations.maxOrNull() ?: 0,
        rows.count { it.name != PHONE && it.name != UNLOCK && (name == PHONE || name == it.name) && it.start in range },
        unlocks.zipWithNext { a, b -> b - a })
}

fun distribution(rows: List<Span>, range: Window, name: String, zone: ZoneId): List<Long> {
    val hours = LongArray(24)
    rows.filter { it.name == name }.forEach { s ->
        var t = max(s.start, range.start)
        val end = min(s.end, range.end)
        while (t < end) {
            val current = t.local(zone)
            val boundary = current.withMinute(0).withSecond(0).withNano(0).plusHours(1).toInstant().toEpochMilli()
            val next = min(end, max(t + 1, boundary))
            hours[current.hour] += next - t
            t = next
        }
    }
    return hours.toList()
}

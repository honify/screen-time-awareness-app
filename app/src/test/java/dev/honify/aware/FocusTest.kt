package dev.honify.aware

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class FocusTest {
    private val zone = ZoneId.of("Europe/Stockholm")
    private fun at(whenLocal: String) = LocalDateTime.parse(whenLocal).atZone(zone).toInstant().toEpochMilli()
    private val rules = FocusRules(mode = FocusMode.Strict, night = true)
    private val start = at("2026-12-14T22:00")
    private val end = at("2026-12-15T07:00")
    private val pkg = "org.telegram.messenger"

    @Test fun defaultsAreOptIn() {
        assertNull(FocusRules().nextWindow(start, zone))
        assertEquals(FocusTimer(), FocusTimer().awake(start, FocusRules()))
        assertEquals(15, rules.minutes)
        assertTrue("com.instagram.android" in rules.blocked && pkg in rules.blocked)
    }

    @Test fun repeatedEarlyUnlocksDoNotExtendBreak() {
        val session = FocusTimer().awake(start - MINUTE, rules)
        val rest = session.screenOff(start, rules)
        assertEquals(start + 15 * MINUTE, rest.deadline(rules))
        for (i in 1..14) {
            val check = start + i * MINUTE
            assertEquals(rest, rest.awake(check, rules).screenOff(check + 200, rules))
        }
        assertFalse(rest.awake(start + 15 * MINUTE, rules).resting)
        assertTrue(rest.awake(start + 16 * MINUTE, rules.copy(minutes = 20)).resting)
        assertEquals(start + 30 * MINUTE, rest.deadline(rules.copy(minutes = 30)))
    }

    @Test fun optionalCapForcesABreakEvenWithoutScreenOff() {
        val limited = rules.copy(sessionLimit = 5)
        val session = FocusTimer(start)
        assertEquals(session, session.awake(start + HOUR, rules))
        val rest = session.awake(start + 5 * MINUTE, limited)
        assertTrue(rest.resting)
        assertEquals(start + 20 * MINUTE, rest.deadline(limited))
        assertFalse(rest.awake(start + 20 * MINUTE, limited).resting)
    }

    @Test fun overnightBoundariesAndDaySelection() {
        val monday = rules.copy(days = setOf(1))
        val window = Window(start, end)
        assertEquals(window, monday.nextWindow(start - 1, zone))
        assertEquals(window, monday.nextWindow(start, zone))
        assertEquals(window, monday.nextWindow(end - 1, zone))
        assertEquals(start + 7 * DAY, monday.nextWindow(end, zone)?.start)
        assertEquals(start + DAY, rules.nextWindow(end, zone)?.start)
        assertFalse(start - 1 in window)
        assertTrue(start in window)
        assertFalse(end in window)
    }

    @Test fun daylightSavingAndTravelUseLocalTime() {
        for ((date, hours) in listOf("2026-03-28" to 8, "2026-10-24" to 10)) {
            val w = requireNotNull(rules.nextWindow(at(date + "T22:00"), zone))
            assertEquals(hours * HOUR, w.end - w.start)
        }
        assertFalse(start in requireNotNull(rules.nextWindow(start, ZoneOffset.UTC)))
    }

    @Test fun nightOverridesExceptionsMindfulAndIntervalOff() {
        val night = rules.nextWindow(start, zone)
        for (mode in FocusMode.entries) {
            val r = rules.copy(mode = mode, allowed = setOf(pkg))
            assertEquals(Block(end, night = true), r.block(pkg, false, 0, night, start))
            assertNull(r.block(pkg, false, end + DAY, night, end))
            assertNull(r.block(pkg, true, end, night, start))
        }
    }

    @Test fun normalAppsAndEssentialExceptions() {
        assertNull(rules.block("sms", true, end, null, start))
        assertNull(rules.block("phone", true, end, null, start))
        assertEquals(Block(end), rules.block("other", false, end, null, start))
        assertEquals(Block(end, mindful = true),
            rules.copy(mode = FocusMode.Mindful).block("other", false, end, null, start))
        assertNull(rules.block("other", false, end, null, end))
    }

    @Test fun statsExcludeUnknownBreaksAndOngoingQuickSessions() {
        val stats = checkStats(listOf(Span(PHONE, 0, MINUTE), Span(PHONE, 16 * MINUTE, 16 * MINUTE + 200),
            Span(PHONE, 17 * MINUTE, 18 * MINUTE, "incomplete"), Span(PHONE, 20 * MINUTE, 20 * MINUTE + 1, "ongoing")))
        assertEquals(1, stats.quick)
        assertEquals(2, stats.gaps.size)
        assertEquals(1, stats.met(15))
    }
}

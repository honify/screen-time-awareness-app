package dev.honify.aware

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class TimelineTest {
    private val range = Window(0, 1000)
    private val awake = listOf(Signal(1, Kind.ON), Signal(10, Kind.UNLOCKED))
    private fun events(vararg rest: Signal) = reconstruct(awake + rest, 1000)
    private fun phone(vararg rest: Signal) = measure(events(*rest), range)
    @Test fun splitScreenCountsPhoneOnce() {
        val rows = events(Signal(10,Kind.RESUME,"one"), Signal(20,Kind.RESUME,"two"), Signal(110,Kind.OFF))
        assertEquals(100L, measure(rows,range).duration)
        assertEquals(100L, measure(rows,range,"one").duration)
        assertEquals(90L, measure(rows,range,"two").duration)
        assertEquals(2, measure(rows,range).launches)
    }
    @Test fun lockedTimeIsExcluded() {
        assertTrue(reconstruct(listOf(Signal(1,Kind.ON), Signal(10, Kind.LOCK)),1000).isEmpty())
        assertEquals(10L, phone(Signal(20, Kind.LOCK), Signal(200, Kind.OFF)).duration)
    }
    @Test fun importIsIdempotentAndOrderIndependentAcrossTimestamps() {
        val input = awake + Signal(20,Kind.OFF)
        assertEquals(reconstruct(input,50),reconstruct(input.reversed()+input,50))
    }
    @Test fun duplicateUnlockIsIgnoredUntilAnotherLock() {
        val rows = events(Signal(12,Kind.UNLOCKED), Signal(25,Kind.LOCK), Signal(40,Kind.UNLOCKED))
        assertEquals(2, rows.count { it.name == UNLOCK })
        assertEquals(listOf(30L),measure(rows,range).intervals)
    }
    @Test fun gateWaitsForAuthentication() {
        val gate = UnlockGate()
        assertFalse(gate.accept(true,true))
        assertFalse(gate.accept(false,false))
        assertTrue(gate.accept(true,false))
        assertFalse(gate.accept(true,false))
        gate.screenOff()
        assertTrue(gate.accept(true,false))
    }
    @Test fun incompleteSessionStopsAtLastEvidenceOnBoot() {
        val rows = events(Signal(40,Kind.RESUME,"one"),Signal(900,Kind.BOOT))
        val s = rows.single { it.name == PHONE }
        assertEquals("incomplete",s.state)
        assertEquals(40L,s.end)
    }
    @Test fun shutdownThenBootCannotBridgeDowntime() {
        val result = phone(Signal(40,Kind.SHUTDOWN),Signal(600,Kind.BOOT),Signal(610,Kind.ON),
            Signal(630,Kind.UNLOCKED),Signal(650,Kind.OFF))
        assertEquals(50L,result.duration)
        assertEquals(25L,result.average)
        assertEquals(30L,result.longest)
    }
    @Test fun openSessionClipsToQueryTime() {
        val s = events().single { it.name == PHONE }
        assertEquals(1000L,s.end)
        assertEquals("ongoing",s.state)
    }
    @Test fun withinAppNavigationIsOneLaunch() {
        val rows = events(Signal(12,Kind.RESUME,"a","1"),Signal(16,Kind.PAUSE,"a","1"),
            Signal(18,Kind.RESUME,"a","2"), Signal(40,Kind.OFF))
        assertEquals(1,measure(rows,range).launches)
        assertEquals(28L,measure(rows,range,"a").duration)
    }
    @Test fun midnightDoesNotDuplicateLaunch() {
        val rows = listOf(Span("a", DAY-500, DAY+600))
        assertEquals(500L,measure(rows,Window(0,DAY),"a").duration)
        val next = measure(rows,Window(DAY,DAY*2),"a")
        assertEquals(600L,next.duration)
        assertEquals(0,next.launches)
    }
    @Test fun stockholmDstCalendarAndHourlyBuckets() {
        val z = ZoneId.of("Europe/Stockholm")
        for ((day, length) in listOf("2026-03-29" to 23L,"2026-10-25" to 25L)) {
            val d = LocalDate.parse(day)
            val window = calendarRange(d,d,z)
            assertEquals(length*HOUR,window.end-window.start)
            val hours = distribution(listOf(Span(PHONE,window.start,window.end)),window,PHONE,z)
            assertEquals(length*HOUR,hours.sum())
            assertEquals((length-23)*HOUR,hours[2])
        }
    }
    @Test fun timeZoneChangesGroupTheSameInstantDifferently() {
        val rows = listOf(Span(PHONE,0,HOUR))
        assertEquals(HOUR, distribution(rows,Window(0,DAY),PHONE,ZoneOffset.UTC)[0])
        assertEquals(HOUR, distribution(rows,Window(0,DAY),PHONE,ZoneOffset.ofHours(5))[5])
    }
    @Test fun yesterdayUsesLocalTimeAcrossDst() {
        val z = ZoneId.of("Europe/Stockholm")
        val noon = LocalDate.of(2026,3,29).atTime(12,0).atZone(z).toInstant().toEpochMilli()
        assertEquals(12,yesterdayToNow(noon,z).end.local(z).hour)
    }
    @Test fun lifetimeUsesCompleteDaysAndElapsedTime() {
        val t = Totals(1248*HOUR)
        assertEquals(52L,t.days)
        assertEquals(52.0/7,t.weeks,0.00001)
        assertEquals(50.0,t.percentage(2496*HOUR)!!,0.001)
        assertNull(t.percentage(0))
    }
}

class UnlockGateTest {
    @org.junit.Test fun delayedKeyguardAndDuplicateSignalsAreOneUnlock() {
        val gate = UnlockGate(false)
        gate.screenOff()
        repeat(5) {
            assertFalse(gate.accept(interactive = true, locked = true))
            assertTrue(gate.waiting)
        }
        assertTrue(gate.accept(interactive = true, locked = false))
        assertFalse(gate.waiting)
        assertFalse(gate.accept(interactive = true, locked = false))
    }
}

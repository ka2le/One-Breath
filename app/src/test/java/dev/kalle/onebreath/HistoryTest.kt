package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class HistoryTest {
    private val today=LocalDate.of(2026,11,11)
    @Test fun noHistoryDoesNotInventAStreak() {assertEquals(Streak(0,0),streak(emptySet(),today))}
    @Test fun todayCanExtendAMeditationStreak() {
        assertEquals(Streak(3,3),streak(setOf(today.minusDays(2),today.minusDays(1),today),today))
    }
    @Test fun yesterdayHasAGraceDayUntilTodayEnds() {
        assertEquals(Streak(2,2),streak(setOf(today.minusDays(2),today.minusDays(1)),today))
    }
    @Test fun missingYesterdayBreaksCurrentButKeepsLongest() {
        assertEquals(Streak(0,3),streak((2L..4L).map {today.minusDays(it)}.toSet(),today))
    }
    @Test fun limitStreakWaitsForTheDayToEnd() {
        assertEquals(Streak(0,0),streak(setOf(today),today,true))
        assertEquals(Streak(1,1),streak(setOf(today,today.minusDays(1)),today,true))
    }
    @Test fun unmonitoredOrExceededDaysDoNotQualify() {
        assertFalse(DayRecord().withinLimits)
        assertFalse(DayRecord(blockingTracked=true,limitExceeded=true).withinLimits)
        assertTrue(DayRecord(blockingTracked=true).withinLimits)
    }
    @Test fun currentLimitStreakUsesCompletedMonitoredDaysAndEndsWhenTodayFails() {
        val within = DayRecord(blockingTracked = true)
        val history = mapOf(today to within, today.minusDays(1) to within, today.minusDays(2) to within,
            today.minusDays(4) to within)
        assertEquals(2, currentLimitStreak(history, today))
        assertEquals(0, currentLimitStreak(history - today.minusDays(1), today))
        assertEquals(0, currentLimitStreak(history + (today to within.copy(limitExceeded = true)), today))
    }
    @Test fun streaksDoNotUseFutureDates() {
        assertEquals(Streak(0,0),streak(setOf(today.plusDays(1)),today))
    }
    @Test fun runningTimeSplitsAtLocalMidnight() {
        val zone=ZoneId.of("Europe/Budapest")
        val midnight=today.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(mapOf(today.minusDays(1) to 30_000L,today to 90_000L),splitRunningTime(midnight-30_000,midnight+90_000,zone))
    }
    @Test fun daylightSavingDaysUseActualElapsedTime() {
        val zone=ZoneId.of("Europe/Budapest")
        val day=LocalDate.of(2026,10,25)
        val begin=day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end=day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(mapOf(day to 25*60*60_000L),splitRunningTime(begin,end,zone))
    }
    @Test fun zeroOrBackwardsSegmentsAddNothing() {
        assertTrue(splitRunningTime(100,100,ZoneId.of("UTC")).isEmpty())
        assertTrue(splitRunningTime(200,100,ZoneId.of("UTC")).isEmpty())
    }
    @Test fun deltaNeedsBothFullPeriodsAndANonzeroBaseline() {
        assertNull(periodDelta(listOf(1L,null),listOf(1L,1L)))
        assertNull(periodDelta(listOf(1L),listOf(0L)))
        assertNull(periodDelta(listOf(1L),listOf(1L,2L)))
        assertEquals(-50.0,periodDelta(listOf(1L,1L),listOf(2L,2L))!!,.001)
    }
}

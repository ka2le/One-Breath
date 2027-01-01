package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class HistoryTest {
    private val today=LocalDate.of(2026,11,11)
    @Test fun meditationDefaultGapKeepsTheThirdDayAvailableUntilMidnight() {
        val last=today.minusDays(3)
        assertEquals(Streak(1,1),meditationStreak(setOf(last),today))
        assertEquals(Streak(2,2),meditationStreak(setOf(last,today),today))
        assertEquals(Streak(0,1),meditationStreak(setOf(last),today.plusDays(1)))
    }
    @Test fun meditationCountsOnlyActualCompletedDaysAcrossAllowedGaps() {
        val days=setOf(today.minusDays(9),today.minusDays(6),today.minusDays(3),today)
        assertEquals(Streak(4,4),meditationStreak(days,today))
        assertEquals(Streak(1,1),meditationStreak(days,today,1))
    }
    @Test fun meditationGapBreakPreservesLongestAndExcludesFutureDays() {
        val days=setOf(today.minusDays(12),today.minusDays(9),today.minusDays(6),today.minusDays(2),today.plusDays(1))
        assertEquals(Streak(1,3),meditationStreak(days,today))
        assertEquals(Streak(4,4),meditationStreak(days,today,4))
        assertEquals(Streak(0,0),meditationStreak(emptySet(),today))
        assertEquals(Streak(0,0),meditationStreak(setOf(today.plusDays(1)),today))
    }
    @Test fun dailyMeditationGapRetainsTheOriginalDailyPolicy() {
        val days=setOf(today.minusDays(4),today.minusDays(2),today.minusDays(1))
        assertEquals(streak(days,today),meditationStreak(days,today,1))
        assertEquals(streak(days,today.plusDays(1)),meditationStreak(days,today.plusDays(1),1))
    }
    @Test fun registrationAndUndoPreserveConcurrentCompletionsAndOtherDailyTotals() {
        val original=DayRecord(meditationMs=120_000,sessions=2,blockingTracked=true,limitExceeded=true,opens=7,appUsageMs=900_000)
        val registered=original.registerMeditation()
        assertEquals(3,registered.completedSessions)
        assertEquals(original,registered.undoRegisteredMeditation())
        val completedLater=registered.copy(meditationMs=180_000,sessions=3)
        assertEquals(original.copy(meditationMs=180_000,sessions=3),completedLater.undoRegisteredMeditation())
        assertEquals(1,registered.registerMeditation().undoRegisteredMeditation().registeredSessions)
        assertEquals(DayRecord(),DayRecord().undoRegisteredMeditation())
    }
    @Test fun olderRegistrationCanBeRemovedAndReinstatedWithoutChangingMeasuredSessions() {
        val removal = RegistrationChange(today.minusDays(2), removed = true)
        val mixed = DayRecord(meditationMs=61_000, sessions=1, registeredSessions=1, opens=3)
        val measured = removal.applyTo(mixed)!!
        assertEquals(mixed.copy(registeredSessions=0), measured)
        assertNull(removal.applyTo(measured))
        val later = measured.copy(meditationMs=90_000, sessions=2)
        assertEquals(later.copy(registeredSessions=1), removal.inverse().applyTo(later))
        assertEquals(removal.day, removal.inverse().day)
        assertEquals(1, removal.applyTo(mixed.registerMeditation())!!.registeredSessions)
    }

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

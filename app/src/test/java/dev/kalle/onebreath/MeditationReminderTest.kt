package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class MeditationReminderTest {
    @Test fun notificationRecoverySeparatesRuntimeAppAndChannel() {
        assertEquals(NotificationRoute.REQUEST, reminderNotificationRoute(true, false, false, false))
        assertEquals(NotificationRoute.REQUEST, reminderNotificationRoute(true, false, true, true))
        assertEquals(NotificationRoute.APP, reminderNotificationRoute(true, false, true, false))
        assertEquals(NotificationRoute.APP, reminderNotificationRoute(false, false, false, false))
        assertEquals(NotificationRoute.CHANNEL, reminderNotificationRoute(false, true, true, false))
    }

    @Test fun reminderUndoKeepsTheOriginalScheduleAndLaterSiblingEdits() {
        val original = MeditationReminder("wed", 3, 7, 30, false, setOf(3))
        val sibling = original.copy(id="other", enabled=true)
        val removal = ReminderDeletion(original, 1, "2026-11-18")
        val edited = sibling.copy(hour=8)
        val first = MeditationReminder("first")
        val restored = removal.restoreInto(listOf(first, edited))
        assertEquals(listOf(first, original, edited), restored)
        assertEquals(restored, removal.restoreInto(restored))
        assertEquals(listOf(original), removal.restoreInto(emptyList()))
    }

    @Test fun delayedMondayAlarmLeavesTuesdayNightAvailableAndCannotReplay() {
        val monday = Instant.parse("2026-11-16T22:59:00Z")
        val afterMidnight = Instant.parse("2026-11-16T23:01:00Z")
        val tuesday = Instant.parse("2026-11-17T22:59:00Z")
        for (weekdays in listOf((1..7).toSet(), setOf(1, 2))) {
            val late = rule.copy(hour = 23, minute = 59, weekdays = weekdays)
            val delayed = late.delivery(monday, afterMidnight, zone, null)
            assertFalse(delayed.dueToday)
            assertEquals(today, delayed.considered)
            assertEquals(tuesday, delayed.next)
            assertEquals(delayed, late.delivery(monday, afterMidnight, zone, delayed.considered))
            val onTime = late.delivery(tuesday, tuesday, zone, delayed.considered)
            assertTrue(onTime.dueToday)
            assertEquals(today.plusDays(1), onTime.considered)
            val duplicate = late.delivery(tuesday, tuesday, zone, onTime.considered)
            assertFalse(duplicate.dueToday)
            assertEquals(onTime.next, duplicate.next)
        }
    }

    @Test fun malformedWeekdaysRecoverWithoutBreakingScheduling() {
        listOf(emptySet(), setOf(-1, 0, 8)).forEach {
            assertEquals((1..7).toSet(), normalizedReminderWeekdays(it))
            assertEquals(Instant.parse("2026-11-16T19:15:00Z"), nextReminderTime(rule.copy(weekdays = it), Instant.parse("2026-11-16T12:00:00Z"), zone))
        }
        assertEquals(setOf(2, 6), normalizedReminderWeekdays(setOf(-1, 2, 6, 8)))
    }
    @Test fun clockRollbackBeyondAWeekSkipsConsumedDatesWithoutThrowing() {
        assertEquals(Instant.parse("2026-12-07T19:15:00Z"), nextReminderTime(rule.copy(weekdays = setOf(1)),
            Instant.parse("2026-11-16T12:00:00Z"), zone, LocalDate.of(2026, 12, 1)))
    }
    @Test fun singleWeekdayAfterItsTimeSchedulesNextWeek() {
        assertEquals(Instant.parse("2026-11-23T19:15:00Z"), nextReminderTime(rule.copy(weekdays = setOf(1)),
            Instant.parse("2026-11-16T20:00:00Z"), zone))
    }
    private val today = LocalDate.of(2026, 11, 16)
    private val zone = ZoneId.of("Europe/Budapest")
    private val rule = MeditationReminder("a", 0, 20, 15)
    private fun eligible(days: Int, last: LocalDate?, since: LocalDate = today.minusDays(30)) =
        reminderEligible(rule.copy(days = days), today, last, since)

    @Test fun zeroDaysRemindsWhenNothingCompletedToday() {
        assertTrue(eligible(0, null))
        assertTrue(eligible(0, today.minusDays(1)))
    }
    @Test fun todaysCompletionSuppressesEveryThreshold() {
        (0..10).forEach { assertFalse(eligible(it, today)) }
    }
    @Test fun oneDayMeansTheNextLocalDate() {
        assertTrue(eligible(1, today.minusDays(1)))
        assertFalse(eligible(2, today.minusDays(1)))
    }
    @Test fun thresholdsRepeatUntilAnotherCompletion() {
        assertFalse(eligible(3, today.minusDays(2)))
        assertTrue(eligible(3, today.minusDays(3)))
        assertTrue(eligible(3, today.minusDays(9)))
    }
    @Test fun instancesWithEqualDaysOrTimesStayIndependent() {
        val rules = listOf(rule, rule.copy(id = "b", hour = 21), rule.copy(id = "c", days = 2), rule.copy(id = "d"))
        assertEquals(4, rules.map { it.id }.toSet().size)
        assertEquals(3, rules.count { reminderEligible(it, today, today.minusDays(1), today) })
    }
    @Test fun disabledRuleNeverReminds() {
        assertFalse(reminderEligible(rule.copy(enabled = false), today, null, today.minusDays(20)))
    }
    @Test fun selectedWeekdaysGateEligibilityAndMayContainSeveralDays() {
        val weekdays = setOf(1, 3, 5)
        assertTrue(reminderEligible(rule.copy(weekdays = weekdays), today, null, today.minusDays(30))) // Monday
        assertFalse(reminderEligible(rule.copy(weekdays = weekdays), today.plusDays(1), null, today.minusDays(30))) // Tuesday
        assertTrue(reminderEligible(rule.copy(weekdays = weekdays), today.plusDays(2), null, today.minusDays(30))) // Wednesday
    }
    @Test fun neverMeditatedStartsCountingWhenFirstEnabled() {
        assertTrue(eligible(0, null, today))
        assertFalse(eligible(1, null, today))
        assertTrue(eligible(1, null, today.minusDays(1)))
        assertEquals(7, missedMeditationDays(today, null, today.minusDays(7)))
    }
    @Test fun lastCompletionOverridesTheNoHistoryBaseline() {
        assertEquals(3, missedMeditationDays(today, today.minusDays(3), today.minusDays(100)))
    }
    @Test fun clockRollbackCannotCreateNegativeDaysOrSendForAFutureCompletion() {
        assertEquals(0, missedMeditationDays(today, today.plusDays(1), today))
        assertFalse(eligible(0, today.plusDays(1)))
    }
    @Test fun nextTimeIsLaterTodayIfItHasNotPassed() {
        assertEquals(Instant.parse("2026-11-16T19:15:00Z"), nextReminderTime(rule, Instant.parse("2026-11-16T12:00:00Z"), zone))
    }
    @Test fun exactTimeOrPastTimeStartsTomorrowWithoutRetroactiveNotification() {
        listOf("2026-11-16T19:15:00Z", "2026-11-16T23:00:00Z").forEach {
            assertEquals(Instant.parse("2026-11-17T19:15:00Z"), nextReminderTime(rule, Instant.parse(it), zone))
        }
    }
    @Test fun consumedDateCannotReplayAfterClockRollbackOrRuleEdit() {
        assertEquals(Instant.parse("2026-11-17T19:15:00Z"),
            nextReminderTime(rule, Instant.parse("2026-11-16T12:00:00Z"), zone, today))
    }
    @Test fun daylightSavingGapMovesForward() {
        assertEquals(Instant.parse("2026-03-29T01:30:00Z"),
            nextReminderTime(rule.copy(hour = 2, minute = 30), Instant.parse("2026-03-28T23:00:00Z"), zone))
    }
    @Test fun daylightSavingOverlapDoesNotSendTwice() {
        val overlap = rule.copy(hour = 2, minute = 30)
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), nextReminderTime(overlap, Instant.parse("2026-10-24T22:00:00Z"), zone))
        assertEquals(Instant.parse("2026-10-26T01:30:00Z"), nextReminderTime(overlap, Instant.parse("2026-10-25T00:40:00Z"), zone))
    }
    @Test fun nextTimeUsesCurrentTimeZoneAndLocalMidnight() {
        assertEquals(Instant.parse("2026-11-16T11:15:00Z"), nextReminderTime(rule, Instant.parse("2026-11-16T00:00:00Z"), ZoneId.of("Asia/Tokyo")))
        assertEquals(Instant.parse("2026-11-16T23:00:00Z"), nextReminderTime(rule.copy(hour = 0, minute = 0), Instant.parse("2026-11-16T22:59:59Z"), zone))
    }
    @Test fun nextTimeSkipsUnselectedWeekdaysAndHonorsConsideredDate() {
        val weekdays = rule.copy(weekdays = setOf(1, 3, 5))
        assertEquals(Instant.parse("2026-11-18T19:15:00Z"),
            nextReminderTime(weekdays, Instant.parse("2026-11-17T12:00:00Z"), zone))
        assertEquals(Instant.parse("2026-11-20T19:15:00Z"),
            nextReminderTime(weekdays, Instant.parse("2026-11-17T12:00:00Z"), zone, today.plusDays(2)))
    }
    @Test fun notificationWordingReportsActualGapWithoutInventingACompletion() {
        assertEquals("No meditation completed today.", meditationReminderText(0, false))
        assertEquals("It's been 1 day since your last meditation.", meditationReminderText(1, true))
        assertEquals("It's been 8 days since your last meditation.", meditationReminderText(8, true))
        assertEquals("It's been 2 days without a completed meditation.", meditationReminderText(2, false))
    }
}

package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class DailyOpensTest {
    private val today = "2026-11-11"

    @Test fun newAppsHaveTenOpensAndNoRecordedVisits() {
        assertEquals(AppDailyUsage(0, 10), DailyOpens(today).usage("social"))
    }
    @Test fun visitsAreCountedIndependentlyPerApp() {
        val daily = DailyOpens(today).record("social", today).record("video", today).record("social", today)
        assertEquals(2, daily.usage("social").opens)
        assertEquals(1, daily.usage("video").opens)
    }
    @Test fun nextDayDropsAllPreviousCounts() {
        val daily = DailyOpens(today, mapOf("social" to 20, "video" to 4)).forDay("2026-11-12")
        assertTrue(daily.counts.isEmpty())
        assertEquals("2026-11-12", daily.day)
    }
    @Test fun firstApprovalAfterMidnightStartsAtOne() {
        val daily = DailyOpens(today, mapOf("social" to 20)).record("social", "2026-11-12")
        assertEquals(1, daily.usage("social").opens)
    }
    @Test fun dateChangeInEitherDirectionDiscardsStaleTotals() {
        assertTrue(DailyOpens(today, mapOf("social" to 4)).forDay("2026-11-10").counts.isEmpty())
    }
    @Test fun sameDayRefreshPreservesTotals() {
        val daily = DailyOpens(today, mapOf("social" to 4))
        assertSame(daily, daily.forDay(today))
    }
    @Test fun reachingAllowanceIsDifferentFromExceedingIt() {
        assertFalse(AppDailyUsage(9,10).reached)
        assertTrue(AppDailyUsage(10,10).reached)
        assertFalse(AppDailyUsage(10, 10).exceeded)
        assertTrue(AppDailyUsage(11, 10).exceeded)
        assertEquals("11/10", AppDailyUsage(11, 10).counter)
    }
    @Test fun allowanceDoesNotCapRecordedOpens() {
        val daily = DailyOpens(today, mapOf("social" to 10)).record("social", today)
        assertEquals(AppDailyUsage(11, 1), daily.usage("social", 1))
    }
    @Test fun allowanceRangeIsBounded() {
        assertEquals(1, DailyOpens(today).usage("social", 0).allowed)
        assertEquals(MAX_DAILY_ALLOWANCE, DailyOpens(today).usage("social", Int.MAX_VALUE).allowed)
    }
    @Test fun countCannotOverflowToNegative() {
        assertEquals(Int.MAX_VALUE, DailyOpens(today, mapOf("social" to Int.MAX_VALUE)).record("social", today).usage("social").opens)
    }
    @Test fun onlyAnApprovedVisitProducesOneCountablePackage() {
        val visits = UsageVisitTracker()
        assertNull(visits.approve())
        visits.resumed("social", "first", setOf("social"), true)
        assertEquals("social", visits.approve())
        assertNull(visits.approve())
        visits.resumed("social", "second", setOf("social"), true)
        assertNull(visits.approve())
        visits.resumed("home", "main", setOf("social"), true)
        visits.resumed("social", "first", setOf("social"), true)
        assertEquals("social", visits.approve())
    }
    @Test fun decliningOrResettingDoesNotProduceACount() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "main", setOf("social"), true)
        visits.reset()
        assertNull(visits.approve())
    }
}

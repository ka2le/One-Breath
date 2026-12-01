package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class RepeatOpensTest {
    @Test fun firstOpenStartsTheFixedWindowAndSixthExceedsFive() {
        var window = RepeatOpenWindow()
        for (count in 1..6) {
            window = window.record(1_000L + count * 100, 10, 7)
            val usage = window.usage(2_000, 5, 10, 7)
            assertEquals(count, usage.opens)
            assertEquals(count > 5, usage.exceeded)
            assertEquals(1_100L, window.start)
        }
    }

    @Test fun exactExpiryClearsCountAndNextOpenStartsAnotherWindow() {
        val window = RepeatOpenWindow(1_000, 9, 7)
        assertEquals(9, window.usage(600_999, 5, 10, 7).opens)
        assertEquals(0, window.usage(601_000, 5, 10, 7).opens)
        assertEquals(RepeatOpenWindow(601_000, 1, 7), window.record(601_000, 10, 7))
    }

    @Test fun laterOpensDoNotExtendTheWindow() {
        val window = RepeatOpenWindow().record(1_000, 10, 7).record(600_999, 10, 7)
        assertEquals(1_000L, window.start)
        assertFalse(window.active(601_000, 10, 7))
    }

    @Test fun aggregateRestoresOnSameBootButNeverAfterRebootOrElapsedRollback() {
        val restored = RepeatOpenWindow(42_000, 6, 7)
        assertEquals(6, restored.usage(43_000, 5, 10, 7).opens)
        assertEquals(0, restored.usage(43_000, 5, 10, 8).opens)
        assertEquals(0, restored.usage(41_999, 5, 10, 7).opens)
        assertEquals(RepeatOpenWindow(43_000, 1, 8), restored.record(43_000, 10, 8))
    }

    @Test fun durationAndMaximumAreBoundedAndCounterCannotOverflow() {
        val window = RepeatOpenWindow(1_000, Int.MAX_VALUE, 7)
        assertEquals(Int.MAX_VALUE, window.record(2_000, 10, 7).count)
        assertEquals(1, window.usage(2_000, 0, 10, 7).allowed)
        assertEquals(999, window.usage(2_000, Int.MAX_VALUE, 10, 7).allowed)
        assertTrue(window.active(60_999, 0, 7))
        assertFalse(window.active(61_000, 0, 7))
        assertFalse(window.active(10_801_000, Int.MAX_VALUE, 7))
    }

    @Test fun gateApprovalAloneLastsOnlyForTheContinuousVisit() {
        val visits = UsageVisitTracker(setOf("keyboard"))
        visits.resumed("app", "Main", setOf("app"), true)
        assertEquals("app", visits.approve())
        visits.resumed("keyboard", "Input", emptySet(), true)
        visits.resumed("app", "Detail", setOf("app"), true)
        visits.recheck(setOf("app"), true)
        assertNull(visits.pending)
        visits.resumed("home", "Home", emptySet(), true)
        visits.resumed("app", "Main", setOf("app"), true)
        assertEquals("app", visits.pending)
    }

    @Test fun expiryRemovesPendingPromptIncludingUnfinishedTask() {
        val visits = UsageVisitTracker()
        visits.resumed("app", "Main", setOf("app"), true)
        visits.recheck(emptySet(), true)
        assertNull(visits.pending)
        assertNull(visits.approve())
    }

    @Test fun approvalAllowsReopensOnlyForTheRemainderOfTheOriginalWindow() {
        val start = 1_000L
        var window = RepeatOpenWindow(start, 6, 7)
        assertTrue(window.shouldPause(start + 300_000, 5, 20, 7))
        window = window.ignore(start + 300_000, 20, 7)
        assertEquals(900_000L, window.remaining(start + 300_000, 20, 7))
        assertFalse(window.shouldPause(start + 300_000, 5, 20, 7))
        repeat(20) { window = window.record(start + 400_000 + it, 20, 7) }
        assertEquals(26, window.count)
        assertTrue(window.ignored)
        assertEquals(start, window.start)
        assertFalse(window.shouldPause(start + 1_199_999, 5, 20, 7))
        assertEquals(1L, window.remaining(start + 1_199_999, 20, 7))
        assertEquals(0L, window.remaining(start + 1_200_000, 20, 7))
    }

    @Test fun newWindowAfterAnIgnoredWindowUsesTheNormalThresholdAgain() {
        var window = RepeatOpenWindow(1_000, 99, 7, ignored = true)
        for (count in 1..6) {
            window = window.record(1_201_000L + count, 20, 7)
            assertFalse(window.ignored)
            assertEquals(count, window.count)
            assertEquals(count > 5, window.shouldPause(1_201_100, 5, 20, 7))
        }
    }

    @Test fun repeatedApprovalCannotExtendAWindowOrStartAnExpiredOne() {
        val ignored = RepeatOpenWindow(1_000, 6, 7).ignore(301_000, 20, 7)
        assertEquals(ignored, ignored.ignore(1_200_999, 20, 7))
        assertEquals(ignored, ignored.ignore(1_201_000, 20, 7))
        assertEquals(0L, ignored.remaining(1_201_000, 20, 7))
        assertEquals(RepeatOpenWindow(), RepeatOpenWindow().ignore(1_000, 20, 7))
    }

    @Test fun ignoredWindowCannotSurviveBootMismatchOrElapsedRollback() {
        val ignored = RepeatOpenWindow(1_000, 6, 7, ignored = true)
        assertEquals(0L, ignored.remaining(2_000, 20, 8))
        assertEquals(0L, ignored.remaining(999, 20, 7))
        assertFalse(ignored.record(2_000, 20, 8).ignored)
        assertFalse(ignored.record(999, 20, 7).ignored)
    }

    @Test fun remainingTimeRoundsUpWithoutChangingTheDeadline() {
        assertEquals("14:23", repeatWindowTime(863_000))
        assertEquals("14:23", repeatWindowTime(862_001))
        assertEquals("14:22", repeatWindowTime(862_000))
        assertEquals("0:01", repeatWindowTime(1))
        assertEquals("0:00", repeatWindowTime(0))
        assertEquals("0:00", repeatWindowTime(-1))
        assertEquals("180:00", repeatWindowTime(10_800_000))
    }
}

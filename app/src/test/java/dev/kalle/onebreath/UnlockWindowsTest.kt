package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class UnlockWindowsTest {
    @Test fun defaultWindowLastsExactlyTenMinutes() {
        val window=UnlockWindows(5).grant("app",1000,DEFAULT_UNLOCK_MINUTES,5)
        assertEquals(setOf("app"),window.active(600_999,5))
        assertTrue(window.active(601_000,5).isEmpty())
    }
    @Test fun eachAppHasItsOwnDeadline() {
        val window=UnlockWindows(5).grant("one",0,1,5).grant("two",0,10,5)
        assertEquals(setOf("two"),window.active(60_000,5))
    }
    @Test fun rebootInvalidatesElapsedRealtimeDeadlines() {
        assertTrue(UnlockWindows(5,mapOf("app" to 999_999L)).active(1,6).isEmpty())
    }
    @Test fun expiredAndPreviousBootWindowsArePrunedOnGrant() {
        val window=UnlockWindows(5,mapOf("old" to 999_999L)).grant("new",1,10,6)
        assertEquals(setOf("new"),window.deadlines.keys)
    }
    @Test fun windowBoundsAreClamped() {
        assertEquals(60_000L,UnlockWindows(1).grant("app",0,0,1).deadlines["app"])
        assertEquals(180*60_000L,UnlockWindows(1).grant("app",0,999,1).deadlines["app"])
    }
    @Test fun reopeningInsideWindowDoesNotCreateAnApprovalToCount() {
        val visits=UsageVisitTracker()
        repeat(3) {
            visits.resumed("home","main",setOf("app"),true)
            visits.resumed("app","main",setOf("app"),true,setOf("app"))
            assertNull(visits.pending); assertNull(visits.approve())
        }
    }
    @Test fun expiryDuringContinuousUseDoesNotInterruptThatVisit() {
        val visits=UsageVisitTracker()
        visits.resumed("app","first",setOf("app"),true,setOf("app"))
        visits.resumed("app","second",setOf("app"),true,emptySet())
        assertNull(visits.pending)
        visits.resumed("home","main",setOf("app"),true)
        visits.resumed("app","first",setOf("app"),true)
        assertEquals("app",visits.pending)
    }
    @Test fun screenOffResetKeepsExternalWindowUsable() {
        val visits=UsageVisitTracker()
        visits.resumed("app","first",setOf("app"),true,setOf("app")); visits.reset()
        visits.resumed("app","first",setOf("app"),true,setOf("app"))
        assertNull(visits.pending)
    }
}

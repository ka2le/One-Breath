package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class UsageVisitTrackerTest {
    private val selected = setOf("social", "video")
    @Test fun sameAppActivityGapKeepsApproval() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", selected, true); visits.approve()
        visits.paused("social", "Feed", 100)
        visits.settle(600)
        visits.resumed("social", "Detail", selected, true)
        visits.settle(2000)
        assertNull(visits.pending)
    }
    @Test fun batchWithHomeAndReturnRearms() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", selected, true); visits.approve()
        visits.resumed("home", "Home", selected, true)
        visits.resumed("social", "Feed", selected, true)
        assertEquals("social", visits.pending)
    }
    @Test fun batchEndingInSettingsNeverShowsOldPrompt() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", selected, true)
        visits.resumed("settings", "Settings", selected, true)
        assertNull(visits.pending)
    }
    @Test fun keyboardDoesNotEndVisit() {
        val visits = UsageVisitTracker(setOf("keyboard"))
        visits.resumed("social", "Feed", selected, true); visits.approve()
        visits.resumed("keyboard", "Input", selected, true)
        visits.resumed("social", "Feed", selected, true)
        assertNull(visits.pending)
    }
    @Test fun pauseWithoutAnotherResumeEventuallyClearsCoverAndApproval() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", selected, true); visits.approve()
        visits.paused("social", "Feed", 100)
        visits.settle(901)
        assertNull(visits.foreground)
        visits.resumed("social", "Feed", selected, true)
        assertEquals("social", visits.pending)
    }
    @Test fun oldActivityPauseCannotClearNewActivity() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", selected, true); visits.approve()
        visits.resumed("social", "Detail", selected, true)
        visits.paused("social", "Feed", 100)
        visits.settle(2000)
        assertEquals("social", visits.foreground)
        assertNull(visits.pending)
    }
    @Test fun resetAfterScreenLockRearms() {
        val visits = UsageVisitTracker()
        visits.resumed("social", "Feed", selected, true); visits.approve(); visits.reset()
        visits.resumed("social", "Feed", selected, true)
        assertEquals("social", visits.pending)
    }
}

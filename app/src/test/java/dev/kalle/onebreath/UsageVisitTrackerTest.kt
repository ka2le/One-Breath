package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class UsageVisitTrackerTest {
    private val selected = setOf("social", "video")
    @Test fun firstWakePollRecoversTheLatestVisitWithoutReplayingOldEvents() {
        val locked = UsageCursor(10_000, 1_000, inactive = true)
        val wake = 3_610_000L
        val begin = locked.queryStart(wake, 3_601_000)!!
        assertEquals(wake - 2_000, begin)
        val visits = UsageVisitTracker()
        val seen = mutableSetOf<Long>()
        var opens = 0
        fun poll(start: Long, end: Long) {
            for ((time, pkg) in listOf(wake - 3_000 to "video", wake - 100 to "social", wake + 50 to "home")) {
                if (time in start until end && seen.add(time)) {
                    if (pkg in selected) opens++
                    visits.resumed(pkg, null, selected, true)
                }
            }
        }
        poll(begin, wake)
        assertEquals("social", visits.pending)
        val awake = UsageCursor(wake, 3_601_000, epoch = begin)
        poll(awake.queryStart(wake + 250, 3_601_250)!!, wake + 250)
        assertEquals(1, opens)
        assertEquals("home", visits.foreground)
        assertNull(visits.pending)
    }

    @Test fun wakeLookbackStopsAtTheLockAndClockChangesResetTheEpoch() {
        val locked = UsageCursor(10_000, 1_000, inactive = true)
        assertEquals(10_000L, locked.queryStart(10_250, 1_250))
        assertNull(locked.queryStart(9_000, 1_250))
        assertNull(locked.queryStart(60_000, 1_250))
        assertNull(locked.copy(inactive = false).queryStart(60_000, 51_000))
    }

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

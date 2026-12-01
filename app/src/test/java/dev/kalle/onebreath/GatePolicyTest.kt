package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class GatePolicyTest {
    private val selected=setOf("social","video")
    @Test fun onlySelectedAppsAreGated() {
        val policy=GatePolicy()
        assertNull(policy.foreground("notes",selected,true))
        assertEquals("social",policy.foreground("social",selected,true))
    }
    @Test fun disabledProtectionDoesNothing() {
        assertNull(GatePolicy().foreground("social",selected,false))
    }
    @Test fun repeatedActivityEventsDoNotDuplicatePrompt() {
        val policy=GatePolicy()
        assertEquals("social",policy.foreground("social",selected,true))
        assertNull(policy.foreground("social",selected,true))
    }
    @Test fun approvalLastsForContinuousVisit() {
        val policy=GatePolicy()
        policy.foreground("social",selected,true); policy.approve()
        repeat(10) { assertNull(policy.foreground("social",selected,true)) }
    }
    @Test fun returningAfterHomeRequiresNewDecision() {
        val policy=GatePolicy()
        policy.foreground("social",selected,true); policy.approve()
        policy.foreground("home",selected,true)
        assertEquals("social",policy.foreground("social",selected,true))
    }
    @Test fun switchingBetweenTrackedAppsDoesNotCarryApproval() {
        val policy=GatePolicy()
        policy.foreground("social",selected,true); policy.approve()
        assertEquals("video",policy.foreground("video",selected,true))
        policy.approve()
        assertEquals("social",policy.foreground("social",selected,true))
    }
    @Test fun resetRearmsTheSameApp() {
        val policy=GatePolicy()
        policy.foreground("social",selected,true); policy.approve(); policy.reset()
        assertEquals("social",policy.foreground("social",selected,true))
    }
}

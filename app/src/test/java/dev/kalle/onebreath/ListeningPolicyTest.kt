package dev.kalle.onebreath

import org.junit.Assert.assertEquals
import org.junit.Test

class ListeningPolicyTest {
    private fun decide(active: Boolean = true, all: Boolean = false, unlocked: Boolean = false, task: Boolean = false,
        repeat: Boolean = false, reached: Boolean = false, repeatPaused: Boolean = false, confirmed: Boolean = false) =
        listeningDecision(active, all, unlocked, task, repeat, reached, repeatPaused, confirmed)
    @Test fun usageCountsBelowLimitAndWarnsBeforeExceeding() {
        assertEquals(ListeningDecision.COUNT, decide())
        assertEquals(ListeningDecision.WARN, decide(reached = true))
        assertEquals(ListeningDecision.COUNT, decide(reached = true, confirmed = true))
    }
    @Test fun existingUnlockAndDisabledRulesDoNotCount() {
        assertEquals(ListeningDecision.ALLOW, decide(unlocked = true, reached = true, task = true))
        assertEquals(ListeningDecision.ALLOW, decide(active = false, reached = true))
    }
    @Test fun repeatUsesStrictExceedanceAndItsOwnIgnoreWindow() {
        assertEquals(ListeningDecision.COUNT, decide(repeat = true, reached = true))
        assertEquals(ListeningDecision.WARN, decide(repeat = true, repeatPaused = true))
        assertEquals(ListeningDecision.COUNT, decide(repeat = true, repeatPaused = true, confirmed = true))
    }
    @Test fun screenOnlyRulesCannotBeBypassedByHeadsetConfirmation() {
        assertEquals(ListeningDecision.OPEN_APP, decide(all = true, active = false, confirmed = true))
        assertEquals(ListeningDecision.OPEN_APP, decide(task = true, confirmed = true))
        assertEquals(ListeningDecision.COUNT, decide(task = true, repeat = true))
        assertEquals(ListeningDecision.OPEN_APP, decide(task = true, repeat = true, repeatPaused = true, confirmed = true))
    }
}

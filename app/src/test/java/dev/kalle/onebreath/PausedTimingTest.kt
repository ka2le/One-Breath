package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class PausedTimingTest {
    private val setup = guidedConfiguration(GuidedMeditations.first)
        .copy(guidedPauseSeconds = 54, guidanceSections = 5).normalized()
    private val plan = GuidedPreview(7).plan(setup)!!
    private val paused = TimerSession(durationMs = GuidedPlan.resolve(plan).durationMs, remainingMs = 245_000,
        status = TimerStatus.PAUSED, guidedAudioId = setup.guidedAudioId, guidedMixPlan = plan, startedElapsedMs = 123)
    private val original = PausedEdit(setup, paused, "saved")

    @Test fun eitherSliderOrBothCanReturnToTheSameCheckpoint() {
        val shortcut = setup.copy(guidedPauseSeconds = 53, guidanceSections = 9).normalized()
        assertNotEquals(setup.minutes, shortcut.minutes)
        for (edit in listOf(shortcut, setup.copy(guidedPauseSeconds = 53).normalized(),
            setup.copy(guidanceSections = 9).normalized())) {
            val ready = paused.reconfigured(edit)!!
            assertTrue(original.canRestoreTiming(edit, ready))
            assertFalse(original.matches(edit, ready))
            val reversed = edit.copy(guidedPauseSeconds = 54, guidanceSections = 5).normalized()
            assertFalse(original.canRestoreTiming(reversed, ready))
            assertTrue(original.matches(reversed, ready))
        }
        assertEquals(245_000L, original.session.remainingMs)
        assertEquals(plan, original.session.guidedMixPlan)
    }

    @Test fun excludesUnrelatedEditsAndLiveOrReplacedSessions() {
        val edit = setup.copy(guidedPauseSeconds = 0).normalized()
        val ready = paused.reconfigured(edit)!!
        for (other in listOf(edit.withVoice(GuidedVoice.GLEN), guidedConfiguration(GuidedMeditations.bodyScan).normalized(),
            initialTimerConfiguration(), edit.copy(cues = emptyMap()), edit.copy(intervalSeconds = 60))) {
            assertFalse(original.canRestoreTiming(other, paused.reconfigured(other)!!))
        }
        assertFalse(original.canRestoreTiming(edit, paused))
        assertFalse(original.canRestoreTiming(edit, ready.start(2000)))
        assertFalse(original.canRestoreTiming(edit, ready.copy(guidedAudioId = GuidedMeditations.glenBreath.id)))
        val timer = PausedEdit(initialTimerConfiguration(), TimerSession(status = TimerStatus.PAUSED), null)
        assertFalse(timer.canRestoreTiming(timer.configuration.copy(minutes = 5), TimerSession()))
    }
}

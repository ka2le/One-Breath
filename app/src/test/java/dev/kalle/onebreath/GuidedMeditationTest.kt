package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class GuidedMeditationTest {
    @Test fun recordingDurationIncludesMeasuredSpeechAndWholeSecondPracticePauses() {
        val configuration = guidedConfiguration(GuidedMeditations.first).normalized()
        assertEquals(GuidedPauses.durationMs(GuidedMeditations.first.id,53), configuration.durationMs)
        assertEquals(11, configuration.minutes)
        assertEquals("10:03", timeLabel(configuration.durationMs))
        assertEquals(0, configuration.intervalSeconds)
        assertTrue(configuration.cues.getValue(ChimeEvent.INTERVAL).entries.isEmpty())
        assertEquals(ChimeSound.DOUBLE, configuration.cues.getValue(ChimeEvent.START).sound)
        assertEquals(ChimeSound.DOUBLE, configuration.cues.getValue(ChimeEvent.END).sound)
    }
    @Test fun renamingKeepsMediaIdentityAndSettingsAndAllowsDuplicateNames() {
        val original = listOf(MeditationPreset("g", "Guided Meditation", guidedConfiguration()),
            MeditationPreset("t", "Default", initialTimerConfiguration()))
        val renamed = original.renamePreset("g", " Default ")
        assertEquals("Default", renamed.first().name)
        assertEquals(original.first().id, renamed.first().id)
        assertEquals(original.first().configuration, renamed.first().configuration)
        assertEquals(original[1], renamed[1])
        assertEquals(renamed, renamed.renamePreset("g", "  "))
        assertEquals(renamed, renamed.renamePreset("missing", "New"))
    }
    @Test fun startCueDoesNotConsumeNarrationTimeAndPauseResumeKeepsPosition() {
        val waiting = TimerSession(durationMs = 648_734, guidedAudioId = GuidedMeditations.first.id,
            status = TimerStatus.RUNNING, waitingForAudio = true)
        assertEquals(waiting, waiting.tick(5000).session)
        val running = waiting.start(5000)
        assertEquals(647_734L, running.tick(6000).session.remainingMs)
        val paused = running.pause(6200)
        assertEquals(647_534L, paused.remainingMs)
        assertFalse(paused.waitingForAudio)
        assertEquals(647_534L, paused.start(20_000).tick(20_000).session.remainingMs)
        assertTrue(paused.start(20_000).tick(20_000 + 647_534).finished)
    }
    @Test fun timerDefaultRetainsTheCapturedMixedQueueAndIndependentGuidedCues() {
        val configuration = initialTimerConfiguration().normalized()
        assertNull(configuration.guidedAudioId)
        assertEquals(600_000L, configuration.durationMs)
        assertEquals(60, configuration.intervalSeconds)
        assertEquals(10, configuration.cues.getValue(ChimeEvent.INTERVAL).entries.size)
        assertEquals(ChimeVibration.DOUBLE, configuration.cues.getValue(ChimeEvent.INTERVAL).entries[7].vibration)
        assertEquals(ChimeSound.FIFTH_DOUBLE, configuration.cues.getValue(ChimeEvent.START).sound)
        assertEquals(ChimeSound.DOUBLE, guidedConfiguration().cues.getValue(ChimeEvent.START).sound)
    }
    @Test fun unknownMediaIdentityFallsBackToARealTimerWithoutInventingAudio() {
        val configuration = initialTimerConfiguration().copy(guidedAudioId = "missing").normalized()
        assertNull(configuration.guidedAudioId)
        assertEquals(600_000L, configuration.durationMs)
    }
}

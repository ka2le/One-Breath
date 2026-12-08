package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class MeditationTypeTest {
    @Test fun everyPresetIdentityCanChangeTypeWithoutChangingSavedSetup() {
        val timer = initialTimerConfiguration().normalized()
        for(id in listOf("default-timer", "guided-meditation", "body-scan", "custom")) {
            val original = MeditationPreset(id, "My practice", timer)
            val edited = original.edited(timer.withType(MeditationType.BODY_SCAN))
            assertEquals(id, edited.id)
            assertEquals(original.name, edited.name)
            assertEquals(MeditationType.BODY_SCAN, MeditationType.of(edited.current))
            assertEquals(GuidedVoice.GLEN, GuidedVoice.selected(edited.current))
            assertEquals(timer, edited.configuration)
            assertEquals(original, edited.reset())
            assertEquals(edited.current, edited.saved().configuration)
        }
    }
    @Test fun guidedTypeChangesKeepNearestDurationAndSupportedVoice() {
        val source = guidedConfiguration().copy(mixItUp = true, guidedPauseSeconds = 80).normalized()
        val body = source.withType(MeditationType.BODY_SCAN)
        assertEquals(GuidedVoice.HENRY, GuidedVoice.selected(body))
        assertFalse(body.mixItUp)
        assertTrue(abs(source.durationMs - body.durationMs) <= 15_000)
        val breath = body.withType(MeditationType.BREATH)
        assertEquals(GuidedVoice.HENRY, GuidedVoice.selected(breath))
        assertTrue(abs(body.durationMs - breath.durationMs) <= 5_000)
        assertEquals(0, body.intervalSeconds)
        assertEquals(ChimeCue(ChimeSound.DOUBLE), body.cues[ChimeEvent.END])
    }
    @Test fun choosingSameTypePreservesEveryEditAndMixedVoice() {
        val source = guidedConfiguration().copy(mixItUp = true, guidedPauseSeconds = 20).normalized()
        assertEquals(source, source.withType(MeditationType.BREATH))
        val timer = initialTimerConfiguration().copy(minutes = 15, intervalSeconds = 120).normalized()
        assertEquals(timer, timer.withType(MeditationType.CHIMES))
    }
    @Test fun returningToChimesProducesUsableMinuteTimerAndCompleteQueues() {
        val source = guidedConfiguration(GuidedMeditations.defaultBodyScan).normalized()
        val timer = source.withType(MeditationType.CHIMES)
        assertNull(timer.guidedAudioId)
        assertNull(timer.guidedPauseSeconds)
        assertFalse(timer.mixItUp)
        assertTrue(timer.minutes in 1..180)
        assertTrue(abs(timer.durationMs - source.durationMs) <= 30_000)
        assertEquals(initialTimerConfiguration().cues, timer.cues)
        assertTrue(timer.intervalSeconds in chimeIntervals(timer.minutes))
    }
    @Test fun deletedStarterUndoPreservesBothTypesAndIdentity() {
        val original = MeditationPreset("guided-meditation", "Renamed", guidedConfiguration().normalized())
            .edited(initialTimerConfiguration())
        val restored = PresetDeletion(original, 1).restoreInto(emptyList()).single()
        assertEquals(original, restored)
        assertEquals(MeditationType.CHIMES, MeditationType.of(restored.current))
        assertEquals(MeditationType.BREATH, MeditationType.of(restored.configuration))
    }
}

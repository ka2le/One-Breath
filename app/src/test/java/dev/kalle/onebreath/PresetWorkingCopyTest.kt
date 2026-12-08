package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class PresetWorkingCopyTest {
    private val basic = MeditationPreset("basic", "Basic", initialTimerConfiguration().normalized())
    @Test fun changingAndReturningKeepsWorkingCopyAndOriginalSavedSetup() {
        val edited = basic.edited(basic.current.copy(minutes = 15))
        val library = listOf(edited, MeditationPreset("breath-copy", "Breath", guidedConfiguration().normalized()))
        assertEquals(15, library.first { it.id == "basic" }.current.minutes)
        assertEquals(10, library.first { it.id == "basic" }.configuration.minutes)
        assertTrue(edited.changed)
        assertEquals(60, edited.current.intervalSeconds)
    }
    @Test fun saveAndResetAreIndependentAndApplyToCompleteSettings() {
        val changed = basic.edited(basic.current.copy(minutes = 15, intervalSeconds = 120,
            cues = mapOf(ChimeEvent.START to ChimeCue(ChimeSound.OFF))))
        assertEquals(basic, changed.reset())
        val saved = changed.saved()
        assertFalse(saved.changed)
        assertEquals(saved, saved.edited(saved.current.copy(minutes = 30)).reset())
        assertEquals(changed.current.cues, saved.configuration.cues)
    }
    @Test fun newCopyUsesCurrentAsBothVersionsWithoutChangingSource() {
        val source = basic.edited(basic.current.copy(minutes = 15))
        val copied = emptyList<MeditationPreset>().savePreset("new", "NEW MEDITATION", source.current).single()
        assertEquals(source.current, copied.current)
        assertEquals(copied.current, copied.configuration)
        assertFalse(copied.isStarter)
        assertEquals(10, source.configuration.minutes)
    }
    @Test fun renamingPreservesBothVersionsAndStableIdentity() {
        val source = listOf(basic.copy(id = "default-timer").edited(basic.current.copy(minutes = 15)))
        val renamed = source.renamePreset("default-timer", "Evening").single()
        assertEquals("Evening", renamed.name)
        assertEquals(source.single().current, renamed.current)
        assertEquals(source.single().configuration, renamed.configuration)
        assertTrue(renamed.isStarter)
    }
    @Test fun legacySeedPreservesExistingNamesAndEdits() {
        val renamed = basic.copy(id = "default-timer", name = "My timer").edited(basic.current.copy(minutes = 15))
        val migrated = listOf(renamed).withBasePresets()
        assertEquals(3, migrated.size)
        assertEquals(renamed, migrated.first())
        assertEquals(3, migrated.count { it.isStarter })
        assertEquals(migrated, migrated.withBasePresets())
    }
    @Test fun deletionUndoIncludesWorkingEditsAndSavedSetup() {
        val changed = basic.edited(basic.current.copy(minutes = 15))
        assertEquals(changed, PresetDeletion(changed, 0).restoreInto(emptyList()).single())
    }
    @Test fun interruptingExpiredTimerDoesNotCountAsCompletion() {
        val interrupted = TimerSession().start(100).interrupted(700_000)
        assertEquals(TimerStatus.PAUSED, interrupted.status)
        assertEquals(0L, interrupted.remainingMs)
        assertEquals(0L, interrupted.deadlineMs)
    }
    @Test fun guidedSwitchUsesMediaPositionAndCancelsPreparation() {
        val session = TimerSession(guidedAudioId = "guided-meditation", waitingForAudio = true)
            .copy(status = TimerStatus.RUNNING)
        assertEquals(588_000L, session.interrupted(999_999, 12_000).remainingMs)
        assertEquals(600_000L, session.interrupted(999_999).remainingMs)
        assertFalse(session.interrupted(999_999).waitingForAudio)
    }
}

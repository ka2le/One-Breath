package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class PresetWorkingCopyTest {
    private val basic = MeditationPreset("basic", "Basic", initialTimerConfiguration().normalized())
    @Test fun legacyDraftBecomesASeparateSnapshotAndLeavesOriginalLoadable() {
        val edited = basic.edited(basic.configuration.copy(minutes = 15))
        val library = listOf(edited).asSnapshots(" (edited)")
        assertEquals(basic, library.first())
        assertEquals("Basic (edited)", library.last().name)
        assertEquals(15, library.last().configuration.minutes)
        assertNotEquals(basic.id, library.last().id)
        assertEquals(library, library.asSnapshots(" (edited)"))
    }
    @Test fun renameOnlyTheOriginalSplitAttentionStarter() {
        val starter = MeditationPreset("together","Together",guidedConfiguration(GuidedMeditations.together).normalized())
        val custom = starter.copy(id = "copy")
        val restored = listOf(starter,custom).asSnapshots(" (edited)")
        assertEquals(starter.copy(name = "Split attention"),restored.first())
        assertEquals(custom,restored.last())
        val renamed = starter.copy(name = "Rest")
        assertEquals(renamed,listOf(renamed).asSnapshots(" (edited)").single())
    }
    @Test fun newCopyUsesCurrentWithoutChangingSource() {
        val setup = basic.configuration.copy(minutes = 15)
        val library = listOf(basic).savePreset("new","Basic",setup)
        assertEquals(2, library.size)
        assertEquals(basic, library.first())
        assertEquals(setup, library.last().configuration)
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
        assertEquals(588_000L, session.start(100).interrupted(999_999, 12_000).remainingMs)
        assertEquals(600_000L, session.interrupted(999_999, 12_000).remainingMs)
        assertEquals(600_000L, session.interrupted(999_999).remainingMs)
        assertFalse(session.interrupted(999_999).waitingForAudio)
    }
}

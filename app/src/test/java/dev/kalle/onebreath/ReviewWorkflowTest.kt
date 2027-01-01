package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ReviewWorkflowTest {
    @Test fun onlyMeditateChangesTheNextFreshLauncherTab() {
        fun launch(saved: Boolean = false) =
            MainTab.initial(normalLaunch = true, lastTabMeditate = saved, reminder = false)

        assertEquals(MainTab.BLOCK, launch())
        val reopened = launch(MainTab.MEDITATE.reopenMeditation)
        assertEquals(MainTab.MEDITATE, reopened)
        assertEquals(MainTab.MEDITATE, launch(reopened.reopenMeditation))
        assertEquals(MainTab.BLOCK, launch(MainTab.HISTORY.reopenMeditation))
        assertEquals(MainTab.BLOCK, launch(MainTab.BLOCK.reopenMeditation))
    }

    @Test fun notificationDestinationsTakePrecedenceOverTheLastTab() {
        for (saved in listOf(false, true)) {
            assertEquals(MainTab.MEDITATE, MainTab.initial(normalLaunch = false, lastTabMeditate = saved, reminder = true))
            assertEquals(MainTab.BLOCK, MainTab.initial(normalLaunch = false, lastTabMeditate = saved, reminder = false))
        }
    }

    @Test fun deletionAndUndoOnlyDisambiguateSameNamesWithDifferentTimes() {
        val preview = GuidedPreview(1)
        val name = "After school pickup Tuesday"
        val ten = MeditationPreset("ten", name, configuration())
        val one = MeditationPreset("one", name, configuration().copy(minutes = 1))
        val unique = one.copy(name = "Thursday")
        val deletion = PresetDeletion(ten, 1, preview.durationMs(ten.configuration))
        val question = preview.deletionLabel(ten, listOf(one, ten, unique))
        assertEquals("$name (10:00)", question)
        assertEquals(question, preview.deletionLabel(deletion.preset, listOf(one, unique), targetMs = deletion.durationMs))
        assertEquals(name, preview.deletionLabel(ten, listOf(ten, unique, ten.copy(id = "same-time"))))
        assertEquals("Thursday", preview.deletionLabel(unique, listOf(one, ten)))
        assertEquals("Thursday (10:00)", preview.deletionLabel(ten, listOf(ten, unique), label = "Thursday"))
    }

    @Test fun undoKeepsTheConfirmedGuidedDurationAcrossNewPreviews() {
        // Full-length Glen sessions compensate for varying takes. Shortened routes can vary.
        val guided = MeditationPreset("guide", "Morning", guidedConfiguration(GuidedMeditations.first)
            .copy(guidanceSections = 5, guidedPauseSeconds = 54).normalized())
        val other = MeditationPreset("timer", "Morning", configuration().copy(minutes = 1))
        val confirmed = GuidedPreview(1).durationMs(guided.configuration)
        val later = (2..100).asSequence().map { GuidedPreview(it) }.first {
            timeLabel(it.durationMs(guided.configuration)) != timeLabel(confirmed)
        }
        assertEquals("Morning (${timeLabel(confirmed)})", later.deletionLabel(guided, listOf(other), targetMs = confirmed))
    }

    @Test fun undoRestoresExactSnapshotAndPositionWithoutOverwritingOtherEdits() {
        val snapshot = MeditationPreset("deleted", "Sit", configuration())
        val first = snapshot.copy(id="first")
        val last = snapshot.copy(id="last")
        val deletion = PresetDeletion(snapshot, 1)
        val edited = first.copy(name="Changed afterwards")
        assertEquals(listOf(edited, snapshot, last), deletion.restoreInto(listOf(edited, last)))
        assertEquals(listOf(snapshot), PresetDeletion(snapshot, 3).restoreInto(emptyList()))
    }
    @Test fun undoNeverDuplicatesOrOverwritesAnExistingIdentity() {
        val original = MeditationPreset("same", "Before", configuration())
        val later = original.copy(name="After")
        assertEquals(listOf(later), PresetDeletion(original, 0).restoreInto(listOf(later)))
    }
    @Test fun weekMonthWindowsContainTheSameDateAcrossBoundaries() {
        val now = LocalDate.of(2026, 12, 3)
        listOf(0L, 6L, 7L, 29L, 30L, 31L, 365L).forEach { age ->
            val selected = now.minusDays(age)
            listOf(7, 30, 7, 30).forEach { count ->
                val end = historyPeriodEnd(now, selected, count)
                assertFalse(selected.isAfter(end))
                assertFalse(selected.isBefore(end.minusDays(count-1L)))
                assertFalse(end.isAfter(now))
            }
        }
    }
    @Test fun midnightKeepsTheInvestigatedDateInsideTheNewPeriod() {
        val selected = today.minusDays(6)
        val end = historyPeriodEnd(today.plusDays(1), selected, 7)
        assertEquals(today.minusDays(6), end)
        assertEquals(today, historyPeriodEnd(today.plusDays(1), today, 7).minusDays(1))
    }
    private val today = LocalDate.of(2026, 11, 26)
    private fun configuration() = MeditationConfiguration(10, 60, mapOf(
        ChimeEvent.START to ChimeCue(ChimeSound.OFF),
        ChimeEvent.INTERVAL to ChimeCue(listOf(ChimeStep(ChimeSound.WOOD), ChimeStep(ChimeSound.WOOD),
            ChimeStep(vibration = ChimeVibration.WAVE))),
        ChimeEvent.END to ChimeCue(ChimeSound.GONG, ChimeVibration.DOUBLE)))

    @Test fun knownTodayOutcomeIsDisplayedWithoutEarningACompletedDay() {
        val over = DayRecord(blockingTracked = true, limitExceeded = true)
        assertEquals(LimitDayStatus.OVER_LIMIT, limitDayStatus(today, today, over))
        assertNull(completedLimitValue(today, today, over))
        assertEquals(0, currentLimitStreak(mapOf(today to over, today.minusDays(1) to DayRecord(blockingTracked = true)), today))
    }
    @Test fun provisionalUnknownAndCompletedOutcomesRemainDifferent() {
        val tracked = DayRecord(blockingTracked = true)
        assertEquals(LimitDayStatus.ON_TRACK, limitDayStatus(today, today, tracked))
        assertEquals(LimitDayStatus.NOT_TRACKED, limitDayStatus(today, today, null))
        assertNull(completedLimitValue(today, today, tracked))
        assertEquals(LimitDayStatus.WITHIN_LIMITS, limitDayStatus(today.minusDays(1), today, tracked))
        assertEquals(1L, completedLimitValue(today.minusDays(1), today, tracked))
        assertEquals(0L, completedLimitValue(today.minusDays(1), today, tracked.copy(limitExceeded = true)))
    }
    @Test fun todayDoesNotCreateFalseCompletePeriodDeltas() {
        val tracked = DayRecord(blockingTracked = true)
        assertNull(periodDelta(listOf(completedLimitValue(today, today, tracked)), listOf(1L)))
        assertEquals(LimitDayStatus.WITHIN_LIMITS, limitDayStatus(today, today.plusDays(1), tracked))
    }
    @Test fun enabledButStoppedIsNeitherOffNorRunning() {
        assertEquals("Enabled, not running", BlockingPresentation(true, false).stateDescription)
        assertFalse(BlockingPresentation(true, false).active)
        assertTrue(BlockingPresentation(true, true).active)
        assertEquals("Off", BlockingPresentation(false, true).stateDescription)
        assertFalse(BlockingPresentation(false, true).active)
    }
    @Test fun presetsKeepDuplicatesVibrationAndExplicitSilence() {
        val original = configuration()
        val result = emptyList<MeditationPreset>().savePreset("a", " Morning ", original).single()
        assertEquals("Morning", result.name)
        assertEquals(original, result.configuration)
        assertEquals(3, result.configuration.cues.getValue(ChimeEvent.INTERVAL).entries.size)
        assertTrue(result.configuration.cues.getValue(ChimeEvent.START).entries.isEmpty())
    }
    @Test fun sameNamePresetsHaveIndependentIdentityAndReplacement() {
        val values = emptyList<MeditationPreset>().savePreset("a", "Sit", configuration()).savePreset("b", "Sit", configuration())
        val edited = values.savePreset("a", "Sit", configuration().copy(minutes = 20))
        assertEquals(2, edited.size)
        assertEquals(20, edited.first().configuration.minutes)
        assertEquals(values[1], edited[1])
        assertEquals(10, values.first().configuration.minutes)
    }
    @Test fun invalidNamesCannotCreateOrEraseAPreset() {
        val values = emptyList<MeditationPreset>().savePreset("a", "Sit", configuration())
        assertEquals(values, values.savePreset("a", "  ", configuration().copy(minutes = 20)))
        assertEquals(values, values.savePreset("", "Sit", configuration()))
    }
    @Test fun normalizedSnapshotBoundsSettingsAndCopiesQueueCollections() {
        val steps = mutableListOf(ChimeStep(ChimeSound.WOOD))
        val value = MeditationConfiguration(999, 999999, mapOf(ChimeEvent.INTERVAL to ChimeCue(steps))).normalized()
        steps.clear()
        assertEquals(180, value.minutes)
        assertTrue(value.intervalSeconds < 180 * 60)
        assertEquals(3, value.cues.size)
        assertEquals(1, value.cues.getValue(ChimeEvent.INTERVAL).entries.size)
    }
}

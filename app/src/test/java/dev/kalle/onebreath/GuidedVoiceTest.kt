package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class GuidedVoiceTest {
    private val henry = guidedConfiguration().normalized()
    private val glen = guidedConfiguration(GuidedMeditations.glenBreath).normalized()
    @Test fun voiceOptionsAreScopedToTheirPractice() {
        assertEquals(listOf("Glen", "Henry", "Henry Mixed"), GuidedVoice.options(henry.guidedAudioId).map { it.label })
        assertEquals(GuidedVoice.options(henry.guidedAudioId), GuidedVoice.options(glen.guidedAudioId))
        assertEquals(listOf(GuidedVoice.GLEN, GuidedVoice.HENRY), GuidedVoice.options("body-scan"))
        assertEquals(GuidedVoice.options("body-scan"), GuidedVoice.options("body-scan-glen-a"))
        assertTrue(GuidedVoice.options(null).isEmpty())
        assertEquals(GuidedMeditations.glenBreath, GuidedMeditations.defaultBreath)
    }
    @Test fun baseDefaultUsesGlenWithoutRenamingOrReplacingPresetIdentity() {
        val base = emptyList<MeditationPreset>().withBasePresets().first { it.id == "guided-meditation" }
        assertEquals("Breath", base.name)
        assertEquals(glen, base.current)
        assertTrue(base.isStarter)
        assertEquals("guided-meditation", GuidedMeditations.basePresetId(glen.guidedAudioId))
    }
    @Test fun voiceSwitchKeepsWholePracticeAndNearestDuration() {
        val twenty = henry.copy(guidedPauseSeconds = GuidedPauses.forMinutes(henry.guidedAudioId!!, 20)).normalized()
        for(voice in GuidedVoice.entries) {
            val result = twenty.withVoice(voice)
            assertEquals(voice, GuidedVoice.selected(result))
            assertTrue(abs(result.durationMs - twenty.durationMs) <= 4000)
            assertEquals(0, result.intervalSeconds)
            assertEquals(ChimeCue(ChimeSound.DOUBLE), result.cues[ChimeEvent.START])
            assertEquals(result, result.withVoice(voice))
        }
        assertFalse(henry.withVoice(GuidedVoice.GLEN).mixItUp)
        assertTrue(glen.withVoice(GuidedVoice.HENRY_MIXED).mixItUp)
    }
    @Test fun upgradeChangesOnlyUnmixedBuiltInBreathAndRetainsVersionsAndNames() {
        val old = MeditationPreset("guided-meditation", "My breath", henry, henry.copy(guidedPauseSeconds = 80).normalized())
        val custom = old.copy(id = "my-copy")
        val migrated = listOf(old, custom).withGlenDefault()
        assertEquals("My breath", migrated[0].name)
        assertEquals(GuidedVoice.GLEN, GuidedVoice.selected(migrated[0].configuration))
        assertEquals(GuidedVoice.GLEN, GuidedVoice.selected(migrated[0].current))
        assertTrue(migrated[0].changed)
        assertEquals(custom, migrated[1])
        assertEquals(migrated, migrated.withGlenDefault())
        val mixed = old.copy(current = henry.copy(mixItUp = true))
        assertEquals(mixed.current, listOf(mixed).withGlenDefault().single().current)
    }
    @Test fun activeLegacyCurrentRemainsHenryWhileSavedDefaultBecomesGlen() {
        val old = MeditationPreset("guided-meditation", "My breath", henry)
        val migrated = listOf(old).withGlenDefault(preserveCurrent = true).single()
        assertEquals(henry, migrated.current)
        assertEquals(GuidedVoice.GLEN, GuidedVoice.selected(migrated.configuration))
        assertEquals(old.name, migrated.name)
        assertEquals(old.id, migrated.id)
    }
    @Test fun glenPlansUseOnlyDeliveredAClipsAndPreserveEveryClosingJoinAndTail() {
        for(seconds in listOf(0, 1, 52, 100, 300)) {
            val config = glen.copy(guidedPauseSeconds = seconds).normalized()
            val plan = GuidedPlan.choose(config, Random(4))!!
            val timeline = GuidedPlan.resolve(plan)
            assertEquals(config.durationMs, timeline.durationMs)
            assertEquals("breath-glen-a", timeline.recording)
            assertEquals(22, timeline.spans.size)
            assertTrue(timeline.spans.all { it.clip.startsWith("breath-glen-a/") && !it.clip.endsWith("opening-b") })
            assertEquals(GlenBreathCatalog.frames.values.sum(), timeline.spans.sumOf { it.frames })
            val end = timeline.spans.takeLast(5)
            assertEquals(listOf(2L,3L,6L,5L).map { it*GuidedMix.RATE }, end.zipWithNext().map { (a,b) -> b.start-a.start-a.frames })
            assertEquals(362080L, timeline.frames-end.last().start-end.last().frames)
            assertEquals(timeline, GuidedPlan.resolve(plan))
            assertTrue(GuidedPlan.validFor(plan, glen.guidedAudioId, config.durationMs))
        }
        assertEquals(52, GuidedPauses.defaultSeconds(glen.guidedAudioId!!))
        assertEquals("10:00", timeLabel(glen.durationMs))
    }
    @Test fun glenBodyUsesItsOwnClipBoundariesJoinsAndProtectedQuiet() {
        val id = GuidedMeditations.glenBodyScan.id
        assertEquals(BodyScanCatalog.sections.map { it.id }, GlenBodyScanCatalog.sections.map { it.id })
        for(seconds in listOf(0, 9, 18, 30)) {
            val config = guidedConfiguration(GuidedMeditations.glenBodyScan).copy(guidedPauseSeconds = seconds).normalized()
            val timeline = GuidedPlan.resolve(GuidedPlan.choose(config)!!)
            assertEquals(48, timeline.spans.size)
            assertEquals(config.durationMs, timeline.durationMs)
            assertTrue(timeline.spans.all { it.clip.startsWith("body-scan-glen-a/") })
            val closing = timeline.spans.takeLast(5)
            assertEquals(listOf(2L,3L,6L,5L).map { it*GuidedMix.RATE }, closing.zipWithNext().map { (a,b) -> b.start-a.start-a.frames })
            assertEquals(GlenBodyScanCatalog.sections.last().quietAfter, timeline.frames-closing.last().start-closing.last().frames)
            val reminder = timeline.spans.indexOfFirst { it.clip.endsWith("body-v2-return--opening-a") }
            val before = timeline.spans[reminder-1]
            assertEquals((12L+seconds)*GuidedMix.RATE, timeline.spans[reminder].start-before.start-before.frames)
        }
        val extraJoins = setOf("leg-support", "return", "chest", "upper-arms", "neck-wide")
        for(name in extraJoins) {
            assertEquals(emptyList<Long>(), BodyScanCatalog.sections.first { it.id == name }.pauses)
            assertEquals(listOf(88200L), GlenBodyScanCatalog.sections.first { it.id == name }.pauses)
        }
        assertEquals(18, GuidedPauses.defaultSeconds(id))
        assertEquals("14:03", timeLabel(guidedConfiguration(GuidedMeditations.glenBodyScan).durationMs))
        assertEquals(0, GuidedPcm.tailFrames("body-scan-glen-a/body-v2-feet--shared"))
    }
    @Test fun bodyVoicesPreserveDurationAndIndependentSavedCurrentVersions() {
        val henryBody = guidedConfiguration(GuidedMeditations.bodyScan).normalized()
        val glenBody = henryBody.withVoice(GuidedVoice.GLEN)
        assertEquals(GuidedMeditations.glenBodyScan.id, glenBody.guidedAudioId)
        assertTrue(abs(glenBody.durationMs-henryBody.durationMs) <= 14000)
        assertEquals(glenBody, glenBody.withVoice(GuidedVoice.HENRY_MIXED))
        assertEquals(GuidedMeditations.bodyScan.id, glenBody.withVoice(GuidedVoice.HENRY).guidedAudioId)
        assertEquals("body-scan", GuidedMeditations.basePresetId(glenBody.guidedAudioId))
        val old = MeditationPreset("body-scan", "My scan", henryBody)
        val active = listOf(old).withGlenBodyDefault(preserveCurrent = true).single()
        assertEquals(henryBody, active.current)
        assertEquals(glenBody, active.configuration)
        assertEquals(old.name, active.name)
        val custom = old.copy(id = "custom")
        assertEquals(custom, listOf(custom).withGlenBodyDefault().single())
    }
    @Test fun onlyHenryMixedCanShuffleAndOldPlansStillUseHenry() {
        val fixed = GuidedPlan.choose(henry)!!
        val mixed = GuidedPlan.choose(henry.copy(mixItUp = true), Random(8))!!
        assertTrue(GuidedPlan.resolve(fixed).spans.all { it.clip.startsWith("breath/") })
        assertTrue(GuidedPlan.resolve(mixed).spans.any { it.clip.endsWith("opening-b") })
        assertEquals(GuidedMeditations.first.id, GuidedPlan.resolve(mixed).recording)
        assertFalse(glen.copy(mixItUp = true).normalized().mixItUp)
        assertEquals(0, GuidedPcm.tailFrames("breath-glen-a/effort--shared"))
    }
    @Test fun voiceChoiceLivesInCurrentCopyUntilExplicitSaveAndCopiesRetainIt() {
        val original = MeditationPreset("copy", "Sit", glen)
        val edited = original.edited(glen.withVoice(GuidedVoice.HENRY_MIXED))
        assertEquals(glen, edited.configuration)
        assertEquals(GuidedVoice.HENRY_MIXED, GuidedVoice.selected(edited.current))
        assertEquals(original, edited.reset())
        assertEquals(edited.current, edited.saved().configuration)
        val copy = emptyList<MeditationPreset>().savePreset("new", "NEW MEDITATION", edited.current).single()
        assertEquals(edited.current, copy.configuration)
        assertEquals(copy.current, copy.configuration)
    }
}

package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class GuidedVoiceTest {
    private val henry = guidedConfiguration(GuidedMeditations.first).normalized()
    private val glen = guidedConfiguration(GuidedMeditations.glenBreath).normalized()
    @Test fun voiceOptionsAreScopedToTheirPractice() {
        assertEquals(listOf("Glen", "Henry"), GuidedVoice.options(henry.guidedAudioId).map { it.label })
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
    }
    @Test fun upgradeChangesOnlyBuiltInBreathAndRetainsVersionsAndNames() {
        val old = MeditationPreset("guided-meditation", "My breath", henry, henry.copy(guidedPauseSeconds = 80).normalized())
        val custom = old.copy(id = "my-copy")
        val migrated = listOf(old, custom).withGlenDefault()
        assertEquals("My breath", migrated[0].name)
        assertEquals(GuidedVoice.GLEN, GuidedVoice.selected(migrated[0].configuration))
        assertEquals(GuidedVoice.GLEN, GuidedVoice.selected(migrated[0].current))
        assertTrue(migrated[0].changed)
        assertEquals(custom, migrated[1])
        assertEquals(migrated, migrated.withGlenDefault())
    }
    @Test fun activeLegacyCurrentRemainsHenryWhileSavedDefaultBecomesGlen() {
        val old = MeditationPreset("guided-meditation", "My breath", henry)
        val migrated = listOf(old).withGlenDefault(preserveCurrent = true).single()
        assertEquals(henry, migrated.current)
        assertEquals(GuidedVoice.GLEN, GuidedVoice.selected(migrated.configuration))
        assertEquals(old.name, migrated.name)
        assertEquals(old.id, migrated.id)
    }
    @Test fun bodyVoicesPreserveDurationAndIndependentSavedCurrentVersions() {
        val henryBody = guidedConfiguration(GuidedMeditations.bodyScan).normalized()
        val glenBody = henryBody.withVoice(GuidedVoice.GLEN)
        assertEquals(GuidedMeditations.glenBodyScan.id, glenBody.guidedAudioId)
        assertTrue(abs(glenBody.durationMs-henryBody.durationMs) <= 14000)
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
    @Test fun henryBreathAlwaysUsesAutomaticMixing() {
        val fixed = GuidedPlan.choose(henry)!!
        val mixed = GuidedPlan.choose(henry, Random(8))!!
        assertTrue(GuidedPlan.resolve(fixed).spans.all { it.clip.startsWith("breath/") })
        assertTrue(GuidedPlan.resolve(mixed).spans.any { it.clip.endsWith("opening-b") })
        assertEquals(GuidedMeditations.first.id, GuidedPlan.resolve(mixed).recording)
        assertEquals(0, GuidedPcm.tailFrames("breath-glen-a/effort--shared"))
    }
    @Test fun voiceChoiceLivesInCurrentCopyUntilExplicitSaveAndCopiesRetainIt() {
        val original = MeditationPreset("copy", "Sit", glen)
        val edited = original.edited(glen.withVoice(GuidedVoice.HENRY))
        assertEquals(glen, edited.configuration)
        assertEquals(GuidedVoice.HENRY, GuidedVoice.selected(edited.current))
        assertEquals(original, edited.reset())
        assertEquals(edited.current, edited.saved().configuration)
        val copy = emptyList<MeditationPreset>().savePreset("new", "NEW MEDITATION", edited.current).single()
        assertEquals(edited.current, copy.configuration)
        assertEquals(copy.current, copy.configuration)
    }
}

package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class DeepBreathTest {
    private val recording = GuidedMeditations.deepBreath
    private val setup = guidedConfiguration(recording).normalized()

    @Test fun originalCheckpointsKeepCompleteTakesAndTheChestComparisonAtTenMinutes() {
        val groups = listOf(0, 1, 2, 3, 4, 4, 5, 6, 7, 8, 9)
        for (bits in 0 until 1024) {
            val choices = groups.map { if (bits and (1 shl it) == 0) 'a' else 'b' }.joinToString("")
            val plan = "studio-v2;${recording.id};35;$choices"
            val timeline = GuidedPlan.resolve(plan)
            assertEquals(600L * GuidedMix.RATE, timeline.frames)
            assertEquals(timeline, GuidedPlan.resolve(plan))
            assertFalse(GuidedPlan.validFor(plan, GuidedMeditations.defaultBreath.id, 600_000L))
            var index = 0
            choices.forEachIndexed { i, c ->
                val section = if (c == 'a') DeepBreathCatalog.a[i] else DeepBreathCatalog.b[i]
                val start = timeline.spans[index].start
                if (index > 0) {
                    val prior = timeline.spans[index - 1]
                    assertTrue(start - prior.start - prior.frames >= 20L * GuidedMix.RATE)
                }
                for (part in section.parts) {
                    assertEquals(part.copy(start = start + part.start), timeline.spans[index++])
                }
            }
            assertEquals(25, index)
            assertEquals(index, timeline.spans.size)
            assertEquals(timeline.frames, timeline.spans.last().let { it.start + it.frames })
        }
    }

    @Test fun webReadingKeepsEveryCueAndBothComparisons() {
        assertEquals(33, setup.guidedPauseSeconds)
        val plan = GuidedPreview(42).plan(setup)!!
        assertEquals("studio-v2;deep-breath;33;two-inhales-v1", plan)
        val timeline = GuidedPlan.resolve(plan)
        val rate = GuidedMix.RATE.toLong()
        val times = listOf(0,6,18,23,31,45,95,110,160,178,228,244,292,320,332,343,362,381,420,436,473,483,522,530,542,586,593,597)
        assertEquals(times, timeline.spans.map { ((it.start + rate / 2) / rate).toInt() })
        assertEquals(300 * rate, timeline.spans[12].let { it.start + it.frames })
        assertEquals(320 * rate, timeline.spans[13].start)
        assertEquals(600 * rate, timeline.frames)
        assertFalse(GuidedPlan.validFor(plan + "-invalid", recording.id, 600_000))
    }

    @Test fun personalizedSessionsKeepRequiredCuesAcrossAllCutsAndPauses() {
        val rate = GuidedMix.RATE.toLong()
        for (mask in 0..15) for (pause in listOf(0,1,33,300)) {
            val omitted = listOf(4,7,8,9).filterIndexed { i,_ -> mask and (1 shl i) != 0 }
            val plan = if (mask == 0) GuidedPreview(42).plan(setup.copy(guidedPauseSeconds = pause))!!
                else "guided-cut-v2;deep-breath;$pause;${omitted.joinToString(",")};two-inhales-v1"
            val timeline = GuidedPlan.resolve(plan)
            fun at(cue: String) = timeline.spans.single { it.clip == "studio/deep-breath-web-$cue" }
            assertEquals(18 * rate, at("018").start)
            assertEquals(7 * rate, at("018").start - at("006").start - at("006").frames)
            assertEquals(at("018").start + at("018").frames, at("023").start)
            assertEquals(20 * rate, at("320").start - at("292").start - at("292").frames)
            assertEquals(23 * rate, at("343").start - at("320").start)
            assertEquals(at("586"), timeline.spans.takeLast(3).first())
            assertEquals(timeline.frames, timeline.spans.last().let { it.start + it.frames })
            assertEquals(timeline, GuidedPlan.resolve(plan))
        }
    }

    @Test fun oldShortenedCheckpointKeepsTheOriginalClosing() {
        val plan = "guided-cut-v2;deep-breath;13;4,7,8,9;bbbbbbbbbbb"
        val timeline = GuidedPlan.resolve(plan)
        assertEquals("studio/deep-breath-b-D01-1", timeline.spans.first().clip)
        assertEquals("studio/deep-breath-a-D11-1", timeline.spans.takeLast(3).first().clip)
        assertEquals(timeline, GuidedPlan.resolve(plan))
    }

    @Test fun migrationChangesOnlyTheOriginalFullDefault() {
        assertEquals(33, GuidedPauses.revisedDeepBreathPause(recording.id, 35, 11))
        assertEquals(33, GuidedPauses.revisedDeepBreathPause(recording.id, 35, 0))
        assertEquals(35, GuidedPauses.revisedDeepBreathPause(recording.id, 35, 7))
        assertEquals(12, GuidedPauses.revisedDeepBreathPause(recording.id, 12, 11))
        assertEquals(35, GuidedPauses.revisedDeepBreathPause(GuidedMeditations.defaultBreath.id, 35, 9))
    }

    @Test fun upgradingAddsOnlyDeepBreathAndKeepsTheOriginalBreathIndependent() {
        val old = MeditationPreset("guided-meditation", "My breath", guidedConfiguration().normalized())
        val upgraded = listOf(old).withStudioPresets(listOf(recording))
        assertEquals(listOf(old, MeditationPreset("deep-breath", "Deep Breath", setup)), upgraded)
        val renamed = upgraded.renamePreset(recording.id, "Morning")
        assertEquals(renamed, renamed.withStudioPresets(listOf(recording)))
        assertEquals(renamed.dropLast(1), renamed.dropLast(1).withStudioPresets(emptyList()))
        assertEquals(MeditationType.DEEP_BREATH, MeditationType.of(setup))
        assertEquals(listOf(GuidedVoice.GLEN), GuidedVoice.options(recording.id))
        assertEquals(11, setup.guidanceSections)
        assertEquals(600_000L, setup.durationMs)
        assertEquals(0, setup.intervalSeconds)
        assertEquals(ChimeSound.DOUBLE, setup.cues.getValue(ChimeEvent.START).sound)
        assertEquals(ChimeSound.DOUBLE, setup.cues.getValue(ChimeEvent.END).sound)
        assertTrue(setup.cues.getValue(ChimeEvent.INTERVAL).entries.isEmpty())
    }
}

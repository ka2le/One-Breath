package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class DeepBreathTest {
    private val recording = GuidedMeditations.deepBreath
    private val setup = guidedConfiguration(recording).normalized()

    @Test fun allRoutesKeepCompleteTakesAndTheChestComparisonAtTenMinutes() {
        val groups = listOf(0, 1, 2, 3, 4, 4, 5, 6, 7, 8, 9)
        for (bits in 0 until 1024) {
            val choices = groups.map { if (bits and (1 shl it) == 0) 'a' else 'b' }.joinToString("")
            val plan = "studio-v2;${recording.id};${setup.guidedPauseSeconds};$choices"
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

    @Test fun zeroPracticePauseStillLeavesRoomForSeveralNaturalBreathsAndTheClosing() {
        for (count in 7..11) {
            val config = setup.copy(guidedPauseSeconds = 0, guidanceSections = count)
            val timeline = GuidedPlan.resolve(GuidedPreview(42).plan(config)!!)
            val chest = timeline.spans.filter { "-D06-" in it.clip }
            assertEquals(2, chest.size)
            assertEquals(20L * GuidedMix.RATE, chest.last().start - chest.first().start - chest.first().frames)
            assertTrue(timeline.spans.takeLast(3).all { "-D11-" in it.clip })
            assertEquals(timeline.frames, timeline.spans.last().let { it.start + it.frames })
        }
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

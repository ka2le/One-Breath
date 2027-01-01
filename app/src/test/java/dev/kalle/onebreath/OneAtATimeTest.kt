package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class OneAtATimeTest {
    private val recording = GuidedMeditations.oneAtATime
    private val configuration = guidedConfiguration(recording).normalized()

    @Test fun all256CompatibleRoutesKeepCompletePhrasesJoinsAndClosingTail() {
        val group = listOf(0,1,2,3,4,4,4,5,6,7)
        for (bits in 0 until 256) {
            val choices = group.map { if(bits and (1 shl it) == 0) 'a' else 'b' }.joinToString("")
            val token = "studio-v1;${recording.id};${configuration.guidedPauseSeconds};$choices"
            val timeline = GuidedPlan.resolve(token)
            assertEquals(600_000L, timeline.durationMs)
            assertEquals(20, timeline.spans.size)
            assertEquals(timeline, GuidedPlan.resolve(token))
            for (section in 0 until 10) {
                val source = if(choices[section] == 'a') OneAtATimeCatalog.a[section] else OneAtATimeCatalog.b[section]
                val spans = timeline.spans.drop(section*2).take(2)
                assertEquals(source.parts.map { it.clip }, spans.map { it.clip })
                assertEquals(source.parts.map { it.frames }, spans.map { it.frames })
                assertEquals(source.parts[1].start-source.parts[0].frames,
                    spans[1].start-spans[0].start-spans[0].frames)
                assertTrue(spans.all { it.clip.startsWith("studio/one-at-a-time-") })
            }
            val final = timeline.spans.last()
            assertEquals(362080L, timeline.frames-final.start-final.frames)
            assertTrue(timeline.spans.zipWithNext().all { (a,b) -> a.start+a.frames<=b.start })
            assertTrue(GuidedPlan.validFor(token, recording.id, timeline.durationMs))
            assertFalse(GuidedPlan.validFor(token, GuidedMeditations.together.id, timeline.durationMs))
        }
    }

    @Test fun newPlayVariesWhileAStoredRouteRemainsStable() {
        val plans = (0..100).map { GuidedPlan.choose(configuration, Random(it))!! }
        assertTrue(plans.distinct().size > 1)
        plans.forEach { plan ->
            val route = plan.substringAfterLast(';')
            assertEquals(1, route.substring(4,7).toSet().size)
            assertEquals(600_000L, GuidedPlan.resolve(plan).durationMs)
        }
        assertEquals(MeditationType.ONE_AT_A_TIME, MeditationType.of(configuration))
        assertEquals(listOf(GuidedVoice.GLEN), GuidedVoice.options(recording.id))
        assertEquals(ChimeCue(ChimeSound.DOUBLE), configuration.cues[ChimeEvent.START])
        assertEquals(ChimeCue(ChimeSound.DOUBLE), configuration.cues[ChimeEvent.END])
        assertEquals(ChimeCue(ChimeSound.OFF), configuration.cues[ChimeEvent.INTERVAL])
    }

    @Test fun oneTimeAdditionPreservesSplitAttentionCustomRowsAndDeletedOlderStarters() {
        val split = MeditationPreset("together", "My split practice", guidedConfiguration(GuidedMeditations.together).normalized())
        val custom = MeditationPreset("custom", "My timer", initialTimerConfiguration().copy(minutes=17).normalized())
        val prior = listOf(split,custom)
        val upgraded = prior.withStudioPresets(listOf(recording))
        assertEquals(prior, upgraded.take(2))
        assertEquals(listOf("together","custom","one-at-a-time"), upgraded.map { it.id })
        assertEquals(upgraded, upgraded.withStudioPresets(listOf(recording)))
        assertEquals(configuration, upgraded.last().configuration)
        // A renamed/configured new starter is never replaced by the one-time helper.
        val renamed = upgraded.renamePreset(recording.id, "Mine")
        assertEquals(renamed, renamed.withStudioPresets(listOf(recording)))
    }
}

package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class StudioPracticeTest {
    private val all = listOf(GuidedMeditations.glenBreath, GuidedMeditations.glenBodyScan) +
        GuidedMeditations.additions

    @Test fun upgradeAddsOnlyNewStartersAndPreservesSavedAndCurrentSettings() {
        val old = MeditationPreset("guided-meditation", "Mine", guidedConfiguration().normalized(),
            guidedConfiguration(GuidedMeditations.first).normalized())
        val expanded = listOf(old).withStudioPresets()
        assertEquals(old, expanded.first())
        assertEquals(listOf("Mine","Vision","Sound","Split attention","One at a Time","Deep Breath"), expanded.map { it.name })
        assertEquals(expanded, expanded.withStudioPresets())
        for (preset in expanded.drop(1)) {
            assertFalse(preset.changed)
            assertEquals(listOf(GuidedVoice.GLEN), GuidedVoice.options(preset.current.guidedAudioId))
            val type = MeditationType.of(preset.current)
            assertEquals(preset.current, old.current.withType(type))
            assertEquals(preset.current, preset.current.withVoice(GuidedVoice.HENRY))
        }
    }

    @Test fun everySectionUsesItsAvailableRecordingsAndPreservesTiming() {
        for (recording in all) {
            val config = guidedConfiguration(recording).normalized()
            assertEquals(recording.durationMs, config.durationMs)
            val choices = (0..100).map { seed ->
                val plan = GuidedPlan.choose(config, Random(seed))!!
                val timeline = GuidedPlan.resolve(plan)
                assertEquals(recording.durationMs, timeline.durationMs)
                assertEquals(timeline, GuidedPlan.resolve(plan))
                assertEquals(recording.id, timeline.recording)
                assertTrue(timeline.spans.all { it.clip.startsWith("studio/") && GuidedPcm.tailFrames(it.clip) == 0 })
                plan.substringAfterLast(';')
            }
            if (recording == GuidedMeditations.deepBreath) {
                assertEquals(setOf(Studio.TWO_INHALES), choices.toSet())
            } else {
                assertTrue(choices.any { 'a' in it && 'b' in it })
                for (i in choices.first().indices) assertEquals(setOf('a','b'), choices.map { it[i] }.toSet())
            }
            for (seconds in 0..GuidedPauses.MAX_SECONDS) {
                val plan = GuidedPlan.choose(config.copy(guidedPauseSeconds = seconds), Random(seconds))!!
                val t = GuidedPlan.resolve(plan)
                assertTrue(GuidedPlan.validFor(plan, recording.id, t.durationMs))
                assertTrue(t.spans.zipWithNext().all { (a,b) -> a.start + a.frames <= b.start })
                val end = t.spans.last()
                assertEquals(t.frames, end.start + end.frames)
                if (recording == GuidedMeditations.glenBodyScan) {
                    val index = t.spans.indexOfFirst { "-S09-1" in it.clip }
                    val prior = t.spans[index-1]
                    assertTrue(t.spans[index].start - prior.start - prior.frames >= 12L * GuidedMix.RATE)
                }
            }
        }
    }

    @Test fun rejectInterruptedSequencesOrDamagedPlans() {
        for (id in GuidedMeditations.additions.map { it.id }) {
            val practice = if (id == "deep-breath") Studio.originalDeepBreath else Studio[id]!!
            val route = "a".repeat(practice.gaps+1)
            val plan = "studio-v1;" + id + ";" + practice.defaultSeconds + ";"
            assertTrue(GuidedPlan.validFor(plan + route, id, 600_000))
            for (bad in listOf(route.drop(1), route+"a", route.replaceRange(0,1,"c"),
                    route.replaceRange(when(id) { "vision" -> 1..1; "one-at-a-time", "deep-breath" -> 5..5; else -> 2..2 }, "b"))) {
                assertFalse(GuidedPlan.validFor(plan + bad, id, 600_000))
            }
        }
    }

    @Test fun existingPausedGlenPlansStillResolveToTheirOwnFiles() {
        for (recording in all.take(2)) {
            val id = recording.id
            var start = 0L
            val rows = GuidedPauses.sections(id).joinToString(",") { section ->
                val row = section.id + ":0:" + start
                start += (section.openings + section.shared).sumOf { GuidedPauses.lengths(id).getValue(it) } +
                    section.pauses.sum() + section.quietAfter
                row
            }
            val old = "guided-pauses-v3;" + id + ";0;" + rows + ";" + start
            assertTrue(GuidedPlan.resolve(old).spans.all { it.clip.startsWith(id + "/") })
        }
    }
}

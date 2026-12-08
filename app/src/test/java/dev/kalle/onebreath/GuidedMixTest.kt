package dev.kalle.onebreath

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GuidedMixTest {
    @Test fun everySampledPlanKeepsBoundariesExclusionsAndCompletePhrases() {
        val orders = mutableSetOf<List<String>>()
        val variants = mutableSetOf<Int>()
        repeat(1000) { seed ->
            val encoded = GuidedMix.choose(Random(seed))
            val choices = GuidedMix.decode(encoded)
            orders += choices.map { it.section }; variants += choices.map { it.opening }
            assertEquals("arrive-choose", choices.first().section)
            assertEquals(listOf("fresh-sensation", "finish-expanded"), choices.takeLast(2).map { it.section })
            assertEquals(9, choices.map { it.section }.toSet().size)
            assertFalse(choices.any { it.section in setOf("turns", "emotion-return", "fresh-start") })
            val spans = GuidedMix.spans(encoded)
            assertEquals(22, spans.size)
            assertEquals(spans.size, spans.map { it.clip }.toSet().size)
            assertTrue(spans.zipWithNext().all { (a,b) -> a.start + a.frames <= b.start })
            assertTrue(spans.last().start + spans.last().frames + 4 * GuidedMix.RATE <= GuidedMix.FRAMES)
            assertEquals(26_460_000L, GuidedMix.FRAMES)
            val closing = spans.takeLast(5)
            assertEquals(listOf(2L,3L,6L,5L).map { it * GuidedMix.RATE }, closing.zipWithNext().map { (a,b) -> b.start-a.start-a.frames })
            choices.forEach { choice ->
                val section = GuidedMixCatalog.sections.first { it.id == choice.section }
                assertEquals(1, spans.count { it.clip in section.openings })
                assertTrue(section.shared.all { id -> spans.count { it.clip == id } == 1 })
            }
        }
        assertTrue(orders.size > 100); assertEquals(setOf(0,1), variants)
    }
    @Test fun sessionCopyAndPauseResumeKeepTheExactPlan() {
        val plan = GuidedMix.choose(Random(17))
        val session = TimerSession(guidedAudioId=GuidedMeditations.first.id,guidedMixPlan=plan).start(1000)
        assertEquals(plan, session.pause(2000).start(5000).guidedMixPlan)
        assertEquals(plan, GuidedMix.encode(GuidedMix.decode(plan)))
        assertEquals(GuidedMix.spans(plan), GuidedMix.spans(plan))
    }
    @Test fun mixingIsOnlyNormalizedForBreathAndCannotInventOtherRecordings() {
        assertTrue(guidedConfiguration().copy(mixItUp=true).normalized().mixItUp)
        assertFalse(guidedConfiguration(GuidedMeditations.bodyScan).copy(mixItUp=true).normalized().mixItUp)
        assertFalse(initialTimerConfiguration().copy(mixItUp=true).normalized().mixItUp)
        assertEquals(GuidedPauses.durationMs(GuidedMeditations.bodyScan.id,19), guidedConfiguration(GuidedMeditations.bodyScan).durationMs)
        val edited = guidedConfiguration().copy(cues = ChimeEvent.entries.associateWith { ChimeCue(ChimeSound.GONG) }).normalized()
        assertEquals(ChimeSound.DOUBLE, edited.cues.getValue(ChimeEvent.START).sound)
        assertEquals(ChimeSound.DOUBLE, edited.cues.getValue(ChimeEvent.END).sound)
        assertTrue(edited.cues.getValue(ChimeEvent.INTERVAL).entries.isEmpty())
    }
    @Test fun malformedOrDuplicateSessionPlanIsRejectedRatherThanRerolled() {
        val valid = GuidedMix.choose(Random(1))
        listOf("", valid.replace("breath-v3", "unknown"), valid.replace(":0", ":9"), valid.replace("whole-cycle", "turns")).forEach {
            assertTrue(runCatching { GuidedMix.spans(it) }.isFailure)
        }
    }
}

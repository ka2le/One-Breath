package dev.kalle.onebreath

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class BreathGuidanceTest {
    private val voices = listOf(GuidedMeditations.glenBreath, GuidedMeditations.first)
    private val added = listOf("B06", "B07", "B04", "B05")
    private fun labels(n: Int) = (listOf("B01", "B02", "B03", "B08", "B09") + added.take(n - 5)).sorted()

    @Test fun everyOriginalGlenDraftCheckpointKeepsWholeSectionsAndProtectedTail() {
        for (mask in 0 until 512) {
            val variants = CharArray(9) { if ((mask shr it) and 1 == 0) 'a' else 'b' }.concatToString()
            val route = variants.mapIndexed { i, c -> (if (c == 'a') StudioCatalog.breath_a else StudioCatalog.breath_b)[i] }
            val full = GuidedPlan.resolve("studio-v1;breath-glen-a;52;$variants")
            assertEquals(600_000L, full.durationMs)
            var previous = 0L
            for (n in 5..8) {
                val kept = route.filter { it.label in labels(n) }
                val timeline = GuidedPlan.resolve("breath-short-v1;breath-glen-a;52;$n;$variants")
                assertEquals(kept.flatMap { it.parts }.map { it.clip }, timeline.spans.map { it.clip })
                assertEquals(kept.sumOf { it.fixed } + (n - 1) * 52L * GuidedMix.RATE, timeline.frames)
                assertTrue(timeline.frames in (previous + 1) until full.frames)
                previous = timeline.frames
                if (n == 5) assertTrue(timeline.spans.sumOf { it.frames }.toDouble() /
                    full.spans.sumOf { it.frames } in 0.50..0.58)
                val last = timeline.spans.last()
                assertEquals(362080L, timeline.frames - last.start - last.frames)
                assertEquals(full.spans.takeLast(5).map { it.start - full.frames },
                    timeline.spans.takeLast(5).map { it.start - timeline.frames })
            }
        }
    }

    @Test fun henryCutsKeepTheSameShuffleOpeningsJoinsAndFinalBreath() {
        val keys = listOf("arrive-choose", "whole-cycle", "thoughts-return", "details-place",
            "background-return", "breath-differences", "effort", "fresh-sensation", "finish-expanded")
        repeat(64) { seed ->
            val preview = GuidedPreview(seed)
            val setup = guidedConfiguration(GuidedMeditations.first).copy(guidedPauseSeconds = 12)
            val full = GuidedPlan.resolve(preview.plan(setup)!!)
            for (n in 5..8) {
                val plan = preview.plan(setup.copy(guidanceSections = n))!!
                val removed = plan.split(';')[3].split(',').map { it.toInt() }
                val kept = keys.filterIndexed { index, _ -> index + 1 !in removed }
                assertEquals(n, kept.size)
                val actual = GuidedPlan.resolve(plan)
                val expected = full.spans.dropLast(5).filter { span ->
                    span.clip.removePrefix("breath/").substringBefore("--").replace("fresh-start", "fresh-sensation") in kept
                }
                val close = listOf("breath/finish-expanded--opening-a", "breath/finish-expanded--over")
                assertEquals(expected.map { it.clip } + close, actual.spans.map { it.clip })
                val joins = GuidedMixCatalog.sections.dropLast(1).filter { it.id in kept }.sumOf { it.pauses.sum() }
                val quiet = (1 + (n - 1) * 12L) * GuidedMix.RATE
                assertEquals(actual.spans.sumOf { it.frames } + joins + quiet, actual.frames)
            }
        }
    }

    @Test fun clocksShortcutsAndResumeFollowTheChosenTake() {
        for (voice in voices) for (n in 5..9) {
            val setup = guidedConfiguration(voice).copy(guidanceSections = n)
            val preview = GuidedPreview(42)
            var previous = 0L
            for (pause in 0..300) {
                val value = setup.copy(guidedPauseSeconds = pause).normalized()
                val plan = preview.plan(value)!!
                val result = GuidedPlan.resolve(plan)
                assertEquals(result.durationMs, preview.durationMs(value))
                assertTrue(result.durationMs > previous)
                previous = result.durationMs
                assertTrue(result.spans.zipWithNext().all { (a,b) -> a.start + a.frames <= b.start })
                assertEquals(pause, GuidedPauses.forDurationMs(voice.id, value.durationMs, n))
                assertTrue(GuidedPlan.validFor(plan, voice.id, result.durationMs))
            }
            for (minutes in listOf(10,15,20,30)) {
                val target = minutes * 60_000L
                val pause = preview.nearest(voice.id, n, target)
                val ms = preview.durationMs(setup.copy(guidedPauseSeconds = pause))
                assertTrue(abs(target - ms) <= (n - 1) * 510L || (pause == 300 && ms < target))
            }
            val plan = preview.plan(setup)!!
            val paused = TimerSession(durationMs = preview.durationMs(setup), guidedAudioId = voice.id,
                guidedMixPlan = plan).start(0).pause(1000)
            assertEquals(plan, paused.start(2000).guidedMixPlan)
            assertEquals(n, setup.withVoice(GuidedVoice.HENRY).withVoice(GuidedVoice.GLEN).guidanceSections)
        }
    }

    @Test fun defaultsOtherPracticesAndLegacyPlanValidationStayIntact() {
        for (type in MeditationType.entries) {
            val config = initialTimerConfiguration().withType(type).normalized()
            assertEquals(Guidance.full(config.guidedAudioId), config.guidanceSections)
            for (n in listOf(-1, 0, 4, 100)) assertEquals(config, config.copy(guidanceSections = n).normalized())
            if (type != MeditationType.BREATH) {
                assertEquals(config, config.copy(guidanceSections = 5).normalized())
                continue
            }
            assertTrue(GuidedPlan.choose(config, Random(0))!!.startsWith("studio-v2;"))
            assertTrue(GuidedPlan.choose(config.withVoice(GuidedVoice.HENRY))!!.startsWith("guided-pauses-v4;"))
        }
        val good = "breath-short-v1;breath-glen-a;0;5;aaaaaaaaa"
        val ms = GuidedPlan.resolve(good).durationMs
        for (bad in listOf(good.replace(";5;", ";4;"), good.replace(";5;", ";9;"), good.dropLast(1),
            good.replace("breath-glen-a", "vision"), good.replace(";0;", ";301;"), good + "a")) {
            assertFalse(GuidedPlan.validFor(bad, GuidedMeditations.glenBreath.id, ms))
        }
    }
}

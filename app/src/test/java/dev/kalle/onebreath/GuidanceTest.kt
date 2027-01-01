package dev.kalle.onebreath

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GuidanceTest {
    private fun studioSections(id: String, variants: String) = with(StudioCatalog) {
        val (a, b) = when (id) {
            "breath-glen-a" -> breath_a to breath_b
            "body-scan-glen-a" -> body_scan_a to body_scan_b
            "vision" -> vision_a to vision_b
            "sound" -> sound_a to sound_b
            "together" -> together_a to together_b
            "one-at-a-time" -> OneAtATimeCatalog.a to OneAtATimeCatalog.b
            "deep-breath" -> DeepBreathCatalog.a to DeepBreathCatalog.b
            else -> error(id)
        }
        variants.mapIndexed { i, c -> if (c == 'a') a[i] else b[i] }
    }
    private val recordings = with(GuidedMeditations) {
        listOf(first, glenBreath, bodyScan, glenBodyScan) + additions
    }

    @Test fun everyCountDrawsWholeOptionalPassagesAndLeavesTheRemainingOrderAlone() {
        for (recording in recordings) {
            val id = recording.id
            val allowed = when {
                GuidedMeditations.isBreath(id) -> setOf(4,5,6,7)
                GuidedMeditations.isBodyScan(id) -> setOf(4,5,6,7,10,12,15,16,21,23,24,26)
                id == "vision" -> setOf(3,5,6,9)
                id == "sound" -> setOf(4,6,7,8)
                id == "together" -> setOf(2,6,9)
                id == "deep-breath" -> setOf(4,7,8,9)
                else -> setOf(2,3,6,8)
            }
            val full = when {
                GuidedMeditations.isBreath(id) -> 9
                GuidedMeditations.isBodyScan(id) -> 29
                id == "deep-breath" -> 11
                else -> 10
            }
            assertEquals(full - allowed.size..full, Guidance.range(id))
            val draws = mutableSetOf<Int>()
            val seeds = Random(20261217)
            repeat(160) { draw ->
                val preview = GuidedPreview(seeds.nextInt())
                val setup = guidedConfiguration(recording).copy(guidedPauseSeconds = draw % 2 * 300)
                val original = GuidedPlan.resolve(preview.plan(setup)!!)
                val fullClose = when (id) { "one-at-a-time" -> 2; "deep-breath" -> 3; else -> 5 }
                val originalPractice = original.spans.dropLast(fullClose)
                val shortClose = if (id == "deep-breath") {
                    (1..3).map { "studio/deep-breath-a-D11-$it" }
                } else if (Studio[id] == null) {
                    val folder = if (id == "body-scan") "body-scan" else "breath"
                    listOf("$folder/finish-expanded--opening-a", "$folder/finish-expanded--over")
                } else {
                    val eyes = when (id) {
                        "vision", "together", "one-at-a-time" -> "studio/vision-a-V10-2"
                        "sound" -> "studio/sound-a-H10-2"
                        else -> null
                    }
                    listOfNotNull(eyes, "studio/breath-a-B09-1", "studio/breath-a-B09-5")
                }
                var previous = emptyList<String>()
                for (n in Guidance.range(id)) {
                    val config = setup.copy(guidanceSections = n).normalized()
                    val plan = preview.plan(config)!!
                    val omitted = if (n == full) emptySet() else
                        plan.split(';', limit = 5)[3].split(',').map { it.toInt() }.toSet()
                    assertEquals(full - n, omitted.size)
                    assertTrue(allowed.containsAll(omitted))
                    if (n == full - allowed.size + 1) draws += (allowed - omitted).single()
                    val result = GuidedPlan.resolve(plan)
                    val clips = result.spans.map { it.clip }
                    val practice = result.spans.dropLast(if (n == full) fullClose else shortClose.size)
                    val names = practice.map { it.clip }
                    assertEquals(previous, names.filter { it in previous })
                    assertTrue(names.size > previous.size)
                    previous = names
                    assertEquals(original.spans.first(), result.spans.first())
                    assertEquals(result.frames, result.spans.last().let { it.start + it.frames })
                    assertEquals(originalPractice.filter { it.clip in names }.map { it.clip to it.frames },
                        practice.map { it.clip to it.frames })
                    if (n < full) {
                        val ending = result.spans.takeLast(shortClose.size)
                        assertEquals(shortClose, ending.map { it.clip })
                        ending.zipWithNext().forEach { (a,b) ->
                            assertEquals(44100L, b.start - a.start - a.frames)
                        }
                        assertTrue(result.frames - ending.first().start < original.frames - original.spans.takeLast(fullClose).first().start)
                    }
                    assertTrue(result.spans.zipWithNext().all { (a,b) -> a.start + a.frames <= b.start })
                    assertEquals(result.durationMs, preview.durationMs(config))
                    assertEquals(result, GuidedPlan.resolve(plan))
                    if (Studio[id] != null) {
                        val kept = studioSections(id, plan.substringAfterLast(';'))
                            .filterIndexed { i, _ -> i + 1 !in omitted }
                        assertEquals(kept.dropLast(1).flatMap { it.parts }.map { it.clip }, names)
                        if (n == full) assertEquals(kept.last().parts.map { it.clip }, clips.takeLast(fullClose))
                        else assertEquals(kept.dropLast(1).sumOf { it.fixed } +
                            (n - 1) * config.guidedPauseSeconds!! * GuidedMix.RATE.toLong(), result.spans[practice.size].start)
                    } else if (id == GuidedMeditations.bodyScan.id) {
                        val kept = BodyScanCatalog.sections.dropLast(1).filterIndexed { i,_ -> i + 1 !in omitted }
                        assertEquals(kept.flatMap { it.openings + it.shared }.map { "body-scan/$it" }, names)
                    }
                    if (GuidedMeditations.isBodyScan(id)) {
                        val i = clips.indexOfFirst { it.endsWith("paced-return") || "-S09-1" in it }
                        val prior = result.spans[i-1]
                        assertTrue(result.spans[i].start - prior.start - prior.frames >= 12L * GuidedMix.RATE)
                    }
                }
            }
            assertEquals(id, allowed, draws)
        }
    }

    @Test fun shortcutsUseEverySectionAndTheNearestWholeSecondOfTheNextTake() {
        for (recording in recordings) for (minutes in listOf(10,15,20,30)) {
            val preview = GuidedPreview(7)
            val id = recording.id
            val target = minutes * 60_000L
            val pause = preview.nearest(id, Guidance.full(id), target)
            fun error(seconds: Int) = abs(preview.durationMs(guidedConfiguration(recording)
                .copy(guidedPauseSeconds = seconds)) - target)
            assertTrue(error(pause) <= minOf(error(pause-1), error(pause+1)) + 1)
        }
    }

    @Test fun savedCutsRetainTheirOriginalLastWordsAndSilence() {
        for (recording in recordings) {
            val id = recording.id
            val cut = guidedConfiguration(recording).copy(guidanceSections = Guidance.full(id) - 1)
            val plan = GuidedPreview(7).plan(cut)!!
            assertTrue(plan.startsWith("guided-cut-v2;"))
            val old = GuidedPlan.resolve(plan.replaceFirst("guided-cut-v2;", "guided-cut-v1;"))
            val last = old.spans.last()
            val tail = when (id) {
                "guided-meditation", "body-scan" -> 176400L
                "body-scan-glen-a" -> 584896L
                "deep-breath" -> 0L
                else -> 362080L
            }
            if (Studio[id] == null) assertTrue(last.clip.endsWith("--day"))
            assertEquals(tail, old.frames - last.start - last.frames)
            assertTrue(old.frames > GuidedPlan.resolve(plan).frames)
        }
    }

    @Test fun rejectCutsOfRequiredSectionsDuplicateOmissionsAndInvalidVariants() {
        val good = "guided-cut-v2;vision;40;3;aaaaaaaaaa"
        assertEquals("vision", GuidedPlan.resolve(good).recording)
        for (bad in listOf("1","4","7","10","3,3","11","0","","3,4")) {
            assertTrue(runCatching { GuidedPlan.resolve(good.replace(";3;", ";$bad;")) }.isFailure)
        }
        assertTrue(runCatching { GuidedPlan.resolve(good.dropLast(1)) }.isFailure)
        assertTrue(runCatching { GuidedPlan.resolve(good.replace("aaaaaaaaaa", "abaaaaaaaa")) }.isFailure)
    }
}

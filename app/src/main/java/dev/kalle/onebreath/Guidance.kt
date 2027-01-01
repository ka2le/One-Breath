package dev.kalle.onebreath

import kotlin.math.roundToInt
import kotlin.random.Random

/** Original one-based script positions, shared by both voices. Every unlisted section is required. */
internal object Guidance {
    private val breath = listOf(4, 5, 6, 7)
    // Keep Henry's lead-ins, the protected hips pause, and the small patch before widening.
    private val body = listOf(4, 5, 6, 7, 10, 12, 15, 16, 21, 23, 24, 26)
    private val vision = listOf(3, 5, 6, 9)
    // H03 answers H02, and H06 B needs the gong in H05 B.
    private val sound = listOf(4, 6, 7, 8)
    // The two variants close the eyes at different steps, so retain both T07 and T08.
    private val split = listOf(2, 6, 9)
    private val oneAtATime = listOf(2, 3, 6, 8)
    // Keep the whole-breath introduction, chest comparison and return to normal breathing.
    private val deepBreath = listOf(4, 7, 8, 9)

    fun optional(id: String?) = when {
        GuidedMeditations.isBreath(id) -> breath
        GuidedMeditations.isBodyScan(id) -> body
        id == GuidedMeditations.vision.id -> vision
        id == GuidedMeditations.sound.id -> sound
        id == GuidedMeditations.together.id -> split
        id == GuidedMeditations.oneAtATime.id -> oneAtATime
        id == GuidedMeditations.deepBreath.id -> deepBreath
        else -> emptyList()
    }

    fun full(id: String?) = if (id == null) 0 else GuidedPauses.count(id) + 1
    fun range(id: String?): IntRange = full(id).let { (it - optional(id).size)..it }
    fun normalize(id: String?, count: Int) = if (count in range(id)) count else full(id)

    /** Estimate a saved configuration before a mix exists. Each optional passage is equally likely. */
    fun estimatedFixed(id: String, count: Int, frames: List<Long>): Long {
        val optional = optional(id)
        val extras = optional.sumOf { frames[it - 1] }
        return frames.sum() - extras * (frames.size - count) / optional.size
    }

    fun nearest(ms: Long, fixedFrames: Long, count: Int): Int =
        ((ms / 1000.0 - fixedFrames.toDouble() / GuidedMix.RATE) / (count - 1))
            .roundToInt().coerceIn(0, GuidedPauses.MAX_SECONDS)
}

/** One upcoming mix. Edits reuse its choices, so even zero quiet previews the exact recording. */
internal class GuidedPreview(private val seed: Int = Random.nextInt()) {
    fun plan(value: MeditationConfiguration) = GuidedPlan.choose(value, Random(seed))

    fun durationMs(value: MeditationConfiguration): Long =
        plan(value)?.let { GuidedPlan.resolve(it).durationMs } ?: value.durationMs

    fun nearest(id: String, count: Int, ms: Long): Int {
        val value = guidedConfiguration(requireNotNull(GuidedMeditations.find(id)))
            .copy(guidedPauseSeconds = 0, guidanceSections = count)
        val fixed = GuidedPlan.resolve(plan(value)!!).frames
        val studio = Studio[id]
        return if (studio != null && count == Guidance.full(id)) studio.nearest(ms, fixed)
        else Guidance.nearest(ms, fixed, count)
    }
}

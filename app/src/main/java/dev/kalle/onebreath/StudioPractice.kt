package dev.kalle.onebreath

import kotlin.math.roundToInt
import kotlin.random.Random

/** One indivisible instruction, its response and any sound it introduces. */
internal data class StudioSection(
    val label: String, val quiet: Long, val protected: Long, val parts: List<MixSpan>
) {
    val fixed = parts.last().let { it.start + it.frames } + protected
}

/** The authored pauses differ around tones. The wheel adjusts their average in whole seconds. */
internal class StudioPractice(
    val recording: GuidedRecording,
    private val a: List<StudioSection>,
    private val b: List<StudioSection> = a,
    private vararg val linked: IntRange,
    private val singleRoute: String? = null
) {
    val gaps = a.lastIndex
    private val total = recording.durationMs * GuidedMix.RATE / 1000
    private val authoredFixed = (a.sumOf { it.fixed } + b.sumOf { it.fixed }) / 2
    private val averageFixed = authoredFixed - a.last().protected
    private val shortClosing = a.last().copy(protected = 0L, parts = GuidedClosing.glenShort(recording.id, a.last().parts))
    private val step = gaps * GuidedMix.RATE.toLong()
    // Keep existing presets at their authored duration by returning the tail to the practice gaps.
    val defaultSeconds = ((total - authoredFixed).toDouble() / step).roundToInt()

    init {
        require(a.map { it.label } == b.map { it.label })
        require(a.last().protected == b.last().protected)
        require(listOf(a,b).all { route -> route.sumOf { it.fixed + it.quiet } == total })
    }

    // Below the authored setting scale practice gaps down to zero. Never shorten a cue or a join.
    private fun silence(fixed: Long, seconds: Int): Long =
        if (seconds < defaultSeconds) (total - fixed) * seconds / defaultSeconds
        else total - fixed + step * (seconds - defaultSeconds)

    fun previewFrames(seconds: Int) = averageFixed + silence(averageFixed, seconds)
    fun estimatedFixed(count: Int) = Guidance.estimatedFixed(recording.id, count,
        a.dropLast(1).zip(b) { first, second -> (first.fixed + second.fixed) / 2 } + shortClosing.fixed)
    fun nearest(ms: Long, fixed: Long = averageFixed): Int {
        val frames = ms * GuidedMix.RATE / 1000.0
        return (if (frames < total) (frames - fixed) * defaultSeconds / (total - fixed)
            else defaultSeconds + (frames - total) / step).roundToInt().coerceIn(0, GuidedPauses.MAX_SECONDS)
    }

    fun choose(seconds: Int, random: Random) = "studio-v2;${recording.id};$seconds;${variants(random)}"

    fun variants(random: Random): String {
        if (singleRoute != null) return singleRoute
        val choices = CharArray(a.size) { if (random.nextBoolean()) 'a' else 'b' }
        for (range in linked) for (n in range) choices[n-1] = choices[range.first-1]
        return choices.concatToString()
    }

    fun resolve(seconds: Int, choices: String, omitted: Set<Int> = emptySet(),
                originalClosing: Boolean = false): GuidedTimeline {
        require(Guidance.optional(recording.id).containsAll(omitted))
        require(seconds in 0..GuidedPauses.MAX_SECONDS)
        val sections = if (singleRoute != null) {
            require(choices == singleRoute)
            a
        } else {
            require(choices.length == a.size)
            require(linked.all { range -> range.all { choices[it-1] == choices[range.first-1] } })
            choices.mapIndexed { i, c ->
                when (c) { 'a' -> a[i]; 'b' -> b[i]; else -> error("Invalid studio variant") }
            }
        }
        val selected = sections.mapIndexed { i, section ->
            when {
                originalClosing || i != a.lastIndex -> section
                omitted.isNotEmpty() -> shortClosing
                else -> section.copy(protected = 0L)
            }
        }.filterIndexed { index, _ -> index + 1 !in omitted }
        val fixed = selected.sumOf { it.fixed }
        val rest = if (omitted.isEmpty()) silence(fixed, seconds)
            else seconds * selected.lastIndex * GuidedMix.RATE.toLong()
        val weights = selected.sumOf { it.quiet }
        var cursor = 0L
        var accumulated = 0L
        // Cumulative distribution keeps both unmixed routes frame-exact at their authored duration.
        val spans = buildList {
            for (section in selected) {
                val start = cursor + accumulated * rest / weights
                section.parts.forEach { add(it.copy(start = start + it.start)) }
                cursor += section.fixed
                accumulated += section.quiet
            }
        }
        return GuidedTimeline(recording.id, fixed + rest, spans)
    }
}

internal object Studio {
    // Distinct route identity also separates the cached WAV from a paused 0.3.5 session.
    const val TWO_INHALES = "two-inhales-v1"
    val originalDeepBreath = StudioPractice(GuidedMeditations.deepBreath, DeepBreathCatalog.a, DeepBreathCatalog.b, 5..6)
    private val practices = with(StudioCatalog) {
        listOf(
            StudioPractice(GuidedMeditations.glenBreath, breath_a, breath_b),
            StudioPractice(GuidedMeditations.glenBodyScan, body_scan_a, body_scan_b),
            StudioPractice(GuidedMeditations.vision, vision_a, vision_b, 1..2, 7..8),
            // Keep each gong/bell, source enquiry and disappearing thought with its follow-up.
            StudioPractice(GuidedMeditations.sound, sound_a, sound_b, 2..3, 4..6, 7..9),
            // Hands vs room, gaze, bowl vs gong and the return to closed eyes form one sequence.
            StudioPractice(GuidedMeditations.together, together_a, together_b, 3..8),
            // A's gap/outline and B's line must keep their matching visual follow-up.
            StudioPractice(GuidedMeditations.oneAtATime, OneAtATimeCatalog.a, OneAtATimeCatalog.b, 5..7),
            StudioPractice(GuidedMeditations.deepBreath, DeepBreathWeb.sections, singleRoute = TWO_INHALES)
        ).associateBy { it.recording.id }
    }
    operator fun get(id: String?) = practices[id]
    fun forPlan(id: String, route: String) =
        if (id == GuidedMeditations.deepBreath.id && route != TWO_INHALES) originalDeepBreath else practices[id]
}

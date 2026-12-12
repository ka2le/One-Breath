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
    private val b: List<StudioSection>,
    private vararg val linked: IntRange
) {
    val gaps = a.lastIndex
    private val total = recording.durationMs * GuidedMix.RATE / 1000
    private val averageFixed = (a.sumOf { it.fixed } + b.sumOf { it.fixed }) / 2
    private val step = gaps * GuidedMix.RATE.toLong()
    val defaultSeconds = ((total - averageFixed).toDouble() / step).roundToInt()

    init {
        require(a.map { it.label } == b.map { it.label })
        require(listOf(a,b).all { route -> route.sumOf { it.fixed + it.quiet } == total })
    }

    // Below the authored setting scale practice gaps down to zero. Never shorten a cue or a join.
    private fun silence(fixed: Long, seconds: Int): Long =
        if (seconds < defaultSeconds) (total - fixed) * seconds / defaultSeconds
        else total - fixed + step * (seconds - defaultSeconds)

    fun previewFrames(seconds: Int) = averageFixed + silence(averageFixed, seconds)
    fun nearest(ms: Long): Int {
        val frames = ms * GuidedMix.RATE / 1000.0
        return (if (frames < total) (frames - averageFixed) * defaultSeconds / (total - averageFixed)
            else defaultSeconds + (frames - total) / step).roundToInt().coerceIn(0, GuidedPauses.MAX_SECONDS)
    }

    fun choose(seconds: Int, random: Random): String {
        val choices = CharArray(a.size) { if (random.nextBoolean()) 'a' else 'b' }
        for (range in linked) for (n in range) choices[n-1] = choices[range.first-1]
        return "studio-v1;${recording.id};$seconds;${choices.concatToString()}"
    }

    fun resolve(seconds: Int, choices: String): GuidedTimeline {
        require(seconds in 0..GuidedPauses.MAX_SECONDS && choices.length == a.size)
        require(linked.all { range -> range.all { choices[it-1] == choices[range.first-1] } })
        val selected = choices.mapIndexed { i, c ->
            when (c) { 'a' -> a[i]; 'b' -> b[i]; else -> error("Invalid studio variant") }
        }
        val fixed = selected.sumOf { it.fixed }
        val rest = silence(fixed, seconds)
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
    private val practices = with(StudioCatalog) {
        listOf(
            StudioPractice(GuidedMeditations.glenBreath, breath_a, breath_b),
            StudioPractice(GuidedMeditations.glenBodyScan, body_scan_a, body_scan_b),
            StudioPractice(GuidedMeditations.vision, vision_a, vision_b, 1..2, 7..8),
            // Keep each gong/bell, source enquiry and disappearing thought with its follow-up.
            StudioPractice(GuidedMeditations.sound, sound_a, sound_b, 2..3, 4..6, 7..9),
            // Hands vs room, gaze, bowl vs gong and the return to closed eyes form one sequence.
            StudioPractice(GuidedMeditations.together, together_a, together_b, 3..8)
        ).associateBy { it.recording.id }
    }
    operator fun get(id: String?) = practices[id]
}

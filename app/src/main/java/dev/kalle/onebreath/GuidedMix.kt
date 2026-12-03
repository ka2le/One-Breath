package dev.kalle.onebreath

import kotlin.random.Random

internal data class MixSection(val id: String, val openings: List<String>, val shared: List<String>,
    val pauses: List<Long>, val slot: Long, val quietAfter: Long)
internal data class MixChoice(val section: String, val opening: Int)
internal data class MixSpan(val clip: String, val start: Long, val frames: Long)

/** A persisted plan contains choices, never an RNG cursor or a UI-owned playback schedule. */
internal object GuidedMix {
    const val RATE = 44_100
    const val FRAMES = 600L * RATE
    private const val VERSION = "breath-v3"
    private val catalogue get() = GuidedMixCatalog.sections
    fun choose(random: Random = Random.Default): String {
        val order = listOf(catalogue.first()) + catalogue.subList(1, 7).shuffled(random) + catalogue.takeLast(2)
        return encode(order.map { MixChoice(it.id, random.nextInt(2)) })
    }
    fun encode(choices: List<MixChoice>): String = VERSION + ";" + choices.joinToString(",") { "${it.section}:${it.opening}" }
    fun decode(encoded: String): List<MixChoice> {
        require(encoded.startsWith("$VERSION;"))
        val choices = encoded.substringAfter(';').split(',').map {
            val parts = it.split(':'); require(parts.size == 2)
            MixChoice(parts[0], parts[1].toInt())
        }
        require(choices.size == 9 && choices.map { it.section }.toSet() == catalogue.map { it.id }.toSet())
        require(choices.first().section == catalogue.first().id && choices.takeLast(2).map { it.section } == catalogue.takeLast(2).map { it.id })
        require(choices.all { it.opening in 0..1 })
        return choices
    }
    fun spans(encoded: String): List<MixSpan> = buildList {
        decode(encoded).forEachIndexed { index, choice ->
            val section = catalogue.first { it.id == choice.section }
            var cursor = catalogue[index].slot
            val clips = listOf(section.openings[choice.opening]) + section.shared
            clips.forEachIndexed { part, id ->
                val frames = GuidedMixCatalog.frames.getValue(id)
                add(MixSpan(id, cursor, frames)); cursor += frames
                if(part < section.pauses.size) cursor += section.pauses[part]
            }
            val end = catalogue.getOrNull(index + 1)?.slot ?: FRAMES
            require(cursor + section.quietAfter <= end) { "Speech must fit without cutting or stretching" }
        }
    }
}

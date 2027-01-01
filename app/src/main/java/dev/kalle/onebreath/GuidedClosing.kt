package dev.kalle.onebreath

/** Reuse whole recorded sentences. The end bell follows the last sample of "over". */
internal object GuidedClosing {
    private const val JOIN = 1L * GuidedMix.RATE

    fun glenShort(id: String): List<MixSpan> {
        val breath = StudioCatalog.breath_a.last().parts
        val eyes = when (id) {
            GuidedMeditations.vision.id, GuidedMeditations.together.id,
            GuidedMeditations.oneAtATime.id -> StudioCatalog.vision_a.last().parts[1]
            GuidedMeditations.sound.id -> StudioCatalog.sound_a.last().parts[1]
            else -> null
        }
        var start = 0L
        val phrases = if (id == GuidedMeditations.deepBreath.id) DeepBreathCatalog.a.last().parts
            else listOfNotNull(eyes, breath.first(), breath.last())
        return phrases.map { phrase ->
            phrase.copy(start = start).also { start += phrase.frames + JOIN }
        }
    }

    // Henry originally said "over" before the reflection and farewell. Follow Glen's order.
    fun henry(section: MixSection, short: Boolean): MixSection {
        val over = "finish-expanded--over"
        return if (short) section.copy(openings = section.openings.take(1), shared = listOf(over),
            pauses = listOf(JOIN), quietAfter = 0L)
        else section.copy(shared = (section.shared - over) + over, quietAfter = 0L)
    }
}

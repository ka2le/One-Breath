package dev.kalle.onebreath

/** A snapshot of settings, never a running session or rotation cursor. */
data class MeditationConfiguration(
    val minutes: Int,
    val intervalSeconds: Int,
    val cues: Map<ChimeEvent, ChimeCue>,
    val guidedAudioId: String? = null,
    val mixItUp: Boolean = false
) {
    val durationMs: Long get() = GuidedMeditations.find(guidedAudioId)?.durationMs ?: minutes * 60_000L
    fun normalized(): MeditationConfiguration {
        val recording = GuidedMeditations.find(guidedAudioId)
        val duration = if(recording != null) ((recording.durationMs + 59_999) / 60_000).toInt() else minutes.coerceIn(1, 180)
        return MeditationConfiguration(duration, if(recording != null) 0 else snapChime(intervalSeconds, duration),
            ChimeEvent.entries.associateWith { event ->
                if(recording != null && event == ChimeEvent.INTERVAL) ChimeCue(ChimeSound.OFF)
                else if(recording != null) ChimeCue(ChimeSound.DOUBLE)
                else ChimeCue((cues[event] ?: defaultCue(event)).entries.filterNot { it.silent }.toList())
            }, recording?.id, mixItUp && recording?.id == GuidedMeditations.first.id)
    }
}

data class MeditationPreset(val id: String, val name: String, val configuration: MeditationConfiguration)

/** Only the latest deletion is recoverable; it contains no live editor/session state. */
data class PresetDeletion(val preset: MeditationPreset, val index: Int) {
    fun restoreInto(current: List<MeditationPreset>): List<MeditationPreset> =
        if(current.any { it.id == preset.id }) current
        else current.toMutableList().apply { add(index.coerceIn(0, size), preset) }
}

fun List<MeditationPreset>.savePreset(id: String, name: String, configuration: MeditationConfiguration): List<MeditationPreset> {
    val label = name.trim().take(80)
    if (id.isBlank() || label.isBlank()) return this
    val value = MeditationPreset(id, label, configuration.normalized())
    return if (any { it.id == id }) map { if (it.id == id) value else it } else this + value
}

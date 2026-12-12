package dev.kalle.onebreath

/** A snapshot of settings, never a running session or rotation cursor. */
data class MeditationConfiguration(
    val minutes: Int,
    val intervalSeconds: Int,
    val cues: Map<ChimeEvent, ChimeCue>,
    val guidedAudioId: String? = null,
    val guidedPauseSeconds: Int? = null
) {
    val durationMs: Long get() = GuidedMeditations.find(guidedAudioId)?.let {
        GuidedPauses.durationMs(it.id,guidedPauseSeconds ?: GuidedPauses.defaultSeconds(it.id))
    } ?: minutes * 60_000L
    fun normalized(): MeditationConfiguration {
        val recording = GuidedMeditations.find(guidedAudioId)
        val pause = recording?.let { GuidedPauses.normalize(it.id,guidedPauseSeconds ?: GuidedPauses.defaultSeconds(it.id)) }
        val duration = if(recording != null) ((durationMs + 59_999) / 60_000).toInt() else minutes.coerceIn(1, 180)
        return MeditationConfiguration(duration, if(recording != null) 0 else snapChime(intervalSeconds, duration),
            ChimeEvent.entries.associateWith { event ->
                if(recording != null && event == ChimeEvent.INTERVAL) ChimeCue(ChimeSound.OFF)
                else if(recording != null) ChimeCue(ChimeSound.DOUBLE)
                else ChimeCue((cues[event] ?: defaultCue(event)).entries.filterNot { it.silent }.toList())
            }, recording?.id, pause)
    }
}

/** Saved setup and durable working copy; neither contains playback state. */
data class MeditationPreset(
    val id: String,
    val name: String,
    val configuration: MeditationConfiguration,
    val current: MeditationConfiguration = configuration
) {
    /** Historical starter identity for migrations only; it confers no protection or type. */
    val isStarter get() = id in setOf("default-timer", "guided-meditation", "body-scan") || GuidedMeditations.additions.any { it.id == id }
    val changed get() = current != configuration
    fun edited(value: MeditationConfiguration) = copy(current = value.normalized())
    fun saved() = copy(configuration = current.normalized())
    fun reset() = copy(current = configuration)
}

/** Seed starter examples only during the legacy working-copy upgrade, never on every launch. */
fun List<MeditationPreset>.withBasePresets(): List<MeditationPreset> {
    var result = this
    listOf(
        MeditationPreset("default-timer", "Default", initialTimerConfiguration().normalized()),
        MeditationPreset("guided-meditation", "Breath", guidedConfiguration(GuidedMeditations.defaultBreath).normalized()),
        MeditationPreset("body-scan", "Body Scan", guidedConfiguration(GuidedMeditations.defaultBodyScan).normalized())
    ).forEach { base -> if(result.none { it.id == base.id }) result = result + base }
    return result
}

/** One-time expansion also applies to existing libraries with deleted or renamed starters. */
fun List<MeditationPreset>.withStudioPresets(): List<MeditationPreset> =
    this + GuidedMeditations.additions.filter { recording -> none { it.id == recording.id } }
        .map { MeditationPreset(it.id, it.title, guidedConfiguration(it).normalized()) }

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

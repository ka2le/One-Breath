package dev.kalle.onebreath

/** A snapshot of settings, never a running session or rotation cursor. */
data class MeditationConfiguration(
    val minutes: Int,
    val intervalSeconds: Int,
    val cues: Map<ChimeEvent, ChimeCue>,
    val guidedAudioId: String? = null,
    val guidedPauseSeconds: Int? = null,
    val guidanceSections: Int = Guidance.full(guidedAudioId)
) {
    val durationMs: Long get() = GuidedMeditations.find(guidedAudioId)?.let {
        GuidedPauses.durationMs(it.id,guidedPauseSeconds ?: GuidedPauses.defaultSeconds(it.id), guidanceSections)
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
            }, recording?.id, pause, Guidance.normalize(recording?.id, guidanceSections))
    }
}

/** One snapshot. The current field is only used while importing pre-v8 working copies. */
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
}

/** Rescue distinct v7 drafts once, without changing the saved row or any custom name. */
internal fun List<MeditationPreset>.asSnapshots(editedSuffix: String): List<MeditationPreset> {
    val snapshots = map {
        val title = if(it.id == "together" && it.name == "Together") GuidedMeditations.together.title else it.name
        MeditationPreset(it.id, title, it.configuration)
    }
    return snapshots + mapIndexedNotNull { index, old ->
        if(!old.changed) null else MeditationPreset(java.util.UUID.randomUUID().toString(),
            snapshots[index].name.take(80 - editedSuffix.length) + editedSuffix, old.current)
    }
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

/** Add this new practice once without restoring any previously deleted studio starters. */
internal fun List<MeditationPreset>.withOneAtATimePreset(): List<MeditationPreset> =
    if(any { it.id == GuidedMeditations.oneAtATime.id }) this
    else this + GuidedMeditations.oneAtATime.let { MeditationPreset(it.id, it.title, guidedConfiguration(it).normalized()) }

/** Only the latest deletion is recoverable; it contains no live editor/session state. */
data class PresetDeletion(val preset: MeditationPreset, val index: Int, val durationMs: Long = preset.configuration.durationMs) {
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

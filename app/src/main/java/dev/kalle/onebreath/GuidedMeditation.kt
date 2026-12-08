package dev.kalle.onebreath

/** Local recordings have stable identities independent of the user's preset names. */
data class GuidedRecording(val id: String, val title: String, val durationMs: Long)

object GuidedMeditations {
    // Keep the original recording identity so saved/renamed presets migrate in place.
    val first = GuidedRecording("guided-meditation", "Breath", 600_000L)
    val glenBreath = GuidedRecording("breath-glen-a", "Breath", 600_000L)
    val defaultBreath get() = glenBreath
    val bodyScan = GuidedRecording("body-scan", "Body Scan", 600_000L)
    val glenBodyScan = GuidedRecording("body-scan-glen-a", "Body Scan", 840_000L)
    val defaultBodyScan get() = glenBodyScan
    fun find(id: String?) = listOf(first, bodyScan, glenBreath, glenBodyScan).firstOrNull { it.id == id }
    fun isBreath(id: String?) = id == first.id || id == glenBreath.id
    fun isBodyScan(id: String?) = id == bodyScan.id || id == glenBodyScan.id
    fun basePresetId(id: String?) = when {
        isBreath(id) -> "guided-meditation"
        isBodyScan(id) -> "body-scan"
        else -> "default-timer"
    }
}

/** Mixing is a Henry voice variant, rather than a second independent switch. */
enum class GuidedVoice(val label: String, val recordingId: String, val mixed: Boolean = false) {
    GLEN("Glen", "breath-glen-a"), HENRY("Henry", "guided-meditation"),
    HENRY_MIXED("Henry Mixed", "guided-meditation", true);
    fun recordingFor(id: String?): String? = when {
        GuidedMeditations.isBreath(id) -> recordingId
        GuidedMeditations.isBodyScan(id) -> when(this) {
            GLEN -> GuidedMeditations.glenBodyScan.id
            HENRY -> GuidedMeditations.bodyScan.id
            HENRY_MIXED -> null
        }
        else -> null
    }
    companion object {
        fun options(id: String?) = entries.filter { it.recordingFor(id) != null }
        fun selected(value: MeditationConfiguration) = if(value.guidedAudioId in listOf(GuidedMeditations.glenBreath.id, GuidedMeditations.glenBodyScan.id)) GLEN
            else if(value.mixItUp) HENRY_MIXED else HENRY
    }
}

fun MeditationConfiguration.withVoice(voice: GuidedVoice): MeditationConfiguration {
    val target = voice.recordingFor(guidedAudioId) ?: return this
    if(guidedAudioId == target && mixItUp == voice.mixed) return this
    return copy(guidedAudioId = target, mixItUp = voice.mixed,
        guidedPauseSeconds = GuidedPauses.forDurationMs(target, durationMs)).normalized()
}

/** Upgrade only the built-in unmixed Breath; custom copies and explicit mixed choices stay intact. */
fun List<MeditationPreset>.withGlenDefault(preserveCurrent: Boolean = false): List<MeditationPreset> = map { preset ->
    fun upgrade(value: MeditationConfiguration) =
        if(value.guidedAudioId == GuidedMeditations.first.id && !value.mixItUp) value.withVoice(GuidedVoice.GLEN) else value
    if(preset.id == "guided-meditation") preset.copy(configuration = upgrade(preset.configuration), current = if(preserveCurrent) preset.current else upgrade(preset.current)) else preset
}

fun List<MeditationPreset>.withGlenBodyDefault(preserveCurrent: Boolean = false): List<MeditationPreset> = map { preset ->
    fun upgrade(value: MeditationConfiguration) =
        if(value.guidedAudioId == GuidedMeditations.bodyScan.id) value.withVoice(GuidedVoice.GLEN) else value
    if(preset.id == "body-scan") preset.copy(configuration = upgrade(preset.configuration),
        current = if(preserveCurrent) preset.current else upgrade(preset.current)) else preset
}

fun guidedConfiguration(recording: GuidedRecording = GuidedMeditations.first) = MeditationConfiguration(10, 0,
    ChimeEvent.entries.associateWith { event -> ChimeCue(if(event == ChimeEvent.INTERVAL) ChimeSound.OFF else ChimeSound.DOUBLE) },
    recording.id)

/** The user's captured 1 December setup, used only when there are no existing timer settings. */
fun initialTimerConfiguration() = MeditationConfiguration(10, 60, mapOf(
    ChimeEvent.START to ChimeCue(ChimeSound.FIFTH_DOUBLE),
    ChimeEvent.INTERVAL to ChimeCue(listOf(
        ChimeStep(ChimeSound.TEMPLE), ChimeStep(ChimeSound.WOOD), ChimeStep(ChimeSound.TIBETAN_BOWL),
        ChimeStep(ChimeSound.WOODEN_FISH), ChimeStep(ChimeSound.SMALL_BELL), ChimeStep(ChimeSound.CLEAR_CHIME),
        ChimeStep(ChimeSound.ROSEWOOD), ChimeStep(vibration = ChimeVibration.DOUBLE),
        ChimeStep(ChimeSound.RIN_BOWL), ChimeStep(ChimeSound.ZEN_RIN))),
    ChimeEvent.END to ChimeCue(ChimeSound.DOUBLE)))

fun List<MeditationPreset>.renamePreset(id: String, name: String): List<MeditationPreset> {
    val label = name.trim().take(80)
    return if(label.isEmpty()) this else map { if(it.id == id) it.copy(name = label) else it }
}

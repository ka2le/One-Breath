package dev.kalle.onebreath

/** Local recordings have stable identities independent of the user's preset names. */
data class GuidedRecording(val id: String, val title: String, val durationMs: Long)

object GuidedMeditations {
    // Keep the original recording identity so saved/renamed presets migrate in place.
    val first = GuidedRecording("guided-meditation", "Breath", 600_000L)
    val bodyScan = GuidedRecording("body-scan", "Body Scan", 600_000L)
    fun find(id: String?) = listOf(first, bodyScan).firstOrNull { it.id == id }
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

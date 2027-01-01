package dev.kalle.onebreath

/** Type belongs to a configuration, never to a preset ID or name. Existing JSON already encodes it. */
enum class MeditationType(private val labelEn: String, val defaultRecording: GuidedRecording? = null) {
    CHIMES("Chimes"),
    BREATH("Breath", GuidedMeditations.defaultBreath),
    BODY_SCAN("Body Scan", GuidedMeditations.defaultBodyScan),
    VISION("Vision", GuidedMeditations.vision),
    SOUND("Sound", GuidedMeditations.sound),
    TOGETHER("Split attention", GuidedMeditations.together),
    ONE_AT_A_TIME("One at a Time", GuidedMeditations.oneAtATime),
    DEEP_BREATH("Deep Breath", GuidedMeditations.deepBreath);

    companion object {
        fun of(value: MeditationConfiguration): MeditationType {
            val id = GuidedVoice.GLEN.recordingFor(value.guidedAudioId)
            return entries.first { it.defaultRecording?.id == id }
        }
    }

    val label: String get() = enumText(labelEn)
}

/** Preserve the nearest total and a supported narrator when deliberately replacing a type. */
fun MeditationConfiguration.withType(type: MeditationType): MeditationConfiguration {
    if(MeditationType.of(this) == type) return this
    if(type == MeditationType.CHIMES) {
        val minutes = ((durationMs + 30_000) / 60_000).toInt().coerceIn(1, 180)
        return initialTimerConfiguration().copy(minutes = minutes, intervalSeconds = defaultChime(minutes)).normalized()
    }
    val recording = requireNotNull(type.defaultRecording)
    val target = GuidedVoice.selected(this).recordingFor(recording.id) ?: recording.id
    return guidedConfiguration(requireNotNull(GuidedMeditations.find(target))).copy(
        guidedPauseSeconds = GuidedPauses.forDurationMs(target, durationMs)).normalized()
}

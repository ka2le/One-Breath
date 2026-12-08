package dev.kalle.onebreath

/** Type belongs to a configuration, never to a preset ID or name. Existing JSON already encodes it. */
enum class MeditationType(val label: String) {
    CHIMES("Chimes"), BREATH("Guided Breath"), BODY_SCAN("Guided Body Scan");

    companion object {
        fun of(value: MeditationConfiguration) = when {
            GuidedMeditations.isBreath(value.guidedAudioId) -> BREATH
            GuidedMeditations.isBodyScan(value.guidedAudioId) -> BODY_SCAN
            else -> CHIMES
        }
    }
}

/** Preserve the nearest total and a supported narrator when deliberately replacing a type. */
fun MeditationConfiguration.withType(type: MeditationType): MeditationConfiguration {
    if(MeditationType.of(this) == type) return this
    if(type == MeditationType.CHIMES) {
        val minutes = ((durationMs + 30_000) / 60_000).toInt().coerceIn(1, 180)
        return initialTimerConfiguration().copy(minutes = minutes, intervalSeconds = defaultChime(minutes)).normalized()
    }
    val recording = if(type == MeditationType.BREATH) GuidedMeditations.defaultBreath else GuidedMeditations.defaultBodyScan
    val voice = if(guidedAudioId == null) GuidedVoice.GLEN else GuidedVoice.selected(this)
    val supportedVoice = if(type == MeditationType.BODY_SCAN && voice == GuidedVoice.HENRY_MIXED) GuidedVoice.HENRY else voice
    val target = supportedVoice.recordingFor(recording.id)!!
    return guidedConfiguration(GuidedMeditations.find(target)!!).copy(mixItUp = supportedVoice.mixed,
        guidedPauseSeconds = GuidedPauses.forDurationMs(target, durationMs)).normalized()
}

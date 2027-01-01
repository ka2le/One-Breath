package dev.kalle.onebreath

enum class TimerStatus { IDLE, RUNNING, PAUSED, FINISHED }

data class TimerSession(
    val durationMs: Long = 600_000,
    val remainingMs: Long = durationMs,
    val deadlineMs: Long = 0,
    val intervalMs: Long = 0,
    val lastChime: Long = 0,
    val status: TimerStatus = TimerStatus.IDLE,
    val guidedAudioId: String? = null,
    val waitingForAudio: Boolean = false,
    val guidedMixPlan: String? = null,
    val startedElapsedMs: Long = -1
) {
    val configurationEditable get() = status != TimerStatus.RUNNING
    /** Switching preserves actual elapsed time but never manufactures a completed session. */
    fun interrupted(now: Long, mediaPositionMs: Long? = null): TimerSession {
        if(status != TimerStatus.RUNNING) return this
        val remaining = when {
            waitingForAudio -> remainingMs // The new decoder can still report zero while seeking.
            guidedAudioId != null -> mediaPositionMs?.let { durationMs - it } ?: remainingMs
            else -> deadlineMs - now
        }
        return copy(remainingMs = remaining.coerceIn(0, durationMs), deadlineMs = 0,
            status = TimerStatus.PAUSED, waitingForAudio = false)
    }
    /** A deliberate edit replaces a paused checkpoint without recording a completion or starting it. */
    fun reconfigured(configuration: MeditationConfiguration): TimerSession? {
        if(!configurationEditable) return null
        val value=configuration.normalized()
        return TimerSession(durationMs=value.durationMs,guidedAudioId=value.guidedAudioId)
    }
    fun start(now: Long) = copy(deadlineMs = now + remainingMs, status = TimerStatus.RUNNING, waitingForAudio = false,
        // The first audible frame follows guided preparation and its opening cue. Resume keeps the original start.
        startedElapsedMs = if (remainingMs == durationMs && (waitingForAudio || startedElapsedMs < 0)) now else startedElapsedMs)
    fun pause(now: Long): TimerSession {
        val current = tick(now).session
        return if (current.status == TimerStatus.RUNNING) current.copy(deadlineMs = 0, status = TimerStatus.PAUSED, waitingForAudio = false) else current
    }
    fun tick(now: Long): TimerTick {
        if (status != TimerStatus.RUNNING || waitingForAudio) return TimerTick(this)
        val remaining = (deadlineMs - now).coerceIn(0, durationMs)
        if (remaining == 0L) return TimerTick(copy(remainingMs = 0, deadlineMs = 0, status = TimerStatus.FINISHED), finished = true)
        val boundary = if (intervalMs > 0) (durationMs - remaining) / intervalMs else 0
        return TimerTick(copy(remainingMs = remaining, lastChime = boundary), chime = boundary > lastChime)
    }
}

/** Scoped to one open time sheet. A net-zero edit retains the exact position and route. */
internal data class PausedEdit(
    val configuration: MeditationConfiguration,
    val session: TimerSession,
    val presetId: String?
) {
    fun matches(value: MeditationConfiguration, current: TimerSession) =
        session.status == TimerStatus.PAUSED && current.status == TimerStatus.IDLE &&
            session.guidedAudioId == value.guidedAudioId && value == configuration

    fun canRestoreTiming(value: MeditationConfiguration, current: TimerSession): Boolean {
        if (configuration.guidedPauseSeconds == null || current.guidedAudioId != value.guidedAudioId) return false
        if (value.guidedPauseSeconds == configuration.guidedPauseSeconds &&
            value.guidanceSections == configuration.guidanceSections) return false
        // For a guided practice the minute count is derived from these two controls.
        return matches(value.copy(minutes = configuration.minutes,
            guidedPauseSeconds = configuration.guidedPauseSeconds, guidanceSections = configuration.guidanceSections), current)
    }
}

data class TimerTick(val session: TimerSession, val chime: Boolean = false, val finished: Boolean = false)

fun timeLabel(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0) + 999) / 1000
    return "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
}

package dev.kalle.onebreath

import java.security.MessageDigest
import java.util.UUID

internal const val CALENDARS_PACKAGE = "dev.kalle.calendars"
private const val SIGNER_SHA256 = "307EBD0409641E56B13FAF114B47CD14B446071A0460FD54CA9E97B3BCBA7BEA"
internal const val CALENDAR_SHARING = "share_meditation_history"
internal const val CALENDAR_PREFIX = "calendar_meditation:"

internal fun matchesCalendarSigner(certificate: ByteArray): Boolean =
    MessageDigest.getInstance("SHA-256").digest(certificate).toHexString().equals(SIGNER_SHA256, ignoreCase = true)

internal data class CalendarMeditation(val id: String, val title: String, val startMs: Long, val endMs: Long) {
    fun overlaps(from: Long, to: Long) = from < to && startMs < to && endMs > from

    // Each private preference uses the stable ID as its key. Only the first two delimiters are structural.
    fun encode() = "$startMs:$endMs:$title"

    companion object {
        fun decode(key: String, value: Any?): CalendarMeditation? {
            if (!key.startsWith(CALENDAR_PREFIX) || value !is String) return null
            val id = key.removePrefix(CALENDAR_PREFIX)
            val fields = value.split(':', limit = 3)
            if (id.isBlank() || fields.size != 3 || fields[2].isBlank()) return null
            val start = fields[0].toLongOrNull() ?: return null
            val end = fields[1].toLongOrNull() ?: return null
            return if (start < end) CalendarMeditation(id, fields[2], start, end) else null
        }
    }
}

/** Reconstruct wall time only at completion. The session's elapsed clock survives pauses and same-boot recovery. */
internal fun TimerSession.calendarCompletion(endMs: Long, endElapsedMs: Long): CalendarMeditation? {
    if (status != TimerStatus.RUNNING || startedElapsedMs !in 0 until endElapsedMs || waitingForAudio) return null
    val practice = GuidedMeditations.find(guidedAudioId)?.title
    val title = if (practice == null) "Meditation" else "Meditation · ${enumText(practice)}"
    return CalendarMeditation(UUID.randomUUID().toString(), title, endMs - (endElapsedMs - startedElapsedMs), endMs)
}

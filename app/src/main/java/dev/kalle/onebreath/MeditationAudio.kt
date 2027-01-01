package dev.kalle.onebreath

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal const val BELL_RATE = 22_050
private val zeros = ByteArray(64 * 1024)

/** Mono signed PCM. Lengths are known up front, even on a non-seekable document provider. */
internal fun OutputStream.wavHeader(rate: Int, frames: Long) {
    require(frames in 0..(0xffffffffL - 36) / 2)
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt((36 + frames * 2).toInt()).put("WAVEfmt ".toByteArray())
    header.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    header.put("data".toByteArray()).putInt((frames * 2).toInt())
    write(header.array())
}

internal suspend fun OutputStream.silence(frames: Long) {
    require(frames >= 0)
    var bytes = frames * 2
    while(bytes > 0) {
        currentCoroutineContext().ensureActive()
        val count = minOf(bytes, zeros.size.toLong()).toInt()
        write(zeros, 0, count)
        bytes -= count
    }
}

/** Capture once. A paused practice keeps its actual mix and exports from the beginning. */
internal data class MeditationAudio(
    val configuration: MeditationConfiguration,
    val plan: String?,
    val firstIndices: Map<ChimeEvent, Int>
) {
    companion object {
        fun capture(store: BreathStore): MeditationAudio {
            val value = store.currentConfiguration()
            val session = store.timer.value
            val plan = session.guidedMixPlan?.takeIf {
                session.status == TimerStatus.PAUSED && session.guidedAudioId == value.guidedAudioId &&
                    GuidedPlan.validFor(it, value.guidedAudioId, session.durationMs)
            } ?: store.guidedPreview.value.plan(value)
            return MeditationAudio(value, plan, ChimeEvent.entries.associateWith { store.peekChime(it).lastIndex })
        }
    }

    /** Guided doubles play outside the clock. Timer sounds play on the clock and replace each other. */
    suspend fun render(output: OutputStream, bell: (ChimeSound) -> ByteArray,
                       narration: suspend (GuidedTimeline, OutputStream) -> Unit) {
        if(plan != null) {
            val timeline = GuidedPlan.resolve(plan)
            val boundary = doubleRate(bell(ChimeSound.DOUBLE))
            output.wavHeader(GuidedMix.RATE, timeline.frames + boundary.size)
            output.write(boundary)
            narration(timeline, output)
            output.write(boundary)
            return
        }
        fun sound(event: ChimeEvent, occurrence: Int = 0): ChimeSound {
            val choices = configuration.cues.getValue(event).entries
            if(choices.isEmpty()) return ChimeSound.OFF
            return choices[(firstIndices.getValue(event) + occurrence) % choices.size].sound
        }
        val end = bell(sound(ChimeEvent.END))
        val seconds = configuration.minutes * 60
        val step = configuration.intervalSeconds.takeIf { it > 0 } ?: seconds
        output.wavHeader(BELL_RATE, seconds.toLong() * BELL_RATE + end.size / 2)
        for(start in 0 until seconds step step) {
            currentCoroutineContext().ensureActive()
            val cue = if(start == 0) sound(ChimeEvent.START) else sound(ChimeEvent.INTERVAL, start / step - 1)
            val pcm = bell(cue)
            val frames = minOf(seconds - start, step).toLong() * BELL_RATE
            val used = minOf(pcm.size / 2L, frames)
            output.write(pcm, 0, (used * 2).toInt())
            output.silence(frames - used)
        }
        output.write(end)
    }
}

// Only the short boundary bell needs resampling. Leave every narration sample untouched.
private fun doubleRate(pcm: ByteArray): ByteArray {
    val input = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val result = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    for(i in 0 until input.limit()) {
        val sample = input[i]
        val next = input[minOf(i + 1, input.limit() - 1)]
        result.putShort(sample).putShort(((sample + next) / 2).toShort())
    }
    return result.array()
}

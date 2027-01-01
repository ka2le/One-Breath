package dev.kalle.onebreath

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.*

/** One owner per service/sheet. Replacing a cue cancels its sound, vibration and callbacks. */
class ChimeFeedback(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    @Suppress("DEPRECATION")
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private var player: MediaPlayer? = null
    private var vibrating = false
    // Use the guided practice's media route for every bell, including previews.
    private val playbackAudio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val legacyVibrationAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    fun play(cue: ChimeCue, onFinished: () -> Unit = {}) {
        stop()
        val resource = cue.sound.resource
        var soundDone = resource == null
        var vibrationDone = cue.vibration == ChimeVibration.OFF || !vibrator.hasVibrator()
        var delivered = false
        fun finish() {
            if (soundDone && vibrationDone && !delivered) { delivered = true; onFinished() }
        }
        val vibration = cue.vibration
        if (!vibrationDone) {
            val amplitudes = vibration.amplitudes.map {
                if (it == 0 || vibrator.hasAmplitudeControl()) it else VibrationEffect.DEFAULT_AMPLITUDE
            }.toIntArray()
            val effect = VibrationEffect.createWaveform(vibration.timings.toLongArray(), amplitudes, -1)
            runCatching {
                vibrating = true
                if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect,
                    VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build())
                else legacyVibrate(effect)
            }
            handler.postDelayed({ vibrating = false; vibrationDone = true; finish() }, vibration.durationMs)
        }
        if (resource != null) {
            val media = runCatching { MediaPlayer.create(context, resource, playbackAudio, 0) }.getOrNull()
            player = media
            if (media == null) soundDone = true
            else {
                fun release() {
                    if (player === media) { player = null; media.release() }
                    soundDone = true; finish()
                }
                media.setOnCompletionListener { release() }
                media.setOnErrorListener { _, _, _ -> release(); true }
                // A bounded fallback also handles devices that fail to deliver completion/error.
                handler.postDelayed({ if (!soundDone) release() }, media.duration.toLong() + 1000)
                runCatching { media.start() }.onFailure { release() }
            }
        }
        // Keep even an entirely silent cue asynchronous so callers can finish their transition.
        handler.post { finish() }
    }

    @Suppress("DEPRECATION")
    private fun legacyVibrate(effect: VibrationEffect) = vibrator.vibrate(effect, legacyVibrationAttributes)

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        player?.release(); player = null
        // An inactive preview must not cancel vibration owned by the timer service.
        if (vibrating) vibrator.cancel()
        vibrating = false
    }
}

internal val ChimeSound.resource: Int?
    get() = when (this) {
        ChimeSound.OFF -> null
        ChimeSound.CHIME -> R.raw.chime
        ChimeSound.DOUBLE -> R.raw.completion
        ChimeSound.GONG -> R.raw.gong
        ChimeSound.BOWL -> R.raw.bowl
        ChimeSound.WOOD -> R.raw.wood
        ChimeSound.TEMPLE -> R.raw.temple
        ChimeSound.SINGING_BOWL -> R.raw.singing_bowl
        ChimeSound.SHIMMER -> R.raw.shimmer
        ChimeSound.CLEAR_CHIME -> R.raw.chime_a
        ChimeSound.SMALL_BELL -> R.raw.chime_b
        ChimeSound.CLEAR_DOUBLE -> R.raw.double_a
        ChimeSound.FIFTH_DOUBLE -> R.raw.double_b
        ChimeSound.BOSSED_GONG -> R.raw.gong_a
        ChimeSound.GREAT_BELL -> R.raw.gong_b
        ChimeSound.RIN_BOWL -> R.raw.bowl_a
        ChimeSound.CRYSTAL_BOWL -> R.raw.bowl_b
        ChimeSound.ROSEWOOD -> R.raw.wood_a
        ChimeSound.WOODEN_FISH -> R.raw.wood_b
        ChimeSound.ZEN_RIN -> R.raw.temple_a
        ChimeSound.TEMPLE_BELL -> R.raw.temple_b
        ChimeSound.TIBETAN_BOWL -> R.raw.singing_bowl_a
        ChimeSound.LOW_CRYSTAL_BOWL -> R.raw.singing_bowl_b
        ChimeSound.OPEN_FIFTHS -> R.raw.shimmer_a
        ChimeSound.WIND_CHIMES -> R.raw.shimmer_b
    }

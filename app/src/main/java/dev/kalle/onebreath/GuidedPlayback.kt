package dev.kalle.onebreath

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer

/** The service owns this local player; UI recreation never creates a second one. */
internal class GuidedPlayback(private val context: Context, private val interrupted: () -> Unit,
    private val completed: () -> Unit, private val failed: () -> Unit) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change -> if(change < 0 && player != null) interrupted() }.build()
    private var player: MediaPlayer? = null
    val available get() = player != null
    val positionMs get() = runCatching { player?.currentPosition?.toLong() }.getOrNull()
    fun prepare(id: String, position: Long, ready: () -> Unit): Boolean {
        release()
        if(GuidedMeditations.find(id) == null) return false
        if(manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        val media = runCatching { MediaPlayer.create(context, R.raw.guided_meditation, attributes, 0) }.getOrNull()
        if(media == null) { manager.abandonAudioFocusRequest(focus); return false }
        player = media
        media.setOnCompletionListener { if(player === media) completed() }
        media.setOnErrorListener { _, _, _ -> if(player === media) failed(); true }
        if(position > 0) {
            media.setOnSeekCompleteListener { if(player === media) { media.setOnSeekCompleteListener(null); ready() } }
            media.seekTo(position, MediaPlayer.SEEK_CLOSEST)
        } else ready()
        return true
    }
    fun start(): Boolean = runCatching { val media = player ?: return false; media.start(); true }.getOrDefault(false)
    fun release() {
        val old = player; player = null
        old?.setOnCompletionListener(null); old?.setOnErrorListener(null); old?.setOnSeekCompleteListener(null)
        old?.release(); manager.abandonAudioFocusRequest(focus)
    }
}

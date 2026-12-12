package dev.kalle.onebreath

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import kotlinx.coroutines.*

/** The service owns this local player; UI recreation never creates a second one. */
internal class GuidedPlayback(private val context: Context, private val interrupted: () -> Unit,
    private val completed: () -> Unit, private val failed: () -> Unit) {
    private val manager = context.getSystemService(AudioManager::class.java)
    // Alarm routing may also use the speaker with headphones connected.
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change -> if(change < 0 && player != null) interrupted() }.build()
    private var player: MediaPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var preparation: Job? = null
    private var preparationTimeout: Job? = null
    private var generation = 0
    val available get() = player != null || preparation?.isActive == true
    val positionMs get() = runCatching { player?.currentPosition?.toLong() }.getOrNull()
    fun prepare(id: String, position: Long, plan: String?, ready: () -> Unit): Boolean {
        release()
        if(GuidedMeditations.find(id) == null) return false
        val token = generation
        preparationTimeout = scope.launch { delay(30_000); if(token == generation) failed() }
        preparation = scope.launch {
            try {
                val file = if(plan != null) {
                    require(GuidedPlan.resolve(plan).recording == id)
                    withTimeout(30_000) { withContext(Dispatchers.IO) { GuidedWav.create(context, plan) } }
                } else null
                ensureActive()
                if(token != generation) return@launch
                if(manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { failed(); return@launch }
                val media = if(file == null) MediaPlayer.create(context,
                    when(id) {
                        GuidedMeditations.bodyScan.id -> R.raw.body_scan
                        GuidedMeditations.glenBreath.id -> R.raw.breath_glen_a
                        GuidedMeditations.glenBodyScan.id -> R.raw.body_scan_glen_a
                        GuidedMeditations.first.id -> R.raw.guided_meditation
                        else -> error("Missing guided plan")
                    }, attributes, 0)
                else MediaPlayer().apply {
                    setAudioAttributes(attributes); setDataSource(file.absolutePath)
                    // Decoder preparation is asynchronous; callbacks are generation-guarded below.
                }
                if(media == null) { failed(); return@launch }
                attach(media, position, ready, token, file != null)
            } catch(error: CancellationException) {
                if(error is TimeoutCancellationException && token == generation) failed()
                else throw error
            } catch(_: Exception) { if(token == generation) failed() }
        }
        return true
    }
    private fun attach(media: MediaPlayer, position: Long, ready: () -> Unit, token: Int, asynchronous: Boolean) {
        player = media
        media.setOnCompletionListener { if(player === media) completed() }
        media.setOnErrorListener { _, _, _ -> if(player === media) failed(); true }
        fun prepared() {
            if(player !== media || generation != token) return
            fun positioned() { preparationTimeout?.cancel(); preparationTimeout = null; ready() }
            if(position > 0) {
                media.setOnSeekCompleteListener { if(player === media) { media.setOnSeekCompleteListener(null); positioned() } }
                media.seekTo(position, MediaPlayer.SEEK_CLOSEST)
            } else positioned()
        }
        if(asynchronous) { media.setOnPreparedListener { prepared() }; media.prepareAsync() } else prepared()
    }
    fun start(): Boolean = runCatching { val media = player ?: return false; media.start(); true }.getOrDefault(false)
    fun release() {
        generation++; preparation?.cancel(); preparation = null
        preparationTimeout?.cancel(); preparationTimeout = null
        val old = player; player = null
        old?.setOnCompletionListener(null); old?.setOnErrorListener(null); old?.setOnSeekCompleteListener(null); old?.setOnPreparedListener(null)
        old?.release(); manager.abandonAudioFocusRequest(focus)
    }
}

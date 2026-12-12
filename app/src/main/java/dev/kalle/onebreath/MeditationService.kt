package dev.kalle.onebreath

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioAttributes
import android.os.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class MeditationService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val store get() = breathStore
    private var wakeLock: PowerManager.WakeLock? = null
    private val feedback by lazy { ChimeFeedback(this) }
    private val narration by lazy { GuidedPlayback(this, { pauseNarration() }, { completeNarration() }, { failNarration() }) }
    private var notificationSecond = -1L
    private lateinit var channel: String
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { if(intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pauseNarration() }
    }
    private val ticker = object : Runnable {
        override fun run() {
            val current = store.timer.value
            if(current.status != TimerStatus.RUNNING) return
            if(current.guidedAudioId != null) {
                // Media progress is authoritative: a delayed decoder must never be cut by a deadline.
                if(!current.waitingForAudio) narration.positionMs?.let { position ->
                    val remaining = (current.durationMs - position).coerceIn(0, current.durationMs)
                    store.session(current.copy(remainingMs = remaining, deadlineMs = SystemClock.elapsedRealtime() + remaining), persist = false)
                }
            } else {
                val tick = current.tick(SystemClock.elapsedRealtime())
                store.session(tick.session, persist = tick.chime || tick.finished)
                if(tick.finished) { finishSession(); return }
                if(tick.chime) chime(ChimeEvent.INTERVAL)
            }
            updateLegacyNotification(store.timer.value.remainingMs)
            handler.postDelayed(this, 250)
        }
    }
    @android.annotation.SuppressLint("NotificationPermission")
    private fun updateLegacyNotification(remainingMs: Long) {
        if(Build.VERSION.SDK_INT >= 33) return
        val seconds = (remainingMs + 999) / 1000
        if(seconds != notificationSecond) {
            notificationSecond = seconds
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
        }
    }
    override fun onCreate() {
        super.onCreate()
        active = this
        channel = createServiceChannel(CHANNEL, uiText("Meditation timer", "Meditationstimer"))
        if(Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
        else registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A Play queued before a preset switch must not start the replacement setup.
        if(intent?.action in setOf(START, RESUME) && intent?.getLongExtra("preset_revision", -1) != store.presetRevision) {
            if(store.timer.value.status != TimerStatus.RUNNING) stopQuietly()
            return START_NOT_STICKY
        }
        handler.removeCallbacksAndMessages(null)
        val action = intent?.action
        // A visible-UI reconnect must not seek or replay either the narration or its starting cue.
        if(action == RESUME && store.timer.value.status == TimerStatus.RUNNING && narration.available) {
            ticker.run(); return START_STICKY
        }
        if(action in setOf(START, PAUSE, STOP)) feedback.stop()
        val now = SystemClock.elapsedRealtime()
        when(action) {
            START -> {
                checkpointProgress(now)
                narration.release()
                val configuration = store.currentConfiguration()
                val minutes = intent.getIntExtra("minutes", configuration.minutes).coerceIn(1, 180)
                val interval = if(configuration.guidedAudioId != null) 0 else snapChime(intent.getIntExtra("interval_seconds", configuration.intervalSeconds), minutes)
                val plan = GuidedPlan.choose(configuration)
                val duration = if(plan != null) GuidedPlan.resolve(plan).durationMs else minutes * 60_000L
                store.session(TimerSession(durationMs = duration, intervalMs = interval * 1000L,
                    guidedAudioId = configuration.guidedAudioId,
                    guidedMixPlan = plan).start(now).copy(waitingForAudio = configuration.guidedAudioId != null))
            }
            RESUME -> if(store.timer.value.status == TimerStatus.PAUSED) {
                store.session(store.timer.value.start(now).copy(waitingForAudio = store.timer.value.guidedAudioId != null))
            }
            PAUSE -> {
                if(store.timer.value.guidedAudioId != null) { pauseNarration(); return START_NOT_STICKY }
                val tick = store.timer.value.tick(now)
                store.session(tick.session.pause(now))
                if(tick.finished) finishSession() else stopQuietly()
                return START_NOT_STICKY
            }
            STOP -> {
                checkpointProgress(now)
                narration.release()
                store.session(store.readySession())
                stopQuietly(); return START_NOT_STICKY
            }
        }
        if(store.timer.value.status != TimerStatus.RUNNING) { stopQuietly(); return START_NOT_STICKY }
        if(!tryForegroundServiceStart("Meditation", { _failure.value = it }) {
            if(Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION, notification(),
                if(store.timer.value.guidedAudioId != null) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTIFICATION, notification())
        }) {
            store.session(store.timer.value.pause(now)); feedback.stop(); narration.release(); stopQuietly()
            return START_NOT_STICKY
        }
        releaseWakeLock(); _failure.value = null
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "1Breath:meditation").apply {
            val preparationAllowance = if(store.timer.value.guidedAudioId != null) 40_000L else 10_000L
            acquire((store.timer.value.remainingMs + preparationAllowance).coerceIn(10_000, 10_810_000))
        }
        notificationSecond = -1
        val session = store.timer.value
        if(session.guidedAudioId != null) {
            val prepared = narration.prepare(session.guidedAudioId, session.durationMs - session.remainingMs, session.guidedMixPlan) {
                fun begin() {
                    if(store.timer.value.status == TimerStatus.RUNNING && narration.available) {
                        if(narration.start()) {
                            store.session(store.timer.value.start(SystemClock.elapsedRealtime()))
                            handler.removeCallbacks(ticker); ticker.run()
                        } else failNarration()
                    }
                }
                if(action == START) feedback.play(ChimeCue(ChimeSound.DOUBLE), AudioAttributes.USAGE_MEDIA) { begin() } else begin()
            }
            if(!prepared) failNarration()
        } else {
            if(action == START) chime(ChimeEvent.START)
            ticker.run()
        }
        return START_STICKY
    }
    private fun checkpointProgress(now: Long) {
        val current = store.timer.value
        if(current.status != TimerStatus.RUNNING) return
        if(current.guidedAudioId == null) store.session(current.tick(now).session)
        else {
            val remaining = narration.positionMs?.let { (current.durationMs - it).coerceIn(0, current.durationMs) } ?: current.remainingMs
            store.session(current.copy(remainingMs = remaining, deadlineMs = now + remaining))
        }
    }
    private fun pauseNarration() {
        if(store.timer.value.guidedAudioId == null || store.timer.value.status != TimerStatus.RUNNING) return
        checkpointProgress(SystemClock.elapsedRealtime())
        store.session(store.timer.value.copy(status = TimerStatus.PAUSED, deadlineMs = 0, waitingForAudio = false))
        handler.removeCallbacksAndMessages(null); feedback.stop(); narration.release(); stopQuietly()
    }
    private fun failNarration() { _failure.value = ServiceFailure.AUDIO_UNAVAILABLE; pauseNarration() }
    private fun completeNarration() {
        val current = store.timer.value
        if(current.guidedAudioId == null || current.status != TimerStatus.RUNNING) return
        handler.removeCallbacksAndMessages(null)
        // This is the one completion transition; ticks never finish a guided recording.
        store.session(current.copy(remainingMs = 0, deadlineMs = SystemClock.elapsedRealtime(), status = TimerStatus.FINISHED, waitingForAudio = false))
        finishSession()
    }
    private fun notification(): Notification {
        val content = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun action(action: String, code: Int) = PendingIntent.getService(this, code,
            Intent(this, MeditationService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_breath)
            .setContentTitle(timeLabel(store.timer.value.remainingMs))
            .setContentText(GuidedMeditations.find(store.timer.value.guidedAudioId)?.let { enumText(it.title) } ?: "Meditation")
            .setContentIntent(content).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(if(Build.VERSION.SDK_INT >= 31) Notification.CATEGORY_STOPWATCH else Notification.CATEGORY_ALARM)
            .addAction(Notification.Action.Builder(null, uiText("Pause", "Paus"), action(PAUSE, 1)).build())
            .addAction(Notification.Action.Builder(null, uiText("Stop", "Stoppa"), action(STOP, 2)).build()).build()
    }
    private fun chime(event: ChimeEvent) = feedback.play(store.nextChime(event))
    private fun finishSession() {
        narration.release(); releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE)
        val guided = store.timer.value.guidedAudioId != null
        feedback.play(if(guided) ChimeCue(ChimeSound.DOUBLE) else store.nextChime(ChimeEvent.END),
            if(guided) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_ALARM) {
            if(store.timer.value.status != TimerStatus.RUNNING) stopSelf()
        }
    }
    private fun releaseWakeLock() { wakeLock?.let { if(it.isHeld) it.release() }; wakeLock = null }
    private fun stopQuietly() { releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    private fun stopForSwitch() {
        handler.removeCallbacksAndMessages(null)
        store.session(store.timer.value.interrupted(SystemClock.elapsedRealtime(), narration.positionMs))
        feedback.stop(); narration.release(); stopQuietly()
    }
    override fun onDestroy() {
        if(active === this) active = null
        handler.removeCallbacksAndMessages(null); releaseWakeLock(); narration.release(); feedback.stop()
        unregisterReceiver(noisy); super.onDestroy()
    }
    override fun onBind(intent: Intent?) = null
    companion object {
        private var active: MeditationService? = null
        /** UI and service callbacks both run on the main thread. Does not launch a service. */
        fun stopForPresetSwitch() { active?.stopForSwitch(); _failure.value = null }
        private val _failure = MutableStateFlow<ServiceFailure?>(null)
        val failure = _failure.asStateFlow()
        const val START = "dev.kalle.onebreath.START"
        const val RESUME = "dev.kalle.onebreath.RESUME"
        const val PAUSE = "dev.kalle.onebreath.PAUSE"
        const val STOP = "dev.kalle.onebreath.STOP"
        private const val CHANNEL = "meditation"
        private const val NOTIFICATION = 1
        fun command(context: Context, action: String) {
            val intent = Intent(context, MeditationService::class.java).setAction(action)
                .putExtra("preset_revision", context.breathStore.presetRevision)
            if(action == START || action == RESUME) {
                tryForegroundServiceStart("Meditation", { _failure.value = it }) { context.startForegroundService(intent) }
            } else { _failure.value = null; context.startService(intent) }
        }
    }
}

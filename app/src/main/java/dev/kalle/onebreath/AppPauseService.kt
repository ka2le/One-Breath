package dev.kalle.onebreath

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.view.*
import android.view.inputmethod.InputMethodManager
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop

fun Context.hasUsageAccess(): Boolean = getSystemService(AppOpsManager::class.java)
    .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED
fun Context.pausePermissionsGranted() = hasUsageAccess() && Settings.canDrawOverlays(this)

// API 28 names are aliases of ACTIVITY_RESUMED/PAUSED on newer Android.
@Suppress("DEPRECATION")
class AppPauseService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var channel: String
    private var polling: Job? = null
    private lateinit var visits: UsageVisitTracker
    private var overlay: View? = null
    private var overlayPackage: String? = null
    private var overlayAll = false
    private var cursor = UsageCursor(System.currentTimeMillis(), SystemClock.elapsedRealtime())
    private var trackedSince = LocalDate.now()
    private var trackingRegular = false
    private val seen = mutableSetOf<Event>()
    private val windows get() = getSystemService(WindowManager::class.java)
    private data class Event(val time: Long, val type: Int, val pkg: String, val activity: String?)
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            screenInactive(System.currentTimeMillis())
        }
    }
    private fun screenInactive(now: Long) {
        breathStore.budsVisible = false
        dismiss(); visits.reset(); seen.clear()
        cursor = UsageCursor(now, SystemClock.elapsedRealtime(), inactive = true)
    }
    override fun onCreate() {
        super.onCreate()
        val keyboards = getSystemService(InputMethodManager::class.java).inputMethodList.map { it.packageName }.toSet()
        visits = UsageVisitTracker(keyboards)
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        channel = createServiceChannel(CHANNEL, uiText("App pauses", "App-pauser"))
        scope.launch {
            combine(breathStore.selected, breathStore.enabled, breathStore.blockAll, breathStore.exceptions) { _, _, _, _ -> Unit }.collect {
                val regular = breathStore.enabled.value && breathStore.selected.value.isNotEmpty()
                if (regular != trackingRegular) trackedSince = LocalDate.now()
                trackingRegular = regular
                dismiss(); recheckRules(resetApproval = true)
                if (!breathStore.monitoringNeeded()) stopMonitoring()
            }
        }
        scope.launch {
            breathStore.rulesRevision.drop(1).collect { dismiss(); recheckRules(resetApproval = true) }
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { breathStore.stopBlockAll(); breathStore.enable(false); stopMonitoring(); return START_NOT_STICKY }
        breathStore.expireBlockAll()
        if (!breathStore.monitoringNeeded() || !pausePermissionsGranted()) {
            stopMonitoring(); return START_NOT_STICKY
        }
        val content = PendingIntent.getActivity(this, 10, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 11, Intent(this, AppPauseService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_breath)
            .setContentTitle(uiText("App pauses on", "App-pauser är på")).setContentText(uiText("Tap to change apps or turn off", "Tryck för att ändra appar eller stänga av"))
            .setContentIntent(content).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, uiText("Stop", "Stoppa"), stop).build())
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        val notification = builder.build()
        if (!tryForegroundServiceStart(uiText("App pauses", "App-pauser"), { _failure.value = it }) {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTIFICATION, notification)
        }) {
            stopMonitoring()
            return START_NOT_STICKY
        }
        _running.value = true
        _failure.value = null
        if (polling?.isActive != true) polling = scope.launch {
            while (isActive) {
                breathStore.expireBlockAll()
                breathStore.expireRepeatWindows()
                if (!breathStore.monitoringNeeded()) { stopMonitoring(); break }
                if (!pausePermissionsGranted()) { stopMonitoring(); break }
                val now = System.currentTimeMillis()
                if (!getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
                    screenInactive(now)
                    delay(1000); continue
                }
                val elapsed = SystemClock.elapsedRealtime()
                val begin = cursor.queryStart(now, elapsed) ?: run {
                    visits.reset(); dismiss(); seen.clear()
                    cursor = UsageCursor(now, elapsed)
                    now
                }
                val query = cursor
                val events = withContext(Dispatchers.IO) { readEvents(begin, now) }
                // Screen-off may arrive while the query is in flight.
                if (cursor !== query || !getSystemService(PowerManager::class.java).isInteractive ||
                    getSystemService(KeyguardManager::class.java).isKeyguardLocked) continue
                cursor = UsageCursor(now, elapsed, epoch = begin)
                // Screen-off gaps within this service lifetime have no app opens.
                // Fill those dates on wake without querying or keeping the CPU awake overnight.
                breathStore.markBlockingDay(trackedSince)
                trackedSince = LocalDate.now()
                for (event in events) if (seen.add(event)) {
                    when (event.type) {
                        UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                            val buds = event.pkg == ListeningProvider.BUDS
                            val sameListeningStart = buds && breathStore.listeningVisitCounted
                            // Only a package transition starts another visit; activities/IME and rule rechecks do not.
                            if (event.pkg != visits.foreground && !allActive() && breathStore.enabled.value &&
                                event.pkg in breathStore.selected.value && event.pkg !in protectedPackages())
                                if (!sameListeningStart) breathStore.recordRepeatOpen(event.pkg)
                            breathStore.budsVisible = buds
                            if (!buds) breathStore.listeningVisitCounted = false
                            visits.resumed(event.pkg, event.activity, targetsFor(event.pkg), true, unlocked())
                        }
                        UsageEvents.Event.MOVE_TO_BACKGROUND -> visits.paused(event.pkg, event.activity, SystemClock.elapsedRealtime())
                    }
                }
                seen.removeAll { it.time < now - 4000 }
                visits.settle(SystemClock.elapsedRealtime())
                if (visits.foreground != ListeningProvider.BUDS) breathStore.budsVisible = false
                recheckRules()
                if (visits.pending != overlayPackage || (visits.pending != null && overlayAll != allActive())) {
                    dismiss()
                    visits.pending?.let { show(it) }
                }
                (overlay as? PausePromptView)?.let {
                    if (overlayAll) it.updateBlockAll(breathStore.blockAllRemaining())
                    else updateUsage(it, overlayPackage ?: "")
                }
                delay(250)
            }
        }
        return START_STICKY
    }
    private fun readEvents(begin: Long, end: Long): List<Event> = runCatching {
        val events = getSystemService(UsageStatsManager::class.java).queryEvents(begin, end)
        val event = UsageEvents.Event()
        buildList {
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND || event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND)
                    event.packageName?.let { add(Event(event.timeStamp, event.eventType, it, event.className)) }
            }
        }
    }.getOrDefault(emptyList())
    private val protected by lazy { protectedAppPackages(this) }
    private fun protectedPackages() = protected
    private fun allActive() = breathStore.blockAllRemaining() > 0
    private fun targetsFor(pkg: String) = if (blockedByRules(pkg, breathStore.selected.value, breathStore.enabled.value,
        allActive(), breathStore.exceptions.value, protectedPackages()) &&
        (allActive() || breathStore.mode(pkg) == BlockingMode.USAGE_LIMITS || breathStore.repeatShouldPause(pkg))) setOf(pkg) else emptySet()
    private fun unlocked() = if (allActive()) emptySet() else breathStore.unlockedPackages(SystemClock.elapsedRealtime())
    private fun recheckRules(resetApproval: Boolean = false) {
        visits.recheck(visits.foreground?.let(::targetsFor) ?: emptySet(), true, unlocked(), resetApproval)
    }
    private fun show(pkg: String) {
        val all = allActive()
        val view = PausePromptView(this, pkg, onNotNow = {
            // No global accessibility actions: request the normal Home activity.
            runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onSuccess { dismiss(); visits.reset() }
                .onFailure { dismiss(); visits.reset(); breathStore.stopBlockAll(); breathStore.enable(false) }
        }, onOpen = {
            if (all) {
                breathStore.stopBlockAll()
                recheckRules(resetApproval = true)
                dismiss()
                return@PausePromptView
            }
            // A task only approves the still-pending visit, never a newer app transition.
            if (!allActive() && visits.pending == pkg && breathStore.enabled.value && pkg in breathStore.selected.value) {
                visits.approve()?.let {
                    if (breathStore.mode(it) == BlockingMode.USAGE_LIMITS) {
                        breathStore.recordOpen(it); breathStore.unlock(it, SystemClock.elapsedRealtime())
                    } else breathStore.approveRepeatOpen(it)
                }
            }
            dismiss()
        }, blockAll = all)
        if (all) view.updateBlockAll(breathStore.blockAllRemaining())
        else updateUsage(view, pkg)
        view.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        view.setOnApplyWindowInsetsListener { _, insets ->
            val bars = WindowInsetsCompat.toWindowInsetsCompat(insets, view).getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val density = resources.displayMetrics.density
            view.setPadding((28 * density).toInt() + bars.left, (36 * density).toInt() + bars.top,
                (28 * density).toInt() + bars.right, (30 * density).toInt() + bars.bottom)
            insets
        }
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.OPAQUE).apply {
            gravity = Gravity.FILL; title = uiText("One Breath pause", "Paus med One Breath"); screenOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            dimAmount = 0f
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            windows.addView(view, params); overlay = view; overlayPackage = pkg; overlayAll = all; view.requestFocus()
            if (Build.VERSION.SDK_INT >= 30) view.windowInsetsController?.setSystemBarsAppearance(0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            view.requestApplyInsets()
        }
        catch (_: WindowManager.BadTokenException) { visits.reset() }
        catch (_: SecurityException) { stopMonitoring() }
    }
    private fun updateUsage(view: PausePromptView, pkg: String) {
        val repeat = breathStore.mode(pkg) == BlockingMode.REPEAT_OPENS
        val now = SystemClock.elapsedRealtime()
        val usage = if (repeat) breathStore.repeatUsage(pkg, now) else breathStore.usage(pkg)
        val atLimit = if (repeat) usage.exceeded else usage.reached
        val streakDays = if (atLimit) currentLimitStreak(breathStore.history.value, LocalDate.now()) else 0
        view.updateUsage(usage, if (repeat) breathStore.repeatMinutes(pkg) else null,
            if (repeat) breathStore.repeatRemaining(pkg, now) else 0L, streakDays)
    }
    private fun dismiss() { overlay?.let { runCatching { windows.removeViewImmediate(it) } }; overlay = null; overlayPackage = null }
    private fun stopMonitoring() { _running.value = false; dismiss(); visits.reset(); polling?.cancel(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy() { breathStore.budsVisible = false; _running.value = false; dismiss(); scope.cancel(); runCatching { unregisterReceiver(screenReceiver) }; super.onDestroy() }
    override fun onBind(intent: Intent?) = null
    companion object {
        private const val CHANNEL = "app_pauses"
        private const val NOTIFICATION = 2
        const val STOP = "dev.kalle.onebreath.STOP_PAUSES"
        private val _running = MutableStateFlow(false)
        val running = _running.asStateFlow()
        private val _failure = MutableStateFlow<ServiceFailure?>(null)
        val failure = _failure.asStateFlow()
        /** Call from visible UI or the exempt boot/package-replaced system broadcasts. */
        fun reconcile(context: Context) {
            if (context.breathStore.monitoringNeeded() && context.pausePermissionsGranted())
                tryForegroundServiceStart(uiText("App pauses", "App-pauser"), { _failure.value = it }) { context.startForegroundService(Intent(context, AppPauseService::class.java)) }
            else {
                _failure.value = null
                context.stopService(Intent(context, AppPauseService::class.java))
            }
        }
    }
}

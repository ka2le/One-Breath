package dev.kalle.onebreath

import android.app.*
import android.content.Intent
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import java.io.FileInputStream

internal fun AudioManager.isChimePlaying() = activePlaybackConfigurations.any {
    it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA &&
        it.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_SONIFICATION
}

/** Emulator-only integration runner. Does not require test-only hooks in the app. */
class BreathChecks : Instrumentation() {
    private val automation by lazy { getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES) }
    private val store get()=targetContext.breathStore
    private val browserPackage by lazy { installedApps(targetContext).first {it.label=="Chrome"}.packageName }
    private var passed=0
    private var originalNavigation: String? = null
    private var chimesOnly = false
    private var blockAllOnly = false
    private var blockAllLayoutOnly = false
    private var appListsOnly = false
    private var scrollOnly = false
    private var repeatOnly = false
    private var rotationOnly = false
    private var backgroundLayoutOnly = false
    private var remindersOnly = false
    private var settingsOnly = false
    private var queuesOnly = false
    private var queueMode = "queues"
    private var reminderLayoutOnly = false
    private var linkedOnly = false
    private var linkedLayout = false
    private var reviewOnly = false
    private var clockControls = false
    private var guidedOnly = false
    private var guidedCompact = false
    private var contextOnly = false
    private var guidedLibrary = false
    private var glenVoices = false
    private var presetKeyboard = false
    private var presetMenu = false
    private var exportAudio = false
    private var studio = false
    private var presetTypes = false
    private var guidedPauses = false
    override fun onCreate(arguments: Bundle?) {
        exportAudio = arguments?.getString("checks") == "export_audio"
        studio = arguments?.getString("checks") == "studio"
        presetTypes = arguments?.getString("checks") == "preset_types"
        glenVoices = arguments?.getString("checks") == "glen_voices"
        presetKeyboard = arguments?.getString("checks") == "preset_keyboard"
        presetMenu = arguments?.getString("checks") == "preset_menu"
        guidedPauses = arguments?.getString("checks") == "guided_pauses"
        guidedLibrary = arguments?.getString("checks") == "guided_library"
        contextOnly = arguments?.getString("checks") == "context"
        reviewOnly = arguments?.getString("checks") == "review"
        clockControls = arguments?.getString("checks") == "clock_controls"
        guidedCompact = arguments?.getString("checks") == "guided_compact"
        guidedOnly = guidedCompact || arguments?.getString("checks") == "guided"
        chimesOnly = arguments?.getString("checks") == "chimes"
        linkedLayout = arguments?.getString("checks") == "linked_layout"
        linkedOnly = linkedLayout || arguments?.getString("checks") == "linked_apps"
        settingsOnly = arguments?.getString("checks") == "settings"
        queueMode = arguments?.getString("checks") ?: "queues"
        queuesOnly = queueMode in listOf("queues", "queue_scroll", "queue_playback")
        remindersOnly = arguments?.getString("checks") == "reminders"
        reminderLayoutOnly = arguments?.getString("checks") == "reminders_layout"
        rotationOnly = arguments?.getString("checks") == "rotation"
        backgroundLayoutOnly = arguments?.getString("checks") == "background_layout"
        repeatOnly = arguments?.getString("checks") == "repeat_opens"
        blockAllOnly = arguments?.getString("checks") == "block_all"
        blockAllLayoutOnly = arguments?.getString("checks") == "block_all_layout"
        scrollOnly = arguments?.getString("checks") == "scroll_only"
        appListsOnly = scrollOnly || arguments?.getString("checks") == "app_lists"
        super.onCreate(arguments); start()
    }
    override fun onStart() {
        var resultCode=Activity.RESULT_OK
        var resultText=""
        try {
            if (exportAudio) {
                resultText = PresetTypeChecks(this).runExport()
            } else if (studio) {
                resultText = PresetTypeChecks(this).runStudio()
            } else if (presetTypes) {
                resultText = PresetTypeChecks(this).run()
            } else if (glenVoices) {
                resultText = GlenVoiceChecks(this).run()
            } else if (presetKeyboard) {
                resultText = PresetMenuChecks(this).runKeyboard()
            } else if (presetMenu) {
                resultText = PresetMenuChecks(this).run()
            } else if (guidedPauses) {
                resultText = GuidedPauseChecks(this).run()
            } else if (guidedLibrary || guidedOnly) {
                resultText = GuidedLibraryChecks(this).run()
            } else if (contextOnly) {
                resultText = ContextChecks(this).run()
            } else if (clockControls) {
                resultText = ReviewChecks(this).runClockControls()
            } else if (reviewOnly) {
                resultText = ReviewChecks(this).run()
            } else if (linkedOnly) {
                resultText = if(linkedLayout) LinkedAppsChecks(this).runLayout() else LinkedAppsChecks(this).run()
            } else if (queuesOnly) {
                val checks = QueueChecks(this)
                resultText = when(queueMode) { "queue_scroll" -> checks.runScroll(); "queue_playback" -> checks.runPlayback(); else -> checks.run() }
            } else if (settingsOnly) {
                resultText = SettingsChecks(this).run()
            } else if (remindersOnly || reminderLayoutOnly) {
                resultText = ReminderChecks(this).run(reminderLayoutOnly)
            } else if (backgroundLayoutOnly) {
                launch()
                waitFor("settings ready",30_000) {node("Settings")!=null}
                tap("Settings"); tap("Background settings")
                waitFor("background settings ready") {node("App settings")!=null}
                val metrics=targetContext.resources.displayMetrics
                var control=node("App settings")!!
                while(!control.isClickable) control=control.parent ?: error("Missing button")
                val button=Rect().also {control.getBoundsInScreen(it)}
                check("app settings button stays above navigation area") {button.bottom < metrics.heightPixels-20 && button.height()>=48*metrics.density}
                screenshot("background-settings")
                tap("App settings")
                waitFor("shortcut opens Android app details") {automation.rootInActiveWindow?.packageName?.toString()=="com.android.settings"}
                resultText="$passed Android background-layout checks passed\n"
            } else if (rotationOnly) {
                checkRotationAndBackground()
                resultText="$passed Android rotation/background checks passed\n"
            } else if (repeatOnly) {
                shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
                shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
                checkRepeatOpens()
                resultText="$passed Android repeat-open checks passed\n"
            } else if (appListsOnly) {
                shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
                shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
                launch()
                waitFor("app ready for app-list checks",30_000) {node("Block all")!=null}
                checkAppLists(!scrollOnly)
                resultText="$passed Android app-list checks passed\n"
            } else if (chimesOnly) {
                runOnMainSync {
                    store.duration(1); store.intervalSeconds(0)
                    store.chimes(ChimeEvent.entries.associateWith(::defaultCue)); store.chimeEvent(ChimeEvent.START)
                    store.session(TimerSession())
                }
                launch()
                waitFor("app ready for chime checks",30_000) {node("Meditate")!=null}
                tap("Meditate")
                checkChimeOptions()
                resultText="$passed Android chime checks passed\n"
            } else if (blockAllLayoutOnly) {
                shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
                shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
                launch()
                waitFor("app ready for Block all layout checks",30_000) {node("Block all")!=null}
                checkBlockAllLayout()
                resultText="$passed Android Block all layout checks passed\n"
            } else if (blockAllOnly) {
                shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
                shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
                launch()
                waitFor("app ready for Block all checks",30_000) {node("Block")!=null}
                checkBlockAll()
                resultText="$passed Android Block all checks passed\n"
            } else {
            checkDailyPersistence()
            check("notification permission declared for opt-in reminders") {
                targetContext.packageManager.getPackageInfo(targetContext.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
                    .requestedPermissions.orEmpty().any {it=="android.permission.POST_NOTIFICATIONS"}
            }
            if(Build.VERSION.SDK_INT>=33) check("notifications disabled without permission") {
                !targetContext.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
            }
            runOnMainSync {
                store.session(TimerSession())
                store.duration(10); store.intervalSeconds(0); store.enable(true)
                if(browserPackage in store.selected.value) store.select(browserPackage)
            }
            launch()
            waitFor("Apps UI",30_000) { node("Block")!=null }
            waitFor("launchable app grid",15_000) { node("Chrome")!=null }
            screenshot("bottom-block")
            check("own app excluded from grid") { node("One Breath")==null }
            check("no accessibility service declared") {
                targetContext.packageManager.getPackageInfo(targetContext.packageName, android.content.pm.PackageManager.GET_SERVICES)
                    .services.orEmpty().none { it.permission == "android.permission.BIND_ACCESSIBILITY_SERVICE" }
            }
            check("usage and overlay start ungranted") {!targetContext.pausePermissionsGranted()}
            tap("History")
            waitFor("history week and month controls") {node("Week")!=null && node("Month")!=null}
            tap("App time graph")
            waitFor("history requests usage access without overlays") {node("Usage access")!=null}
            screenshot("history-empty")
            tap("Block")
            tap("Set up blocking")
            waitFor("usage setup explanation") {node("Usage access")!=null}
            check("setup has no notification opt-in") {node("Notifications")==null}
            screenshot("usage-setup")
            tap("Usage access")
            waitFor("usage system settings") {automation.rootInActiveWindow?.packageName?.toString()=="com.android.settings"}
            shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
            shell("input keyevent KEYCODE_BACK")
            waitFor("overlay setup next") {node("Display over apps")!=null}
            tap("Display over apps")
            waitFor("overlay system settings") {automation.rootInActiveWindow?.packageName?.toString()=="com.android.settings"}
            shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
            shell("input keyevent KEYCODE_BACK")
            waitFor("permissions ready") {node("Done")!=null}
            tap("Done")
            tap("Add Chrome")
            waitFor("chosen app moves out of add grid") {node("Chrome settings")!=null && node("Add Chrome")==null}
            check("new selection gets default allowance") {store.usage(browserPackage)==AppDailyUsage(0,10)}
            screenshot("chosen-apps")
            checkChosenGrid()
            tap("Chrome settings")
            waitFor("per-app settings wheel") {node("Daily opens wheel")!=null && node("Remove")!=null}
            screenshot("bottom-app-settings")
            fun bounds(label: String)=Rect().also {node(label)!!.getBoundsInScreen(it)}
            check("opens wheel left of minutes wheel") {bounds("Daily opens wheel").right<=bounds("Unlock minutes wheel").left}
            check("Remove at top right") {bounds("Remove").bottom<bounds("Daily opens wheel").top && bounds("Remove").centerX()>bounds("Daily opens wheel").centerX()}
            check("presets ordered 5/1, 10/10, 4/20") {bounds("5 opens per day, 1 minute").left<bounds("10 opens per day, 10 minutes").left && bounds("10 opens per day, 10 minutes").left<bounds("4 opens per day, 20 minutes").left}
            check("both app wheels visible together") {node("Unlock minutes wheel")!=null && node("Daily opens wheel")!=null}
            check("task unlock defaults off") {store.taskUnlock.value[browserPackage]!=true}
            tap("5 opens per day, 1 minute")
            tap("Task unlock")
            tap("Close sheet")
            waitFor("paired preset saved") {node("Daily opens wheel")==null && store.usage(browserPackage).allowed==5 && store.unlockMinutes.value[browserPackage]==1}
            check("settings survive store recreation") {BreathStore(targetContext).usage(browserPackage).allowed==5 && BreathStore(targetContext).taskUnlock.value[browserPackage]==true}
            check("task setting is per app") {BreathStore(targetContext).taskUnlock.value["another.app"]!=true}
            tap("Chrome settings")
            waitFor("settings restores both wheels") {node("Daily opens wheel")?.stateDescription?.toString()=="5 opens per day" && node("Unlock minutes wheel")?.stateDescription?.toString()=="1 minute"}
            screenshot("app-unlock")
            tap("4 opens per day, 20 minutes")
            waitFor("preset centers both wheels") {node("Daily opens wheel")?.stateDescription?.toString()=="4 opens per day" && node("Unlock minutes wheel")?.stateDescription?.toString()=="20 minutes"}
            tap("Task unlock")
            tap("Close sheet")
            check("paired values and disabled task save") {BreathStore(targetContext).unlockMinutes.value[browserPackage]==20 && store.usage(browserPackage).allowed==4 && store.taskUnlock.value[browserPackage]==false}
            tap("Chrome settings")
            tap("10 opens per day, 10 minutes")
            tap("Task unlock")
            shell("input keyevent KEYCODE_BACK")
            waitFor("dismiss settings") {node("Daily opens wheel")==null}
            check("dismissal retains edits") {store.usage(browserPackage).allowed==10 && store.unlockMinutes.value[browserPackage]==10 && store.taskUnlock.value[browserPackage]==true}
            runOnMainSync {store.saveAppSettings(browserPackage,BlockingMode.USAGE_LIMITS,4,20,5,10,false)}
            tap("Chrome settings")
            tap("Remove")
            waitFor("remove moves app back to add grid") {node("Add Chrome")!=null && browserPackage !in store.selected.value}
            tap("Add Chrome")
            waitFor("re-add keeps allowance") {node("Chrome settings")!=null && store.usage(browserPackage).allowed==4}
            check("preview eye removed from Block toolbar") {node("Preview pause")==null && node("Preview Block")==null}
            tap("History")
            screenshot("bottom-history")
            tap("Settings")
            waitFor("Preview Block in settings") {node("Preview Block")!=null}
            screenshot("bottom-settings")
            tap("Preview Block")
            waitFor("preview always shows a counter") {node("Today: 0/10")!=null}
            tap("Open App")
            waitFor("preview returns to Settings") {node("Preview Block")!=null}
            tap("Close settings sheet")
            waitFor("settings closed") {node("Block")!=null}
            check("preview does not count as an app open") {store.usage(browserPackage).opens==0 && store.usage(targetContext.packageName).opens==0}
            tap("Block")
            runOnMainSync {store.select(browserPackage); store.allowance(browserPackage,1)}
            tap("Meditate")
            waitFor("timer screen") { node("Start meditation")!=null }
            screenshot("bottom-meditation")
            tap("Meditation duration 10:00")
            waitFor("minute wheel") { node("Meditation minutes wheel")!=null }
            screenshot("time-picker")
            automation.waitForIdle(500,5000)
            val wheel=node("Meditation minutes wheel")!!
            val bounds=Rect().also {wheel.getBoundsInScreen(it)}
            swipe(bounds.centerX().toFloat(),bounds.centerY()+120f,bounds.centerX().toFloat(),bounds.centerY()-150f)
            waitFor("wheel responds to swipe") {node("Meditation minutes wheel")?.stateDescription?.toString()?.let {it!="10 minutes"}==true}
            Thread.sleep(1200)
            tap("Close sheet")
            waitFor("wheel saves") { node("Meditation minutes wheel")==null }
            check("wheel changes duration") { store.duration.value!=10 }
            runOnMainSync {store.duration(5); store.intervalSeconds(60)}
            tap("Meditation duration 5:00")
            waitFor("five-minute interval slider") {node("Interval chime slider")!=null}
            setProgress("Interval chime slider",1f)
            waitFor("five-minute slider begins at fifteen seconds") {node("Interval chime slider")?.stateDescription?.toString()=="Every 15s"}
            setProgress("Interval chime slider",5f)
            waitFor("slider selects mixed minutes and seconds") {node("Interval chime slider")?.stateDescription?.toString()=="Every 1m 15s"}
            screenshot("interval-five-minute-settings")
            tap("Close sheet")
            waitFor("second interval saves without truncation") {store.duration.value==5 && store.intervalSeconds.value==75 && node("Interval chime slider")==null}
            check("second interval survives store recreation") {BreathStore(targetContext).intervalSeconds.value==75}
            tap("Meditation duration 5:00")
            tap("10 minute preset")
            waitFor("ten-minute duration changes slider steps") {node("Meditation minutes wheel")?.stateDescription?.toString()=="10 minutes"}
            val sliderBounds=Rect().also {node("Interval chime slider")!!.getBoundsInScreen(it)}
            swipe(sliderBounds.centerX().toFloat(),sliderBounds.bottom-26f,sliderBounds.centerX().toFloat(),sliderBounds.top-40f)
            waitFor("drag reaches ten-minute maximum below completion") {node("Interval chime slider")?.stateDescription?.toString()=="Every 9m 30s"}
            screenshot("interval-ten-minute-settings")
            tap("5 minute preset")
            waitFor("shorter duration refits interval below completion") {node("Interval chime slider")?.stateDescription?.toString()=="Every 4m 45s"}
            shell("input keyevent KEYCODE_BACK")
            waitFor("retain interval and duration edits") {node("Interval chime slider")==null && store.duration.value==10 && store.intervalSeconds.value==570}
            runOnMainSync {store.duration(5); store.intervalSeconds(75)}
            setProgress("Interval chime",1f)
            waitFor("quick slider selects fifteen seconds") {store.intervalSeconds.value==15}
            screenshot("interval-quick-slider")
            tap("Start meditation")
            waitFor("service uses seconds for selected interval") {store.timer.value.status==TimerStatus.RUNNING && store.timer.value.intervalMs==15_000L}
            tap("Stop meditation")
            waitFor("subminute session stops") {store.timer.value.status==TimerStatus.IDLE}
            runOnMainSync { store.duration(1); store.intervalSeconds(0) }
            tap("Start meditation")
            waitFor("service starts") { store.timer.value.status==TimerStatus.RUNNING }
            val audio=targetContext.getSystemService(AudioManager::class.java)
            waitFor("new meditation plays starting chime with intervals off") {audio.isChimePlaying()}
            val alarmVolume=audio.getStreamVolume(AudioManager.STREAM_ALARM)
            val musicVolume=audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val louder=musicVolume<audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            shell("input keyevent ${if(louder) "KEYCODE_VOLUME_UP" else "KEYCODE_VOLUME_DOWN"}")
            waitFor("Meditate volume buttons adjust media volume") {audio.getStreamVolume(AudioManager.STREAM_MUSIC)!=musicVolume}
            check("Meditate volume buttons leave alarm volume alone") {audio.getStreamVolume(AudioManager.STREAM_ALARM)==alarmVolume}
            screenshot("starting-chime-volume")
            shell("input keyevent ${if(louder) "KEYCODE_VOLUME_DOWN" else "KEYCODE_VOLUME_UP"}")
            // The system volume panel doesn't own Back; dismiss with an outside touch.
            shell("input tap 100 200")
            waitFor("pause control visible") {node("Pause meditation")!=null}
            if(Build.VERSION.SDK_INT>=33) checkHiddenNotification("timer","Meditation")
            Thread.sleep(1200)
            tap("Pause meditation")
            waitFor("UI pause") {store.timer.value.status==TimerStatus.PAUSED}
            val remaining=store.timer.value.remainingMs
            Thread.sleep(1100)
            check("paused timer stays still") {store.timer.value.remainingMs==remaining}
            tap("Resume meditation")
            waitFor("UI resume") {store.timer.value.status==TimerStatus.RUNNING}
            Thread.sleep(800)
            check("resume keeps remainder") {store.timer.value.remainingMs<remaining}
            check("resume does not replay starting chime") {!audio.isChimePlaying()}
            launch()
            Thread.sleep(800)
            check("reopening running session does not replay starting chime") {!audio.isChimePlaying()}
            tap("Stop meditation")
            waitFor("UI stop") {store.timer.value.status==TimerStatus.IDLE}

            // Run the real foreground service, MediaPlayer, interval accounting and wake lock
            // with a short pure-model session; production Start still clamps to 1–180 minutes.
            runOnMainSync {
                store.session(TimerSession(durationMs=4500,intervalMs=1000).start(SystemClock.elapsedRealtime()))
                MeditationService.command(targetContext,MeditationService.RESUME)
            }
            shell("input keyevent KEYCODE_HOME")
            shell("input keyevent KEYCODE_SLEEP")
            waitFor("screen-off interval") {store.timer.value.lastChime>=1}
            waitFor("screen-off completion",10_000) {store.timer.value.status==TimerStatus.FINISHED}
            check("completion clears countdown") {store.timer.value.remainingMs==0L}
            check("completion records a meditation day") {store.history.value.values.sumOf {it.sessions}==1 && store.history.value.values.sumOf {it.meditationMs}>=4500}
            Thread.sleep(4700)
            check("completion releases timer wake lock") {!shell("dumpsys power").lineSequence().any {it.contains("PARTIAL_WAKE_LOCK") && it.contains("1Breath:meditation")}}
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
            launch()
            waitFor("background completion returns to ready timer") {node("Start meditation")!=null && node("Meditation duration 1:00")!=null}
            check("completed timer has no reset or completion gate") {node("Reset timer")==null && node("Meditation complete")==null}
            tap("Meditation duration 1:00")
            waitFor("completed timer allows duration editing immediately") {node("Meditation minutes wheel")!=null}
            shell("input keyevent KEYCODE_BACK")
            waitFor("duration sheet dismisses after completion") {node("Meditation minutes wheel")==null}
            // Complete again with the app visible, then start during the final bell's cleanup delay.
            runOnMainSync {
                store.session(TimerSession(durationMs=1500).start(SystemClock.elapsedRealtime()))
                MeditationService.command(targetContext,MeditationService.RESUME)
            }
            waitFor("foreground session completes") {store.timer.value.status==TimerStatus.FINISHED}
            waitFor("foreground completion immediately shows ready timer") {node("Start meditation")!=null && node("Meditation duration 1:00")!=null && node("Reset timer")==null}
            waitFor("completion bell plays while timer is ready") {audio.isChimePlaying()}
            screenshot("meditation-ready-after-completion")
            tap("Start meditation")
            waitFor("ready timer starts a new full session directly") {store.timer.value.status==TimerStatus.RUNNING && store.timer.value.durationMs==60_000L}
            Thread.sleep(5000)
            check("previous completion cleanup does not stop the new session") {store.timer.value.status==TimerStatus.RUNNING && store.timer.value.remainingMs>0}
            check("completion history remains recorded exactly once per session") {BreathStore(targetContext).history.value.values.sumOf {it.sessions}==2}
            runOnMainSync { MeditationService.command(targetContext,MeditationService.STOP) }
            waitFor("reset before gate") {store.timer.value.status==TimerStatus.IDLE}
            checkChimeOptions()
            tap("History")
            waitFor("history meditation chart") {node("Daily meditation chart")!=null}
            screenshot("history-week")
            tap("Month")
            waitFor("month chart has thirty days") {node("Daily meditation chart")?.rangeInfo?.max==29f}
            screenshot("history-month")
            val currentPeriod=node("Daily meditation chart")!!.stateDescription.toString()
            tap("Previous period")
            waitFor("previous history period") {node("Daily meditation chart")?.stateDescription?.toString()!=currentPeriod}
            tap("Next period")
            tap("Week")
            tap("App time graph")
            waitFor("Android usage totals imported",15_000) {store.history.value.values.any {it.appUsageMs!=null}}
            screenshot("history-usage")
            tap("Limits graph")
            screenshot("history-limits")
            val display=targetContext.resources.displayMetrics
            repeat(2) {swipe(display.widthPixels*.8f,display.heightPixels*.72f,display.widthPixels*.8f,display.heightPixels*.3f)}
            waitFor("history totals reachable by scrolling") {node("Days available")!=null}
            screenshot("history-totals")
            tap("Block")
            runOnMainSync { store.select(browserPackage); store.enable(true) }
            runOnMainSync {AppPauseService.reconcile(targetContext)}
            waitFor("usage monitor running") {AppPauseService.running.value}
            if(Build.VERSION.SDK_INT>=33) checkHiddenNotification("pauses","App pauses on")
            Thread.sleep(2000)
            shell("input keyevent KEYCODE_HOME")
            openBrowser()
            waitFor("actual app pause",15_000) {node("Not now")!=null}
            check("pause counter before first approval") {node("Today: 0/1")!=null && node("Maximum reached")==null}
            screenshot("pause")
            check("gesture navigation active") {shell("settings get secure navigation_mode").trim()=="2"}
            checkSystemBars("gesture")
            shell("cmd statusbar expand-notifications")
            waitFor("notification shade stays usable") {automation.rootInActiveWindow?.packageName?.toString()=="com.android.systemui"}
            shell("cmd statusbar collapse")
            waitFor("pause returns after notification shade") {node("Not now")!=null}
            originalNavigation=shell("cmd overlay list --user 0").lineSequence()
                .firstOrNull {it.startsWith("[x] com.android.internal.systemui.navbar.")}?.removePrefix("[x] ")
            require(originalNavigation!=null) {"No active navigation overlay found"}
            tap("Open App")
            check("first approval counts once") {store.usage(browserPackage).opens==1}
            check("daily count survives store recreation") {BreathStore(targetContext).usage(browserPackage).opens==1}
            check("unlock persists across store recreation") {browserPackage in BreathStore(targetContext).unlockedPackages(SystemClock.elapsedRealtime())}
            shell("input keyevent KEYCODE_HOME")
            waitFor("Home for unlocked reentry") {automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true}
            openBrowser()
            Thread.sleep(1200)
            check("unlocked reentry has no prompt or extra count") {node("Not now")==null && store.usage(browserPackage).opens==1}
            expireBrowserUnlock()
            Thread.sleep(500)
            check("expired window keeps continuous visit approved") {node("Not now")==null}
            shell("input keyevent KEYCODE_HOME")
            waitFor("Home before navigation mode change") {automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true}
            shell("cmd overlay enable-exclusive --user 0 --category com.android.internal.systemui.navbar.threebutton")
            waitFor("three-button navigation active") {shell("settings get secure navigation_mode").trim()=="0"}
            Thread.sleep(1500)
            openBrowser()
            waitFor("pause with three-button navigation") {node("Not now")!=null}
            check("maximum reached warns before exceeding") {node("Today: 1/1")!=null && node("Maximum reached")!=null}
            screenshot("pause-three-button")
            checkSystemBars("three-button")
            tap("Open App")
            expireBrowserUnlock()
            shell("input keyevent KEYCODE_HOME")
            waitFor("Home before restoring navigation") {automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true}
            shell("cmd overlay enable-exclusive --user 0 --category $originalNavigation")
            waitFor("gesture navigation restored") {shell("settings get secure navigation_mode").trim()=="2"}
            Thread.sleep(1000)
            openBrowser()
            waitFor("pause after navigation restore") {node("Not now")!=null}
            check("exceeded allowance stays marked reached") {node("Today: 2/1")!=null && node("Maximum reached")!=null}
            screenshot("pause-exceeded")
            check("secondary Open App action") {node("Open App")!=null}
            tap("Open App")
            waitFor("approval removes cover") {node("Not now")==null}
            Thread.sleep(750)
            check("continuous visit stays approved") {node("Not now")==null}
            check("continuous visit counted only once") {store.usage(browserPackage).opens==3}
            expireBrowserUnlock()
            shell("input keyevent KEYCODE_HOME")
            Thread.sleep(700)
            openBrowser()
            waitFor("reentry prompts") {node("Not now")!=null}
            tap("Not now")
            waitFor("Not now dismisses") {node("Not now")==null}
            waitFor("Not now returns Home") {automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true}
            check("Not now does not increment count") {store.usage(browserPackage).opens==3}
            openBrowser()
            waitFor("third visit prompts") {node("Not now")!=null}
            shell("input keyevent KEYCODE_BACK")
            waitFor("Back dismisses") {node("Not now")==null}
            waitFor("Back returns Home") {automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true}
            check("Back does not increment count") {store.usage(browserPackage).opens==3}
            checkTaskUnlock()
            openBrowser()
            waitFor("fourth visit prompts") {node("Not now")!=null}
            launch()
            waitFor("return to One Breath clears cover") {node("Block")!=null && node("Not now")==null}
            openBrowser()
            waitFor("visit after One Breath prompts") {node("Not now")!=null}
            runOnMainSync {store.enable(false)}
            waitFor("disabling removes active cover") {node("Not now")==null}
            openBrowser()
            Thread.sleep(1200)
            check("master off suppresses pause") {node("Not now")==null}
            waitFor("master off stops service") {!AppPauseService.running.value}
            launch()
            runOnMainSync {store.enable(true); AppPauseService.reconcile(targetContext)}
            waitFor("monitor restarts") {AppPauseService.running.value}
            shell("input keyevent KEYCODE_HOME")
            Thread.sleep(1000)
            openBrowser()
            waitFor("pause after restart") {node("Not now")!=null}
            shell("input keyevent KEYCODE_SLEEP")
            Thread.sleep(1200)
            check("screen off clears pause") {!shell("dumpsys window windows").contains("One Breath pause")}
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
            launch()
            shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW ignore")
            waitFor("overlay revocation stops service") {!AppPauseService.running.value}
            check("revocation clears overlay") {node("Not now")==null}
            shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
            runOnMainSync {AppPauseService.reconcile(targetContext)}
            waitFor("monitor starts after restored permission") {AppPauseService.running.value}
            shell("appops set dev.kalle.onebreath GET_USAGE_STATS ignore")
            waitFor("usage revocation stops service") {!AppPauseService.running.value}
            shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
            runOnMainSync {AppPauseService.reconcile(targetContext)}
            waitFor("monitor restarts after usage restore") {AppPauseService.running.value}
            runOnMainSync {store.select(browserPackage)}
            waitFor("empty selection stops service") {!AppPauseService.running.value}
            runOnMainSync {store.select(browserPackage); AppPauseService.reconcile(targetContext)}
            waitFor("selected apps restart service") {AppPauseService.running.value}
            runOnMainSync { targetContext.startService(Intent(targetContext,AppPauseService::class.java).setAction(AppPauseService.STOP)) }
            waitFor("service Stop command disables pauses") {!store.enabled.value && !AppPauseService.running.value}
            checkBlockAll()
            checkBlockAllLayout()
            resultText="$passed Android checks passed\n"
            }
        } catch(error: Throwable) {
            automation.takeScreenshot()?.let {bitmap ->
                java.io.File(targetContext.getExternalFilesDir(null),"check-failure.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
            }
            fun describe(root: AccessibilityNodeInfo?): String {
                if(root==null) return "null"
                return "[${root.text}|${root.contentDescription}|${root.packageName}]"+(0 until root.childCount).joinToString("") {describe(root.getChild(it))}
            }
            resultCode=Activity.RESULT_CANCELED
            resultText="FAILED after $passed checks: ${error.stackTraceToString()}\nUI: ${describe(automation.rootInActiveWindow)}\n"
        } finally {
            originalNavigation?.let {shell("cmd overlay enable-exclusive --user 0 --category $it")}
            runOnMainSync {
                store.stopBlockAll()
                store.enable(false)
                if(browserPackage in store.selected.value) store.select(browserPackage)
                store.duration(10); store.intervalSeconds(0)
                store.chimes(ChimeEvent.entries.associateWith(::defaultCue))
                MeditationService.command(targetContext,MeditationService.STOP)
                targetContext.stopService(Intent(targetContext,AppPauseService::class.java))
            }
            shell("appops set dev.kalle.onebreath GET_USAGE_STATS default")
            shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW default")
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
        }
        finish(resultCode,Bundle().apply {putString("stream",resultText)})
    }
    private fun launch() { shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000") }
    private fun checkRepeatOpens() {
        val isolated=object : android.content.ContextWrapper(targetContext) {
            override fun getSharedPreferences(name: String,mode: Int)=super.getSharedPreferences("repeat_checks",mode)
        }
        val prefs=isolated.getSharedPreferences("one_breath",0)
        try {
            prefs.edit().clear().putStringSet("selected",setOf(browserPackage)).putInt("allowance:$browserPackage",12).commit()
            val fresh=BreathStore(isolated)
            check("existing selections default to Usage limits without losing allowance") {
                fresh.mode(browserPackage)==BlockingMode.USAGE_LIMITS && fresh.usage(browserPackage).allowed==12
            }
            fresh.unlock(browserPackage,SystemClock.elapsedRealtime())
            fresh.saveAppSettings(browserPackage,BlockingMode.REPEAT_OPENS,12,20,5,10,true)
            check("switching to repeat clears previous usage unlock") {browserPackage !in fresh.unlockedPackages(SystemClock.elapsedRealtime())}
            repeat(5) {fresh.recordRepeatOpen(browserPackage)}
            check("five repeat opens stay within limit and enter daily totals") {
                fresh.repeatUsage(browserPackage).opens==5 && !fresh.repeatUsage(browserPackage).exceeded &&
                    fresh.history.value.values.sumOf {it.opens}==5 && fresh.history.value.values.none {it.limitExceeded}
            }
            fresh.recordRepeatOpen(browserPackage)
            val restored=BreathStore(isolated)
            check("same-boot recreation retains mode, aggregate, both settings and task") {
                restored.mode(browserPackage)==BlockingMode.REPEAT_OPENS && restored.repeatUsage(browserPackage).opens==6 &&
                    restored.repeatMax(browserPackage)==5 && restored.repeatMinutes(browserPackage)==10 &&
                    restored.usage(browserPackage).allowed==12 && restored.unlockMinutes.value[browserPackage]==20 && restored.taskUnlock.value[browserPackage]==true
            }
            check("repeat attempts do not increment usage approval counter") {restored.usage(browserPackage).opens==0}
            check("sixth repeat is counted without failing the day") {
                restored.repeatShouldPause(browserPackage) && restored.history.value.values.single().let { it.opens == 6 && it.withinLimits }
            }
            val originalStart=restored.repeatWindows.value.getValue(browserPackage).start
            restored.approveRepeatOpen(browserPackage, originalStart + 600_000)
            check("approving at expiry leaves the day within limits") {restored.history.value.values.single().withinLimits}
            restored.approveRepeatOpen(browserPackage)
            val ignored=BreathStore(isolated)
            check("ignore persists on same boot without extending or recounting the bucket") {
                ignored.repeatWindows.value.getValue(browserPackage).ignored && !ignored.repeatShouldPause(browserPackage) &&
                    ignored.repeatUsage(browserPackage).opens==6 && ignored.repeatWindows.value.getValue(browserPackage).start==originalStart &&
                    ignored.history.value.values.single().opens==6 && ignored.history.value.values.single().limitExceeded
            }
            restored.select("another.app")
            restored.saveAppSettings("another.app",BlockingMode.REPEAT_OPENS,10,10,2,3,false)
            restored.recordRepeatOpen("another.app")
            restored.approveRepeatOpen("another.app")
            check("each app has an independent repeat count and duration") {
                restored.repeatUsage(browserPackage).opens==6 && restored.repeatUsage("another.app").opens==1 && restored.repeatMinutes("another.app")==3 &&
                    !restored.repeatWindows.value.getValue("another.app").ignored
            }
            restored.expireRepeatWindows(SystemClock.elapsedRealtime()+600_000)
            check("expiry deletes active bucket but keeps daily history") {
                restored.repeatUsage(browserPackage).opens==0 && !prefs.contains("repeat_window:$browserPackage") &&
                    restored.history.value.values.single().opens==7 && restored.history.value.values.single().limitExceeded
            }
            restored.recordRepeatOpen(browserPackage)
            restored.saveAppSettings(browserPackage,BlockingMode.REPEAT_OPENS,12,20,8,15,true)
            check("editing repeat rule starts fresh without erasing earlier exceedance") {
                restored.repeatUsage(browserPackage).opens==0 && restored.history.value.values.single().limitExceeded
            }
            restored.recordRepeatOpen(browserPackage); restored.select(browserPackage); restored.select(browserPackage)
            check("remove and re-add preserves repeat settings with a fresh bucket") {
                restored.mode(browserPackage)==BlockingMode.REPEAT_OPENS && restored.repeatMax(browserPackage)==8 && restored.repeatUsage(browserPackage).opens==0
            }
            val boot=android.provider.Settings.Global.getInt(targetContext.contentResolver,android.provider.Settings.Global.BOOT_COUNT,0)
            prefs.edit().putString("repeat_window:$browserPackage", "{\"start\":${SystemClock.elapsedRealtime()},\"count\":9,\"boot\":$boot}").commit()
            check("legacy buckets without an ignore flag keep normal enforcement") {BreathStore(isolated).repeatShouldPause(browserPackage)}
            prefs.edit().putString("repeat_window:$browserPackage", "{\"start\":0,\"count\":99,\"boot\":${boot-1},\"ignored\":true}").commit()
            val rebooted=BreathStore(isolated)
            check("reboot invalidates repeat aggregate") {rebooted.repeatUsage(browserPackage).opens==0}
            rebooted.expireRepeatWindows()
            check("invalid bucket is deleted") {!prefs.contains("repeat_window:$browserPackage")}
        } finally {prefs.edit().clear().commit()}

        runOnMainSync {
            store.stopBlockAll(); store.enable(false)
            store.selected.value.toList().forEach(store::select)
            store.select(browserPackage)
            store.saveAppSettings(browserPackage,BlockingMode.USAGE_LIMITS,10,10,5,10,false)
        }
        launch()
        waitFor("repeat fixture chosen app ready",30_000) {node("Chrome settings")!=null}
        tap("Chrome settings")
        waitFor("both mode choices in settings") {node("Usage limits")!=null && node("Repeat opens")!=null}
        tap("Repeat opens")
        waitFor("repeat opens and minutes use snapping wheels") {
            node("Repeat opens wheel")?.stateDescription?.toString()=="5 opens" && node("Repeat minutes wheel")?.stateDescription?.toString()=="10 minutes"
        }
        tap("4 opens per 60 minutes")
        tap("Usage limits")
        check("switching modes retains Usage limits values") {node("Daily opens wheel")?.stateDescription?.toString()=="10 opens per day"}
        tap("Repeat opens")
        check("switching modes retains repeat values") {node("Repeat opens wheel")?.stateDescription?.toString()=="4 opens" && node("Repeat minutes wheel")?.stateDescription?.toString()=="60 minutes"}
        shell("input keyevent KEYCODE_BACK")
        waitFor("Back retains mode and wheels") {node("Chrome settings")!=null && store.mode(browserPackage)==BlockingMode.REPEAT_OPENS && store.repeatMax(browserPackage)==4}
        runOnMainSync {store.saveAppSettings(browserPackage,BlockingMode.REPEAT_OPENS,10,10,5,10,false)}
        tap("Chrome settings"); tap("Repeat opens")
        screenshot("repeat-settings")
        tap("Close sheet")
        waitFor("repeat mode saved") {node("Chrome settings")!=null && store.mode(browserPackage)==BlockingMode.REPEAT_OPENS}
        waitFor("grid exposes repeat icon and current counter") {node("Repeat opens")!=null && node("0/5")!=null}
        screenshot("repeat-grid")
        runOnMainSync {store.enable(true); AppPauseService.reconcile(targetContext)}
        waitFor("repeat monitoring starts") {AppPauseService.running.value}
        fun home() {
            shell("input keyevent KEYCODE_HOME")
            waitFor("Home usable between repeat visits") {automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true}
            Thread.sleep(700)
        }
        for(count in 1..5) {
            home(); openBrowser()
            waitFor("repeat visit $count counted") {store.repeatUsage(browserPackage).opens==count}
            Thread.sleep(900)
            check("repeat visit $count passes with no prompt") {node("Not now")==null}
        }
        home(); openBrowser()
        waitFor("sixth open prompts with exact window counter") {node("10min: 6/5")!=null && node("Not now")!=null && node("Open App")!=null && node("Maximum reached")!=null}
        check("repeat prompt has no daily counter") {node("Today: 0/10")==null}
        screenshot("repeat-pause")
        check("repeat action includes countdown and ignore accessibility meaning") {
            node("Open App")?.text?.toString()?.matches(Regex(".*[0-9]+:[0-9]{2}.*Open App"))==true &&
                node("Open App")?.stateDescription?.toString()?.startsWith("Ignore pauses for")==true
        }
        val timerText=node("Open App")!!.text.toString()
        Thread.sleep(1100)
        waitFor("remaining ignore time updates while prompt is visible") {node("Open App")?.text?.toString()!=timerText}
        tap("Not now")
        waitFor("Not now returns Home without ignoring the window") {
            automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true && store.repeatUsage(browserPackage).opens==6 && store.repeatShouldPause(browserPackage)
        }
        val today = java.time.LocalDate.now()
        check("Not now preserves the limit day while counting the attempt") {store.history.value.getValue(today).let { it.opens == 6 && it.withinLimits }}
        runOnMainSync { store.markBlockingDay(today.minusDays(2)) }
        val streakAction = "Open App, Break 2 day Streak"
        Thread.sleep(700); openBrowser()
        waitFor("seventh open prompts after declining with the current streak on the action") {
            node("10min: 7/5")!=null && node(streakAction)?.text?.toString()?.endsWith("Open App\nBreak 2 day Streak")==true
        }
        screenshot("repeat-streak-pause")
        shell("input keyevent KEYCODE_BACK")
        waitFor("repeat Back returns Home without ignoring") {automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true && store.repeatShouldPause(browserPackage)}
        check("Back preserves the streak while counting the attempt") {store.history.value.getValue(today).let { it.opens == 7 && it.withinLimits }}
        runOnMainSync { store.taskUnlock(browserPackage, true) }
        Thread.sleep(700); openBrowser()
        waitFor("eighth open offers Task unlock with the streak warning") {node("10min: 8/5")!=null && node(streakAction)!=null}
        tap(streakAction); waitFor("task starts with the streak intact") {node("Submit answer")!=null && store.history.value.getValue(today).withinLimits}
        answerTask(); tap("Not now")
        waitFor("abandoning the task preserves the streak and the next pause") {
            automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true && store.repeatShouldPause(browserPackage) &&
                store.history.value.getValue(today).let { it.opens == 8 && it.withinLimits }
        }
        runOnMainSync { store.taskUnlock(browserPackage, false) }
        val originalStart=store.repeatWindows.value.getValue(browserPackage).start
        val streakFont = shell("settings get system font_scale").trim()
        try {
            shell("wm size 864x1536"); shell("settings put system font_scale 1.3")
            home(); openBrowser()
            waitFor("compact ninth open still shows both actions and streak text") {
                node("10min: 9/5")!=null && node("Not now")!=null && node(streakAction)?.text?.toString()?.endsWith("Break 2 day Streak")==true
            }
            screenshot("repeat-streak-compact")
            tap(streakAction)
        } finally {shell("wm size reset"); shell("settings put system font_scale $streakFont")}
        waitFor("repeat approval ignores the rest of the active window") {node("Not now")==null && store.repeatWindows.value[browserPackage]?.ignored==true}
        check("opening anyway marks the day over limit without adding another open") {
            store.history.value.getValue(today).let { it.opens == 9 && it.limitExceeded }
        }
        check("ignore keeps original deadline, count and separate usage grants") {
            store.repeatWindows.value.getValue(browserPackage).start==originalStart && store.repeatUsage(browserPackage).opens==9 &&
                browserPackage !in store.unlockedPackages(SystemClock.elapsedRealtime())
        }
        home(); openBrowser()
        waitFor("tenth open is counted but no longer pauses in ignored window") {store.repeatUsage(browserPackage).opens==10 && node("Not now")==null}
        Thread.sleep(1000)
        check("ignored reopen remains uncovered") {node("Not now")==null}
        launch(); waitFor("own app ready to restart monitoring") {node("Chrome settings")!=null}
        runOnMainSync {targetContext.stopService(Intent(targetContext,AppPauseService::class.java))}
        waitFor("monitor stopped for same-boot recovery") {!AppPauseService.running.value}
        runOnMainSync {AppPauseService.reconcile(targetContext)}
        waitFor("monitor restarts with ignored bucket") {AppPauseService.running.value}
        home(); openBrowser()
        waitFor("ignored reentry survives monitoring restart without extending window") {
            store.repeatUsage(browserPackage).opens==11 && node("Not now")==null && store.repeatWindows.value.getValue(browserPackage).start==originalStart
        }
        launch(); waitFor("own app usable with repeat limit exceeded") {node("Chrome settings")!=null}
        runOnMainSync {store.saveAppSettings(browserPackage,BlockingMode.REPEAT_OPENS,10,10,1,10,true)}
        home(); openBrowser(); waitFor("fresh task bucket allows first open") {store.repeatUsage(browserPackage).opens==1 && node("Not now")==null}
        home(); openBrowser(); waitFor("repeat task decision") {node("Open App")!=null}
        tap("Open App"); waitFor("repeat task starts") {node("Submit answer")!=null}
        answerTask(); tap("Not now")
        waitFor("abandoning task never ignores repeat window") {automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true && store.repeatShouldPause(browserPackage)}
        Thread.sleep(700); openBrowser(); waitFor("repeat prompt after abandoned task") {node("Open App")!=null}
        tap("Open App"); waitFor("repeat task restarts") {node("Submit answer")!=null}
        val taskCount=store.repeatUsage(browserPackage).opens
        repeat(5) {answerTask()}
        waitFor("repeat task completion grants visit") {node("Not now")==null}
        check("repeat task completion ignores the current window without a second count or usage grant") {
            store.repeatUsage(browserPackage).opens==taskCount && store.repeatWindows.value[browserPackage]?.ignored==true && browserPackage !in store.unlockedPackages(SystemClock.elapsedRealtime())
        }
        launch(); waitFor("app ready to edit repeat rule") {node("Chrome settings")!=null}
        runOnMainSync {store.startBlockAll(1,emptySet())}
        home(); openBrowser()
        waitFor("Block all takes precedence over repeat pause") {node("Its all blocked")!=null && node("Remove Block")!=null}
        check("global blocking adds no repeat count") {store.repeatUsage(browserPackage).opens==taskCount}
        tap("Remove Block")
        waitFor("ending Block all restores ignored repeat window without another pause or count") {node("Open App")==null && node("Its all blocked")==null && store.repeatUsage(browserPackage).opens==taskCount}
        launch()
        waitFor("own app usable after global override") {node("Chrome settings")!=null}
        runOnMainSync {store.enable(false)}
        waitFor("repeat monitoring can stop") {!AppPauseService.running.value}
        home(); openBrowser(); Thread.sleep(1000)
        check("disabled monitoring adds no repeat count or prompt") {store.repeatUsage(browserPackage).opens==taskCount && node("Not now")==null}
        launch(); waitFor("own app ready to resume repeat monitoring") {node("Chrome settings")!=null}
        runOnMainSync {store.enable(true); AppPauseService.reconcile(targetContext)}
        waitFor("repeat monitoring resumes") {AppPauseService.running.value}
        runOnMainSync {store.saveAppSettings(browserPackage,BlockingMode.REPEAT_OPENS,10,10,1,1,false)}
        home(); openBrowser(); waitFor("one-minute bucket first open passes") {store.repeatUsage(browserPackage).opens==1 && node("Not now")==null}
        home(); openBrowser(); waitFor("one-minute second open pauses") {node("1min: 2/1")!=null}
        val start=store.repeatWindows.value.getValue(browserPackage).start
        val pauseFont=shell("settings get system font_scale").trim()
        try {
            shell("wm size 864x1536"); shell("settings put system font_scale 1.3")
            home(); openBrowser()
            waitFor("compact repeat pause keeps countdown and Open App reachable") {node("Open App")?.text?.toString()?.contains("–")==true && node("Not now")!=null}
            screenshot("repeat-ignore-compact")
        } finally {shell("wm size reset"); shell("settings put system font_scale $pauseFont")}
        home(); openBrowser(); waitFor("normal repeat pause after layout review") {node("Open App")!=null}
        tap("Open App")
        waitFor("short window ignored before actual expiry") {store.repeatWindows.value[browserPackage]?.ignored==true && node("Not now")==null}
        home(); openBrowser()
        waitFor("short ignored window allows a return") {node("Not now")==null && store.repeatUsage(browserPackage).opens>2}
        while(SystemClock.elapsedRealtime()<start+60_000) Thread.sleep(250)
        waitFor("actual elapsed expiry clears ignore and active count") {node("Not now")==null && store.repeatUsage(browserPackage).opens==0 && browserPackage !in store.repeatWindows.value}
        Thread.sleep(900)
        check("expiry does not count continuous foreground as another open") {store.repeatUsage(browserPackage).opens==0}
        home(); openBrowser(); waitFor("first open after expiry starts fresh") {store.repeatUsage(browserPackage).opens==1 && node("Not now")==null}
        home(); openBrowser(); waitFor("new window enforces the maximum again") {node("1min: 2/1")!=null && store.repeatShouldPause(browserPackage)}
        tap("Not now")
        launch(); waitFor("app ready for compact repeat sheet") {node("Chrome settings")!=null}
        tap("Chrome settings")
        val oldFont=shell("settings get system font_scale").trim()
        try {
            shell("wm size 864x1536"); shell("settings put system font_scale 1.3")
            waitFor("compact repeat sheet preserves saved mode",15_000) {node("Repeat opens wheel")!=null}
            screenshot("repeat-settings-compact")
            val save=Rect().also {node("Close sheet")?.getBoundsInScreen(it)}
            if(save.isEmpty || save.bottom>1536) swipe(430f,1300f,430f,500f)
            waitFor("compact repeat dismissal reachable") {node("Close sheet")!=null}
            screenshot("repeat-settings-compact-scrolled")
            shell("input keyevent KEYCODE_BACK")
        } finally {shell("wm size reset"); shell("settings put system font_scale $oldFont")}
        runOnMainSync {store.saveAppSettings(browserPackage,BlockingMode.USAGE_LIMITS,10,10,5,10,false)}
        home(); openBrowser()
        waitFor("switch back restores ordinary first-visit pause") {node("Not now")!=null && node("Today: ${store.usage(browserPackage).counter}")!=null}
        val old=store.usage(browserPackage).opens
        tap("Open App")
        waitFor("usage approval still records and grants timed window") {store.usage(browserPackage).opens==old+1 && browserPackage in store.unlockedPackages(SystemClock.elapsedRealtime())}
        home(); openBrowser(); Thread.sleep(1000)
        check("usage unlock still bypasses reopen with no duplicate approval") {node("Not now")==null && store.usage(browserPackage).opens==old+1}
    }
    private fun checkAppLists(immediate: Boolean) {
        val apps=installedApps(targetContext)
        val fixture=apps.take(6).map {it.packageName}.toSet()
        val oldFont=shell("settings get system font_scale").trim().ifEmpty {"1.0"}
        fun bounds(label: String)=Rect().also {node(label)?.getBoundsInScreen(it) ?: error("Missing $label")}
        fun edges(grid: String, anchor: String) {
            val original=bounds(anchor)
            for(bottom in listOf(true,false)) {
                val area=bounds(grid)
                // Repeated drags include continued dragging after the grid reaches either end.
                repeat(8) {
                    swipe(area.centerX().toFloat(),if(bottom) area.bottom-12f else area.top+12f,
                        area.centerX().toFloat(),if(bottom) area.top+12f else area.bottom-12f)
                }
                Thread.sleep(650)
                val positions=List(12) {bounds(anchor).also {Thread.sleep(75)}}
                check("$grid ${if(bottom) "bottom" else "top"} leaves window stationary") {
                    positions.all {kotlin.math.abs(it.top-original.top)<=2 && kotlin.math.abs(it.bottom-original.bottom)<=2}
                }
            }
        }
        try {
            runOnMainSync {
                store.stopBlockAll(); store.enable(false)
                store.selected.value.toList().forEach(store::select)
                fixture.forEach(store::select)
                store.saveExceptions(fixture)
                AppPauseService.reconcile(targetContext)
            }
            shell("wm size 864x1536")
            waitFor("compact chosen and available app grids",15_000) {node("Chosen apps")!=null && node("Available apps")!=null}
            Thread.sleep(600)
            edges("Chosen apps","Block all")
            edges("Available apps","Block all")
            screenshot("app-lists-regular-edges")
            tap("Block all")
            waitFor("exception grids ready for boundary drags") {node("Excluded apps")!=null && node("Start block all")!=null}
            Thread.sleep(600)
            edges("Excluded apps","Start block all")
            edges("Available apps","Start block all")
            screenshot("app-lists-exception-edges")
            shell("input keyevent KEYCODE_BACK")
            waitFor("closing picker does not start a block") {node("Start block all")==null && store.blockAllRemaining()==0L}
            if(immediate) {
                shell("wm size reset")
                waitFor("normal picker control returns",15_000) {node("Block all")!=null}
                tap("Block all")
                waitFor("exception Camera initially selected") {node("Remove exception Camera")!=null}
                val camera=apps.first {it.label=="Camera"}.packageName
                tap("Remove exception Camera")
                check("removing exception immediately persists without starting") {
                    camera !in BreathStore(targetContext).exceptions.value && store.blockAllRemaining()==0L
                }
                tap("Exclude Camera")
                check("adding exception immediately persists without starting") {
                    camera in BreathStore(targetContext).exceptions.value && store.blockAllRemaining()==0L
                }
                shell("input keyevent KEYCODE_BACK")
                tap("Block all")
                waitFor("saved exception restored after closing without Play") {node("Remove exception Camera")!=null}
                tap("Start block all")
                waitFor("Play starts countdown using the already-saved exceptions") {
                    store.blockAllRemaining()>0 && camera in store.exceptions.value && AppPauseService.running.value
                }
                tap("Block all")
                waitFor("active exception picker") {node("Done with block settings")!=null}
                val deadline=store.blockAll.value.deadline
                tap("Remove exception Camera")
                check("active exception removal persists and preserves deadline") {
                    camera !in BreathStore(targetContext).exceptions.value && store.blockAll.value.deadline==deadline
                }
                shell("input keyevent KEYCODE_BACK")
                check("Back keeps active exception edits") {camera !in store.exceptions.value && store.blockAll.value.deadline==deadline}
            }
        } finally {
            shell("wm size reset"); shell("settings put system font_scale $oldFont")
            runOnMainSync {
                store.stopBlockAll(); store.selected.value.toList().forEach(store::select)
                AppPauseService.reconcile(targetContext)
            }
        }
    }
    private fun checkBlockAllLayout() {
        val apps=installedApps(targetContext)
        val camera=apps.first {it.label=="Camera"}
        val fixture=apps.filter {it.packageName!=browserPackage}.take(13).map {it.packageName}.toSet()
        require(fixture.size==13)
        val oldFont=shell("settings get system font_scale").trim().ifEmpty {"1.0"}
        try {
            runOnMainSync {
                store.stopBlockAll(); store.enable(false)
                store.saveExceptions(fixture)
                AppPauseService.reconcile(targetContext)
            }
            launch()
            waitFor("Block all layout fixture returns to One Breath") {node("Block all")!=null}
            tap("Block all"); tap("60 minute block")
            waitFor("full-screen picker and overflowing exception grid") {node("Close block settings")!=null && node("Remove exception Camera")!=null}
            fun bounds(label: String)=Rect().also {node(label)!!.getBoundsInScreen(it)}
            val panel=bounds("Excluded apps")
            val tile=bounds("Remove exception Camera")
            check("picker uses the area above the former sheet") {bounds("Close block settings").top<64*targetContext.resources.displayMetrics.density}
            check("excluded box shows two rows and a partial third") {panel.height()>tile.height()*2 && panel.height()<tile.height()*3}
            check("available apps receive more height than excluded apps") {bounds("Available apps").height()>panel.height()}
            screenshot("fullscreen-exceptions-normal")
            val last=apps.last {it.packageName in fixture}
            swipe(panel.centerX().toFloat(),panel.bottom-16f,panel.centerX().toFloat(),panel.top+16f)
            waitFor("partial excluded grid scrolls to later apps") {node("Remove exception ${last.label}")!=null}
            swipe(panel.centerX().toFloat(),panel.top+16f,panel.centerX().toFloat(),panel.bottom-16f)
            waitFor("return to first excluded row") {node("Remove exception Camera")!=null}
            tap("Remove exception Camera")
            shell("settings put system font_scale 1.3"); shell("wm size 864x1536")
            waitFor("compact recreation preserves saved duration and exceptions",15_000) {
                node("Block all minutes wheel")?.stateDescription?.toString()=="60 minutes" && node("Exclude Camera")!=null
            }
            check("exception persists while timer remains unstarted") {camera.packageName !in BreathStore(targetContext).exceptions.value && store.blockAllRemaining()==0L}
            fun fullTile(label: String): Boolean {
                val tile=node(label) ?: return false
                val rect=Rect().also(tile::getBoundsInScreen)
                return rect.height()>=60*targetContext.resources.displayMetrics.density
            }
            waitFor("compact available tile fits without clipping") {fullTile("Exclude Camera")}
            screenshot("block-all-compact-picker")
            screenshot("fullscreen-exceptions-compact")
            fun editable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if(root==null) return null
                if(root.isEditable && root.isVisibleToUser) return root
                for(i in 0 until root.childCount) editable(root.getChild(i))?.let {return it}
                return null
            }
            var field=editable(automation.rootInActiveWindow) ?: error("No exception search field")
            val rect=Rect().also(field::getBoundsInScreen)
            shell("input tap ${rect.centerX()} ${rect.centerY()}")
            Thread.sleep(900)
            if(node("OK")!=null) tap("OK")
            field=editable(automation.rootInActiveWindow) ?: error("Search lost with keyboard")
            require(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"chrome")
            }))
            // The emulator IME can show a delayed font-change onboarding banner after recreation.
            // Dismiss that system-owned banner so it does not obscure the app's layout evidence.
            val serviceInfo=automation.serviceInfo
            serviceInfo.flags=serviceInfo.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo=serviceInfo
            val keyboardPackages=targetContext.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .inputMethodList.map {it.packageName}.toSet()
            fun dismissKeyboardNotice(root: AccessibilityNodeInfo?): Boolean {
                if(root==null) return false
                if(root.text?.toString()=="OK") {
                    var action: AccessibilityNodeInfo?=root
                    while(action!=null && !action.isClickable) action=action.parent
                    return action?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true
                }
                for(i in 0 until root.childCount) if(dismissKeyboardNotice(root.getChild(i))) return true
                return false
            }
            waitFor("compact keyboard search keeps icon and name reachable") {
                automation.windows.forEach { window ->
                    val root=window.root
                    if(root?.packageName?.toString() in keyboardPackages) dismissKeyboardNotice(root)
                }
                fullTile("Exclude Chrome") && node("Chrome")!=null && node("Start block all")!=null
            }
            screenshot("block-all-compact-search")
            screenshot("fullscreen-exceptions-keyboard")
            shell("input keyevent KEYCODE_BACK")
            Thread.sleep(400)
            shell("input keyevent KEYCODE_BACK")
            waitFor("Back keeps duration and saved exceptions") {node("Block all minutes wheel")==null && store.blockAllRemaining()==0L && camera.packageName !in store.exceptions.value}
            shell("wm size reset"); shell("settings put system font_scale $oldFont")
            waitFor("normal controls return after compact layout check",15_000) {node("Block all")!=null}
        } finally {
            shell("wm size reset"); shell("settings put system font_scale $oldFont")
        }
    }
    private fun checkBlockAll() {
        val apps=installedApps(targetContext)
        val camera=apps.first {it.label=="Camera"}
        val calendar=apps.first {it.label=="Calendar"}
        val isolated=object : android.content.ContextWrapper(targetContext) {
            override fun getSharedPreferences(name: String,mode: Int)=super.getSharedPreferences("block_all_checks",mode)
        }
        val prefs=isolated.getSharedPreferences("one_breath",0)
        try {
            prefs.edit().clear().commit()
            val fresh=BreathStore(isolated)
            fresh.enable(false); fresh.seedExceptions(apps)
            check("useful installed apps suggested without selecting regular apps") {
                camera.packageName in fresh.exceptions.value && calendar.packageName in fresh.exceptions.value &&
                    browserPackage !in fresh.exceptions.value && fresh.selected.value.isEmpty()
            }
            fresh.saveExceptions(emptySet()); fresh.seedExceptions(apps)
            check("removed suggestions never reappear even after store recreation") {
                fresh.exceptions.value.isEmpty() && BreathStore(isolated).also {it.seedExceptions(apps)}.exceptions.value.isEmpty()
            }
            fresh.startBlockAll(2,setOf(camera.packageName))
            val restored=BreathStore(isolated)
            check("global block restores without enabling regular toggle or selections") {
                restored.blockAllRemaining() in 110_000L..120_000L && restored.monitoringNeeded() &&
                    !restored.enabled.value && restored.selected.value.isEmpty() && restored.exceptions.value==setOf(camera.packageName)
            }
            val deadline=restored.blockAll.value.deadline
            restored.saveExceptions(setOf(calendar.packageName))
            check("editing exceptions preserves running deadline") {BreathStore(isolated).blockAll.value.deadline==deadline}
            restored.markBlockingDay()
            check("block all alone adds no limit-history days or opens") {
                restored.history.value.values.none {it.blockingTracked || it.opens>0} && restored.dailyOpens.value.counts.isEmpty()
            }
            prefs.edit().putInt("block_all_boot",-100).commit()
            val rebooted=BreathStore(isolated)
            check("boot mismatch clears active global block") {rebooted.blockAllRemaining()==0L && !rebooted.monitoringNeeded()}
            rebooted.expireBlockAll()
            check("stale deadline deleted while preferences survive") {
                !prefs.contains("block_all_deadline") && rebooted.blockAllMinutes==2 && rebooted.exceptions.value==setOf(calendar.packageName)
            }
        } finally {prefs.edit().clear().commit()}
        runOnMainSync {
            store.stopBlockAll(); store.enable(false)
            store.selected.value.toList().forEach(store::select)
            store.saveExceptions(apps.filter {suggestBlockAllException(it.packageName,it.label)}.map {it.packageName}.toSet())
            AppPauseService.reconcile(targetContext)
        }
        // Earlier regression fixtures restore AppOps through the shell while this activity is
        // already resumed. Reenter as a user would so its permission setup state refreshes.
        shell("input keyevent KEYCODE_HOME")
        waitFor("Home before refreshing permission setup state") {
            automation.rootInActiveWindow?.packageName?.toString()?.let {it!=targetContext.packageName}==true
        }
        launch()
        waitFor("global control next to regular off toggle") {node("Block all")!=null && node("Blocking off")!=null}
        fun bounds(label: String)=Rect().also {node(label)!!.getBoundsInScreen(it)}
        check("Block all sits to the left of regular toggle") {bounds("Block all").right<=bounds("Blocking off").left}
        screenshot("block-all-row")
        tap("Block all")
        waitFor("global minute wheel and searchable exception grid") {
            node("Block all minutes wheel")!=null && node("Excluded apps")!=null && node("Remove exception Camera")!=null
        }
        check("exception tiles have no daily counters or app settings") {node("Today: 0/10")==null && node("Camera settings")==null}
        tap("Remove exception Camera")
        waitFor("tap exception removes it to the add grid") {node("Exclude Camera")!=null && node("Remove exception Camera")==null}
        check("exception edits persist immediately") {camera.packageName !in BreathStore(targetContext).exceptions.value}
        shell("input keyevent KEYCODE_BACK")
        waitFor("Back keeps exceptions without starting block") {node("Start block all")==null && camera.packageName !in store.exceptions.value && store.blockAllRemaining()==0L}
        tap("Block all")
        tap("Exclude Camera")
        check("adding exception persists before Play") {camera.packageName in BreathStore(targetContext).exceptions.value}
        tap("15 minute block")
        waitFor("preset centers global minute wheel") {node("Block all minutes wheel")?.stateDescription?.toString()=="15 minutes"}
        fun search(text: String) {
            fun editable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if(root==null) return null
                if(root.isVisibleToUser && root.isEditable) return root
                for(i in 0 until root.childCount) editable(root.getChild(i))?.let {return it}
                return null
            }
            val args=Bundle().apply {putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)}
            require(editable(automation.rootInActiveWindow)?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)==true)
        }
        search("chrome")
        waitFor("exception search filters available apps") {node("Exclude Chrome")!=null && node("Exclude Gmail")==null}
        tap("Exclude Chrome")
        waitFor("search adds Chrome to excluded grid") {node("Remove exception Chrome")!=null && node("Exclude Chrome")==null}
        tap("Remove exception Chrome")
        waitFor("excluded Chrome tap removes it without settings") {node("Exclude Chrome")!=null && node("Chrome settings")==null}
        search("")
        screenshot("block-all-picker")
        tap("Start block all")
        waitFor("global block runs with no regular apps and regular toggle off") {
            store.blockAllRemaining() in 880_000L..900_000L && AppPauseService.running.value && !store.enabled.value && store.selected.value.isEmpty()
        }
        val opens=store.usage(browserPackage).opens
        openBrowser()
        waitFor("nonselected Chrome receives global overlay") {node("Its all blocked")!=null && node("Keep Blocking")!=null && node("Remove Block")!=null}
        check("global overlay has no Open App or counters") {node("Open App")==null && node("Not now")==null && node("Today: 0/10")==null}
        screenshot("block-all-pause")
        tap("Keep Blocking")
        waitFor("Keep Blocking returns Home and retains countdown") {
            node("Keep Blocking")==null && store.blockAllRemaining()>0 && automation.rootInActiveWindow?.packageName?.toString()!=browserPackage
        }
        openBrowser(); waitFor("returning app gets global block again") {node("Keep Blocking")!=null}
        shell("input keyevent KEYCODE_BACK")
        waitFor("Back keeps global block and returns Home") {node("Keep Blocking")==null && store.blockAllRemaining()>0}
        val component=targetContext.packageManager.getLaunchIntentForPackage(camera.packageName)!!.component!!.flattenToString()
        shell("am start -n $component")
        waitFor("default Camera exception opens without global prompt") {node("Keep Blocking")==null && automation.rootInActiveWindow?.packageName?.toString()==camera.packageName}
        launch(); waitFor("One Breath stays usable during global block") {node("Block all")!=null && node("Keep Blocking")==null}
        tap("Block all")
        waitFor("active block offers exception edit and remove") {node("Done with block settings")!=null && node("Remove Block")!=null}
        val deadline=store.blockAll.value.deadline
        tap("Remove exception Camera")
        check("active exception removal saves before Done") {camera.packageName !in BreathStore(targetContext).exceptions.value && store.blockAll.value.deadline==deadline}
        tap("Done with block settings")
        waitFor("closing active settings keeps deadline and removed Camera") {camera.packageName !in store.exceptions.value && store.blockAll.value.deadline==deadline && node("Done with block settings")==null}
        shell("am start -n $component")
        waitFor("removed exception now receives global prompt") {node("Keep Blocking")!=null}
        tap("Remove Block")
        waitFor("Remove Block clears countdown and stops global-only monitor") {store.blockAllRemaining()==0L && !AppPauseService.running.value && node("Keep Blocking")==null}
        check("global visits never increment counters") {store.usage(browserPackage).opens==opens}

        // Exercise a real one-minute deadline while checking regular rules, lock and permission loss.
        launch(); waitFor("return to block controls") {node("Block all")!=null}
        runOnMainSync {
            store.select(browserPackage); store.enable(true); store.taskUnlock(browserPackage,true)
            store.unlock(browserPackage,SystemClock.elapsedRealtime())
            store.startBlockAll(1,emptySet()); AppPauseService.reconcile(targetContext)
        }
        val expires=store.blockAll.value.deadline
        openBrowser(); waitFor("global block overrides existing unlock and Task unlock") {node("Keep Blocking")!=null && node("Open App")==null && node("Submit answer")==null}
        shell("input keyevent KEYCODE_SLEEP")
        Thread.sleep(1300)
        check("screen off clears global prompt with no monitoring wake lock") {
            !shell("dumpsys power").lineSequence().any {it.contains("PARTIAL_WAKE_LOCK") && it.contains("onebreath",ignoreCase=true)}
        }
        shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard")
        shell("input keyevent KEYCODE_HOME")
        waitFor("awake Home before global-block reentry") {
            targetContext.getSystemService(PowerManager::class.java).isInteractive &&
                !targetContext.getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
                automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true
        }
        automation.waitForIdle(500,5000)
        openBrowser(); waitFor("wake and reentry still block before deadline") {node("Keep Blocking")!=null}
        launch(); waitFor("own app remains reachable with selected rules") {node("Block all")!=null}
        runOnMainSync {store.saveExceptions(setOf(browserPackage))}
        openBrowser(); Thread.sleep(1200)
        check("exception bypasses even a regular selected task app") {node("Keep Blocking")==null && node("Open App")==null}
        launch(); waitFor("own app before permission check") {node("Block all")!=null}
        shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW ignore")
        waitFor("global permission revocation stops monitor") {!AppPauseService.running.value}
        check("permission loss does not extend saved deadline") {store.blockAll.value.deadline==expires}
        shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
        runOnMainSync {AppPauseService.reconcile(targetContext); store.saveExceptions(emptySet())}
        waitFor("global monitoring restarts with permission restored") {AppPauseService.running.value}
        openBrowser(); waitFor("restored global block covers app") {node("Keep Blocking")!=null}
        // Expiry must re-evaluate the foreground app even with no new resume event.
        waitFor("real elapsed deadline removes overlay and restores existing regular unlock",65_000) {
            SystemClock.elapsedRealtime()>=expires && store.blockAllRemaining()==0L && node("Keep Blocking")==null && node("Open App")==null
        }
        check("expiry leaves regular monitor on and adds no approval") {AppPauseService.running.value && store.usage(browserPackage).opens==opens}
        launch(); waitFor("controls return after expiry") {node("Block all")!=null}
        runOnMainSync {store.startBlockAll(1,emptySet()); AppPauseService.reconcile(targetContext)}
        openBrowser(); waitFor("next global block starts normally") {node("Keep Blocking")!=null}
        runOnMainSync {targetContext.startService(Intent(targetContext,AppPauseService::class.java).setAction(AppPauseService.STOP))}
        waitFor("Android Stop ends global and regular blocking") {!AppPauseService.running.value && !store.enabled.value && store.blockAllRemaining()==0L && node("Keep Blocking")==null}
        runOnMainSync {
            store.taskUnlock(browserPackage,false)
            store.selected.value.toList().forEach(store::select)
        }
    }
    private fun checkRotationAndBackground() {
        sendStatus(0,Bundle().apply {putString("stream",QueueChecks(this@BreathChecks).run())})
        // Exercise every imported FLAC through the platform decoder, including duration and progress.
        ChimeSound.entries.filter {it.key.endsWith("_a") || it.key.endsWith("_b")}.forEach { sound ->
            val resource = targetContext.resources.getIdentifier(sound.key,"raw",targetContext.packageName)
            val media = android.media.MediaPlayer.create(targetContext,resource) ?: error("Cannot decode ${sound.key}")
            try {
                check("${sound.label} has a valid duration") {media.duration in 1500..32500}
                media.start()
                waitFor("${sound.label} decodes and advances") {media.currentPosition>0}
            } finally {media.release()}
        }
        // Real timer dispatch consumes each event independently; completion wins over interval.
        runOnMainSync {
            store.chimes(ChimeEvent.entries.associateWith {ChimeCue(listOf(ChimeSound.WOOD,ChimeSound.ROSEWOOD))})
            store.duration(1); store.intervalSeconds(5)
            MeditationService.command(targetContext,MeditationService.START)
        }
        waitFor("service dispatches start selection") {store.preferences.getString("last_sound:start",null)=="wood"}
        runOnMainSync {store.session(TimerSession(durationMs=4000,intervalMs=1000).start(SystemClock.elapsedRealtime())); MeditationService.command(targetContext,MeditationService.RESUME)}
        waitFor("service rotates interval events") {store.preferences.getString("last_sound:interval",null)=="wood_a"}
        waitFor("completion dispatches independent end selection") {store.timer.value.status==TimerStatus.FINISHED && store.preferences.getString("last_sound:end",null)=="wood"}
        runOnMainSync {MeditationService.command(targetContext,MeditationService.START)}
        waitFor("second session uses next start sound") {store.preferences.getString("last_sound:start",null)=="wood_a"}
        runOnMainSync {MeditationService.command(targetContext,MeditationService.STOP)}
        tap("Settings"); tap("Background settings")
        waitFor("background setup has system settings shortcut") {node("App settings")!=null}
        screenshot("background-settings")
        shell("input keyevent KEYCODE_BACK"); shell("input keyevent KEYCODE_BACK")
        shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
        shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
        runOnMainSync {if(browserPackage !in store.selected.value) store.select(browserPackage); store.enable(true); AppPauseService.reconcile(targetContext)}
        waitFor("monitor running") {AppPauseService.running.value}
        shell("input keyevent KEYCODE_HOME")
        openBrowser()
        waitFor("closed UI still intercepts browser") {node("Not now")!=null}
        tap("Not now")
        runOnMainSync {targetContext.stopService(Intent(targetContext,AppPauseService::class.java))}
        waitFor("monitor stopped for receiver recovery") {!AppPauseService.running.value}
        runOnMainSync {MonitoringReceiver().onReceive(targetContext,Intent(Intent.ACTION_MY_PACKAGE_REPLACED))}
        waitFor("update receiver recovers enabled monitor") {AppPauseService.running.value}
        openBrowser(); waitFor("recovered monitor intercepts") {node("Not now")!=null}; tap("Not now")
        runOnMainSync {store.enable(false)}
        waitFor("master Off stops monitoring") {!AppPauseService.running.value}
        runOnMainSync {MonitoringReceiver().onReceive(targetContext,Intent(Intent.ACTION_BOOT_COMPLETED))}
        Thread.sleep(500)
        check("boot receiver respects Off") {!AppPauseService.running.value}
    }
    private fun checkChimeOptions() {
        val queues=QueueChecks(this)
        sendStatus(0,Bundle().apply {putString("stream",queues.run())})
        sendStatus(0,Bundle().apply {putString("stream",queues.runPlayback())})
        val defaults=ChimeEvent.entries.associateWith(::defaultCue)
        val additions=listOf(ChimeSound.TEMPLE,ChimeSound.SINGING_BOWL,ChimeSound.SHIMMER)
        fun cueTap(label: String)=tap(label)
        val audio=targetContext.getSystemService(AudioManager::class.java)
        fun vibrationRecords()=shell("dumpsys vibrator_manager").lineSequence()
            .filter {it.contains("usage: ALARM") && it.contains("dev.kalle.onebreath")}.toList()
        // Distinct event vibrations and a long interval replaced by the short end cue.
        val before=vibrationRecords().toSet()
        runOnMainSync {
            store.chimes(mapOf(ChimeEvent.START to ChimeCue(ChimeSound.OFF,ChimeVibration.SINGLE),
                ChimeEvent.INTERVAL to ChimeCue(ChimeSound.GONG,ChimeVibration.DOUBLE),
                ChimeEvent.END to ChimeCue(ChimeSound.WOOD,ChimeVibration.TRIPLE)))
            MeditationService.command(targetContext,MeditationService.START)
        }
        waitFor("start supports vibration without sound") {vibrationRecords().any {it !in before} && !audio.isChimePlaying()}
        runOnMainSync {
            store.session(TimerSession(durationMs=2400,intervalMs=1000).start(SystemClock.elapsedRealtime()))
            MeditationService.command(targetContext,MeditationService.RESUME)
        }
        waitFor("selected gong rings at actual interval") {store.timer.value.lastChime>=1 && audio.isChimePlaying()}
        runOnMainSync {MeditationService.command(targetContext,MeditationService.RESUME)}
        Thread.sleep(300)
        check("UI reconnection does not truncate interval gong") {audio.isChimePlaying()}
        waitFor("end replaces overlapping interval") {store.timer.value.status==TimerStatus.FINISHED}
        waitFor("end sound plays") {audio.isChimePlaying()}
        waitFor("short end cue finishes instead of lingering gong",5000) {!audio.isChimePlaying()}
        // Android can publish the finished vibration record after audio cleanup.
        waitFor("start interval end deliver distinct vibration waveforms") {
            val records=vibrationRecords().filter {it !in before}.joinToString("\n")
            records.contains("220") && records.contains("160") && records.contains("110")
        }
        check("completion releases wake lock with custom cues") {
            !shell("dumpsys power").lineSequence().any {it.contains("PARTIAL_WAKE_LOCK") && it.contains("1Breath:meditation")}
        }
        fun finishWithGong() {
            runOnMainSync {
                store.chimes(defaults + (ChimeEvent.END to ChimeCue(ChimeSound.GONG)))
                store.session(TimerSession(durationMs=800).start(SystemClock.elapsedRealtime()))
                MeditationService.command(targetContext,MeditationService.RESUME)
            }
            waitFor("long end gong starts") {store.timer.value.status==TimerStatus.FINISHED && audio.isChimePlaying()}
        }
        finishWithGong()
        Thread.sleep(17_000)
        check("gong end continues past its former sixteen-second duration") {audio.isChimePlaying()}
        waitFor("long gong finishes and cleans up",31000) {!audio.isChimePlaying() && !shell("dumpsys activity services dev.kalle.onebreath").contains(".MeditationService")}
        additions.forEach { sound ->
            runOnMainSync {
                store.chimes(defaults + (ChimeEvent.END to ChimeCue(sound)))
                store.session(TimerSession(durationMs=800).start(SystemClock.elapsedRealtime()))
                MeditationService.command(targetContext,MeditationService.RESUME)
            }
            waitFor("${sound.label} end starts") {store.timer.value.status==TimerStatus.FINISHED && audio.isChimePlaying()}
            Thread.sleep(18_000)
            check("${sound.label} tail still playing with timer wake lock released") {
                audio.isChimePlaying() && !shell("dumpsys power").lineSequence().any {
                    it.contains("PARTIAL_WAKE_LOCK") && it.contains("1Breath:meditation")
                }
            }
            waitFor("${sound.label} natural completion cleans up service",18000) {
                !audio.isChimePlaying() && !shell("dumpsys activity services dev.kalle.onebreath").contains(".MeditationService")
            }
        }
        finishWithGong()
        cueTap("Start meditation")
        waitFor("new meditation replaces end gong") {store.timer.value.status==TimerStatus.RUNNING}
        Thread.sleep(33_500)
        check("cancelled long-gong cleanup cannot stop new session") {store.timer.value.status==TimerStatus.RUNNING}
        cueTap("Pause meditation")
        waitFor("pause cancels all cue playback") {store.timer.value.status==TimerStatus.PAUSED && !audio.isChimePlaying()}
        runOnMainSync {
            store.chimes(defaults.mapValues {ChimeCue(ChimeSound.OFF)})
            store.session(TimerSession(durationMs=600).start(SystemClock.elapsedRealtime()))
            MeditationService.command(targetContext,MeditationService.RESUME)
        }
        waitFor("silent end still completes and stops service") {
            store.timer.value.status==TimerStatus.FINISHED && !audio.isChimePlaying() &&
                !shell("dumpsys activity services dev.kalle.onebreath").contains(".MeditationService")
        }
        runOnMainSync {
            store.chimes(defaults)
            MeditationService.command(targetContext,MeditationService.STOP)
        }
        waitFor("ready after chime checks") {store.timer.value.status==TimerStatus.IDLE}
    }
    private fun checkTaskUnlock() {
        runOnMainSync {store.taskUnlock(browserPackage,true)}
        openBrowser()
        waitFor("task-enabled pause still starts with decision") {node("Open App")!=null && node("Submit answer")==null}
        tap("Open App")
        waitFor("Open App starts task") {node("Submit answer")!=null}
        check("starting task grants no open or window") {store.usage(browserPackage).opens==3 && browserPackage !in store.unlockedPackages(SystemClock.elapsedRealtime())}
        screenshot("task-unlock")
        tap("Submit answer")
        check("empty submission does not advance") {node("0 of 5 correct in a row")!=null}
        repeat(4) {answerTask()}
        check("four answers do not unlock") {node("4 of 5 correct in a row")!=null && store.usage(browserPackage).opens==3}
        tap("0"); tap("Submit answer")
        check("wrong answer resets progress") {node("0 of 5 correct in a row, Try again")!=null && store.usage(browserPackage).opens==3}
        screenshot("task-unlock-retry")
        repeat(4) {answerTask()}
        check("needs five new answers after error") {node("4 of 5 correct in a row")!=null && browserPackage !in store.unlockedPackages(SystemClock.elapsedRealtime())}
        answerTask()
        waitFor("fifth answer opens app") {node("Not now")==null && store.usage(browserPackage).opens==4}
        check("task completion persists single count and unlock") {BreathStore(targetContext).usage(browserPackage).opens==4 && browserPackage in BreathStore(targetContext).unlockedPackages(SystemClock.elapsedRealtime())}
        shell("input keyevent KEYCODE_HOME"); Thread.sleep(650); openBrowser(); Thread.sleep(800)
        check("task not repeated inside unlock window") {node("Submit answer")==null && node("Not now")==null && store.usage(browserPackage).opens==4}
        expireBrowserUnlock()
        shell("input keyevent KEYCODE_HOME"); Thread.sleep(650); openBrowser()
        waitFor("task app asks again after window") {node("Open App")!=null}
        tap("Open App"); answerTask()
        tap("Not now")
        waitFor("task Not now returns Home") {node("Not now")==null && automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true}
        check("abandoned task grants no count or unlock") {store.usage(browserPackage).opens==4 && browserPackage !in store.unlockedPackages(SystemClock.elapsedRealtime())}
        openBrowser(); waitFor("pause after abandoned task") {node("Open App")!=null}; tap("Open App")
        check("new task starts from zero") {node("0 of 5 correct in a row")!=null}
        tap("1"); tap("2"); tap("Delete digit")
        check("task keypad deletes digits") {node("Answer: 1")?.text?.toString()=="1"}
        shell("input keyevent KEYCODE_BACK")
        waitFor("task Back returns Home") {node("Not now")==null && automation.rootInActiveWindow?.packageName?.toString()?.contains("launcher")==true}
        check("task Back counts nothing") {store.usage(browserPackage).opens==4}
        openBrowser(); waitFor("task pause before screen off") {node("Open App")!=null}; tap("Open App"); answerTask()
        shell("input keyevent KEYCODE_SLEEP"); Thread.sleep(1000)
        check("screen off removes unfinished task") {!shell("dumpsys window windows").contains("One Breath pause") && store.usage(browserPackage).opens==4}
        shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard")
        launch(); waitFor("own app usable after task screen off") {node("Block")!=null}
        shell("input keyevent KEYCODE_HOME"); Thread.sleep(650); openBrowser()
        waitFor("task pause before master off") {node("Open App")!=null}; tap("Open App")
        runOnMainSync {store.enable(false)}
        waitFor("master off removes task") {node("Submit answer")==null && !AppPauseService.running.value}
        launch(); runOnMainSync {store.taskUnlock(browserPackage,false); store.enable(true); AppPauseService.reconcile(targetContext)}
        waitFor("monitor resumes after task tests") {AppPauseService.running.value}
        shell("input keyevent KEYCODE_HOME"); Thread.sleep(700)
    }
    private fun answerTask() {
        fun find(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if(root==null) return null
            if(root.contentDescription?.toString()?.startsWith("Question: ")==true) return root
            for(i in 0 until root.childCount) find(root.getChild(i))?.let {return it}
            return null
        }
        val prompt=find(automation.rootInActiveWindow)?.text?.toString() ?: error("No task question")
        val parts=prompt.split(" ")
        val left=parts[0].toInt(); val right=parts[2].toInt()
        val answer=if(parts[1]=="×") left*right else left/right
        answer.toString().forEach {tap(it.toString())}
        tap("Submit answer")
    }
    private fun expireBrowserUnlock() {
        // Move this app's grant start back, without changing the clock or waiting twenty minutes.
        runOnMainSync {store.unlock(browserPackage,SystemClock.elapsedRealtime()-180*60_000L)}
    }
    private fun checkDailyPersistence() {
        val isolated=object : android.content.ContextWrapper(targetContext) {
            override fun getSharedPreferences(name: String,mode: Int)=super.getSharedPreferences("allowance_checks",mode)
        }
        val prefs=isolated.getSharedPreferences("one_breath",0)
        try {
            prefs.edit().clear().putInt("minutes",5).putInt("interval",1).commit()
            check("legacy minute interval migrates to seconds") {BreathStore(isolated).intervalSeconds.value==60}
            prefs.edit().putInt("interval",4).commit()
            check("new second setting wins over legacy key") {BreathStore(isolated).intervalSeconds.value==60}
            prefs.edit().clear().putInt("interval",0).commit()
            check("legacy Off remains Off") {BreathStore(isolated).intervalSeconds.value==0}
            prefs.edit().clear().commit()
            val defaults=BreathStore(isolated)
            defaults.duration(5)
            check("fresh default scales to one minute in a five-minute session") {defaults.intervalSeconds.value==60}
            prefs.edit().clear().putStringSet("selected",setOf(browserPackage)).putInt("allowance:$browserPackage",4)
                .putString("open_day","1900-01-01").putInt("opens:$browserPackage",22).putInt("opens:another.app",7).commit()
            val fresh=BreathStore(isolated)
            check("date rollover clears all persisted old totals") {fresh.dailyOpens.value.counts.isEmpty() && prefs.all.keys.none {it.startsWith("opens:")}}
            check("date rollover preserves allowances and selection") {fresh.usage(browserPackage)==AppDailyUsage(0,4) && browserPackage in fresh.selected.value}
            fresh.recordOpen(browserPackage)
            check("first open after date rollover persists as one") {BreathStore(isolated).usage(browserPackage)==AppDailyUsage(1,4)}
            fresh.select(browserPackage); fresh.select(browserPackage)
            check("removing and re-adding preserves today's count") {fresh.usage(browserPackage)==AppDailyUsage(1,4)}
            fresh.select(browserPackage); fresh.recordOpen(browserPackage)
            check("unselected apps cannot add counts") {fresh.usage(browserPackage).opens==1}
            check("exceeded day is retained after raising allowance") {
                fresh.select(browserPackage); fresh.allowance(browserPackage,1); fresh.recordOpen(browserPackage)
                fresh.allowance(browserPackage,10)
                fresh.history.value[java.time.LocalDate.now()]?.limitExceeded==true
            }
            prefs.edit().clear().commit()
            val timed=BreathStore(isolated)
            val today = java.time.LocalDate.now()
            timed.enable(true)
            timed.select(browserPackage)
            timed.markBlockingDay(today)
            timed.saveUsageTotals(mapOf(today to 0L))
            val now=SystemClock.elapsedRealtime()
            timed.session(TimerSession(durationMs=5000).start(now))
            timed.session(timed.timer.value.tick(now+1500).session,persist=false)
            repeat(4) { timed.markBlockingDay(today) }
            timed.saveUsageTotals(mapOf(today to -1L, today.plusDays(1) to 500L))
            timed.saveUsageTotals(emptyMap())
            check("unchanged monitoring and usage refreshes leave timer progress pending") {
                prefs.getLong("remaining", -1) == 5000L && timed.history.value.values.sumOf { it.meditationMs } == 1500L
            }
            timed.markBlockingDay(today.minusDays(2))
            check("new monitoring dates checkpoint pending meditation time alongside history") {
                val saved = BreathStore(isolated)
                saved.timer.value.remainingMs == 3500L && saved.history.value.values.sumOf { it.meditationMs } == 1500L &&
                    (0L..2L).all { saved.history.value[today.minusDays(it)]?.blockingTracked == true }
            }
            timed.session(timed.timer.value.tick(now+1750).session,persist=false)
            timed.saveUsageTotals(mapOf(today to 1234L))
            val restored=BreathStore(isolated)
            check("changed usage total checkpoints the timer even on a previously dirty date") {
                restored.timer.value.remainingMs == 3250L && restored.history.value[today]?.appUsageMs == 1234L
            }
            restored.session(restored.timer.value.pause(now+2000))
            check("history and timer checkpoints restore without double counting") {restored.history.value.values.sumOf {it.meditationMs}==2000L}
            restored.session(restored.timer.value,persist=true)
            check("paused time adds no meditation time") {restored.history.value.values.sumOf {it.meditationMs}==2000L}
            restored.session(restored.timer.value.start(now+4000))
            restored.session(restored.timer.value.tick(now+7000).session)
            restored.session(restored.timer.value)
            check("completed session is counted exactly once and excludes pause") {
                val records=BreathStore(isolated).history.value.values
                records.sumOf {it.sessions}==1 && records.sumOf {it.meditationMs}==5000L
            }
        } finally {prefs.edit().clear().commit()}
    }
    private fun checkChosenGrid() {
        val apps=installedApps(targetContext)
        val extra=apps.filter {it.packageName!=browserPackage}.take(12)
        require(extra.size==12) {"Emulator needs thirteen launchable apps for grid checks"}
        fun add(from: Int,until: Int)=runOnMainSync {extra.subList(from,until).forEach {store.select(it.packageName)}}
        fun chosen()=apps.filter {it.packageName in store.selected.value}
        fun tile(app: InstalledApp)=node("${app.label} settings")
        fun bounds(label: String)=Rect().also {node(label)!!.getBoundsInScreen(it)}
        add(0,3)
        waitFor("four chosen apps visible in one row") {chosen().all {tile(it)!=null}}
        val panel=bounds("Chosen apps")
        val row=chosen().map {bounds("${it.label} settings")}
        check("four compact tiles fit fully across chosen box") {
            row.all {it.top==row.first().top && it.left>=panel.left && it.right<=panel.right && it.height()<=100*targetContext.resources.displayMetrics.density}
        }
        screenshot("chosen-grid-one-row")
        add(3,7)
        waitFor("chosen box grows to two rows") {tile(chosen().last())!=null && bounds("Chosen apps").height()>panel.height()*1.5f}
        screenshot("chosen-grid-two-rows")
        add(7,11)
        waitFor("chosen box grows to three rows") {chosen().all {tile(it)!=null} && bounds("Chosen apps").height()>panel.height()*2.5f}
        screenshot("chosen-grid-three-rows")
        val threeRows=bounds("Chosen apps")
        add(11,12)
        waitFor("thirteenth chosen app keeps box capped at three rows") {
            bounds("Chosen apps").height()==threeRows.height() &&
                (tile(chosen().last())==null || bounds("${chosen().last().label} settings").height()<row.first().height())
        }
        swipe(threeRows.centerX().toFloat(),threeRows.bottom-30f,threeRows.centerX().toFloat(),threeRows.top+30f)
        waitFor("chosen box scrolls vertically to additional apps") {
            tile(chosen().last())!=null && bounds("${chosen().last().label} settings").height()>=row.first().height()
        }
        screenshot("chosen-grid-scrolled")
        runOnMainSync {extra.forEach {if(it.packageName in store.selected.value) store.select(it.packageName)}}
        waitFor("chosen box shrinks after removing extra selections") {store.selected.value==setOf(browserPackage) && node("Chrome settings")!=null && bounds("Chosen apps").height()==panel.height()}
        val available=bounds("Available apps")
        swipe(available.centerX().toFloat(),available.top+40f,available.centerX().toFloat(),available.bottom-40f)
        waitFor("restore add-grid position after overflow fixture") {node("Add Calendar")!=null && node("Add Camera")!=null}
    }
    private fun checkHiddenNotification(name: String,title: String) {
        shell("cmd statusbar expand-notifications")
        waitFor("$name notification shade open") {automation.rootInActiveWindow?.packageName?.toString()=="com.android.systemui"}
        Thread.sleep(1000)
        check("$name notification absent from drawer") {node(title)==null && node("One Breath")==null}
        screenshot("notifications-$name")
        shell("cmd statusbar collapse")
        waitFor("$name returns to app") {node("Block")!=null}
    }
    private fun checkSystemBars(mode: String) {
        val bitmap=automation.takeScreenshot() ?: error("No screenshot")
        val expected=android.graphics.Color.rgb(16,23,24)
        check("$mode status background matches pause") {bitmap.getPixel(bitmap.width/3,8)==expected}
        check("$mode navigation background uses pause palette") {
            // The 0.2 grass intentionally extends behind the navigation area.
            val color=bitmap.getPixel(bitmap.width/3,bitmap.height-8)
            val r=android.graphics.Color.red(color); val g=android.graphics.Color.green(color); val b=android.graphics.Color.blue(color)
            color==expected || (r in 16..51 && g in 23..71 && b in 22..63 && g>=b && b>=r)
        }
        fun lightPixels(top: Int,bottom: Int): Int {
            var count=0
            for(y in top until bottom) for(x in 0 until bitmap.width) {
                val color=bitmap.getPixel(x,y)
                if(android.graphics.Color.red(color)>180 && android.graphics.Color.green(color)>180 && android.graphics.Color.blue(color)>180) count++
            }
            return count
        }
        check("$mode status icons remain light") {lightPixels(0,70)>100}
        check("$mode navigation controls remain light") {lightPixels(bitmap.height-150,bitmap.height)>(if(mode=="three-button") 1000 else 100)}
        bitmap.recycle()
    }
    private fun screenshot(name: String) {
        Thread.sleep(400)
        automation.takeScreenshot()?.let {bitmap ->
            java.io.File(targetContext.getExternalFilesDir(null),"$name.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        }
    }
    private fun openBrowser() {
        val component=targetContext.packageManager.getLaunchIntentForPackage(browserPackage)!!.component!!.flattenToString()
        require(!shell("am start -n $component").contains("Error")) {"Could not launch test browser"}
    }
    private fun shell(command: String): String = automation.executeShellCommand(command).use {
        FileInputStream(it.fileDescriptor).bufferedReader().use {reader->reader.readText()}
    }
    private fun node(label: String): AccessibilityNodeInfo? {
        // Compose can leave removed lazy-grid nodes in UiAutomation's cache after a tab/layout change.
        if(Build.VERSION.SDK_INT>=33) automation.clearCache()
        fun find(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if(root==null) return null
            val description=root.contentDescription?.toString()
            if(root.isVisibleToUser && (description==label || (description.isNullOrEmpty() && root.text?.toString()==label))) return root
            for(i in 0 until root.childCount) find(root.getChild(i))?.let {return it}
            return null
        }
        return find(automation.rootInActiveWindow)
    }
    private fun tap(label: String) {
        val until=SystemClock.elapsedRealtime()+5000
        while(SystemClock.elapsedRealtime()<until) {
            var current=node(label)
            while(current!=null && !current.isClickable) current=current.parent
            if(current?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true) {Thread.sleep(250); return}
            // A Compose layout update can detach nodes between lookup and action.
            Thread.sleep(100)
        }
        error("Cannot click control: $label")
    }
    private fun setProgress(label: String,value: Float) {
        val args=Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value)}
        val until=SystemClock.elapsedRealtime()+5000
        while(SystemClock.elapsedRealtime()<until) {
            if(node(label)?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,args)==true) return
            Thread.sleep(100)
        }
        val target=node(label)
        error("Cannot adjust $label: enabled=${target?.isEnabled}, range=${target?.rangeInfo}, actions=${target?.actionList}")
    }
    private fun swipe(x: Float,y: Float,endX: Float,endY: Float) {
        val down=SystemClock.uptimeMillis()
        for(i in 0..12) {
            val action=if(i==0) MotionEvent.ACTION_DOWN else if(i==12) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x+(endX-x)*i/12,y+(endY-y)*i/12,0)
            event.source=InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event,true); event.recycle(); Thread.sleep(30)
        }
    }
    private fun waitFor(name: String,timeout: Long=8000,condition: ()->Boolean) {
        val until=SystemClock.elapsedRealtime()+timeout
        while(SystemClock.elapsedRealtime()<until) {
            if(condition()) {check(name) {true}; return}; Thread.sleep(150)
        }
        error("Timed out: $name")
    }
    private fun check(name: String,condition: ()->Boolean) {
        require(condition()) {name}; passed++
        sendStatus(0,Bundle().apply {putString("stream","PASS $name\n")})
    }
}

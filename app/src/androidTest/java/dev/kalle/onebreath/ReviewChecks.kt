package dev.kalle.onebreath

import android.app.Instrumentation
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileInputStream
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Run only on a disposable emulator: modifies its local fixture, never a phone. */
class ReviewChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var passed = 0
    private var activity: Activity? = null
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun check(name: String, condition: () -> Boolean) {
        require(condition()) {name}; passed++
        runner.sendStatus(0, Bundle().apply {putString("stream", "PASS $name\n")})
    }
    private fun waitFor(name: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 25000
        while(SystemClock.elapsedRealtime() < end) { if(condition()) return; Thread.sleep(150) }
        error("Timed out: $name; Blocking semantic chain: ${stateTrace("Blocking")}")
    }
    private fun find(root: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if(root == null) return null
        if(root.isVisibleToUser && predicate(root)) return root
        for(i in 0 until root.childCount) find(root.getChild(i), predicate)?.let { return it }
        return null
    }
    private fun node(label: String): AccessibilityNodeInfo? {
        ui.clearCache()
        return find(ui.rootInActiveWindow) { it.contentDescription?.toString() == label ||
            (it.contentDescription.isNullOrEmpty() && it.text?.toString() == label) }
    }
    private fun tap(label: String) {
        waitFor(label) { node(label) != null }
        var item = node(label)
        while(item != null && !item.isClickable) item = item.parent
        require(item?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {"Cannot tap $label"}
        Thread.sleep(450)
    }
    private fun state(label: String): String? {
        var item = node(label)
        while (item != null) {
            item.stateDescription?.toString()?.let { return it }
            item = item.parent
        }
        return null
    }
    private fun stateTrace(label: String): String {
        var item = node(label)
        val values = mutableListOf<String>()
        while(item != null) {
            values += "[text=${item.text}; description=${item.contentDescription}; state=${item.stateDescription}; clickable=${item.isClickable}; checkable=${item.isCheckable}]"
            item = item.parent
        }
        return values.joinToString(" -> ")
    }
    private fun keyboardVisible(): Boolean {
        var visible = false
        main { visible = activity?.window?.decorView?.let {ViewCompat.getRootWindowInsets(it)?.isVisible(WindowInsetsCompat.Type.ime())} == true }
        return visible
    }
    private fun screenshot(name: String) {
        Thread.sleep(500)
        val bitmap = ui.takeScreenshot() ?: error("No screenshot")
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)}
        bitmap.recycle()
    }
    private fun back() {shell("input keyevent KEYCODE_BACK"); Thread.sleep(450)}
    private fun launch() {
        activity = runner.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("main navigation") {node("Meditate") != null}
    }
    fun run(): String {
        shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
        shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
        val queues = mapOf(ChimeEvent.START to ChimeCue(ChimeSound.OFF),
            ChimeEvent.INTERVAL to ChimeCue(listOf(ChimeStep(ChimeSound.WOOD), ChimeStep(ChimeSound.WOOD),
                ChimeStep(ChimeSound.WOOD), ChimeStep(vibration = ChimeVibration.WAVE))),
            ChimeEvent.END to ChimeCue(ChimeSound.GONG, ChimeVibration.DOUBLE))
        var identity = ""
        main {
            store.enable(false); store.stopBlockAll(); store.session(TimerSession())
            store.presets.value.toList().forEach {store.removePreset(it.id)}
            store.duration(10); store.intervalSeconds(60); store.chimes(queues)
            val before = store.currentConfiguration()
            check("legacy/current settings need no preset") {decodePresets(null).isEmpty() && store.currentConfiguration() == before}
            check("blank preset rejected") {!store.saveCurrentPreset(" ") && store.presets.value.isEmpty()}
            check("save current succeeds") {store.saveCurrentPreset("Morning")}
            identity = store.presets.value.single().id
            check("versioned storage preserves mixed duplicates and silent section") {
                decodePresets(encodePresets(store.presets.value)) == store.presets.value
            }
            val restored = BreathStore(context)
            check("preset and edit identity survive store recreation") {restored.presets.value == store.presets.value && restored.editingPreset.value == identity}
            val history = store.history.value
            store.duration(20); store.chimes(ChimeEvent.entries.associateWith(::defaultCue))
            check("ordinary edits leave saved snapshot unchanged") {store.presets.value.single().configuration == before}
            store.session(TimerSession().start(SystemClock.elapsedRealtime()))
            val running = store.timer.value
            check("load cannot replace running session") {!store.loadPreset(identity) && store.timer.value == running}
            store.session(running.pause(SystemClock.elapsedRealtime()))
            val paused = store.timer.value
            check("load cannot replace paused session") {!store.loadPreset(identity) && store.timer.value == paused}
            store.session(TimerSession())
            check("load restores complete setup without starting") {store.loadPreset(identity) && store.currentConfiguration() == before && store.timer.value.status == TimerStatus.IDLE}
            check("load restarts cue rotation at first occurrence") {store.nextChime(ChimeEvent.INTERVAL) == ChimeCue(ChimeSound.WOOD)}
            check("load never adds a completed session") {store.history.value.values.sumOf {it.sessions} == history.values.sumOf {it.sessions}}
            check("bad storage entry leaves good preset intact") {
                val encoded = encodePresets(store.presets.value).replace("\"presets\":[", "\"presets\":[{},")
                decodePresets(encoded) == store.presets.value
            }
            var failure: ServiceFailure? = null
            check("service refusal exposes typed recovery cause") {
                !tryForegroundServiceStart("Review fixture", {failure = it}) {throw SecurityException("Fixture")} && failure == ServiceFailure.PERMISSION_REFUSED
            }
        }
        launch()
        tap("Meditate")
        check("ordinary Play remains available without choosing a preset") {node("Start meditation") != null}
        tap("Meditation presets")
        waitFor("saved preset row") {node("Load Morning to edit") != null}
        screenshot("review-presets")
        tap("Load Morning to edit")
        waitFor("load returns to ordinary editor") {node("Start meditation") != null}
        tap("20 minutes")
        check("ordinary duration edit does not overwrite preset") {store.duration.value == 20 && store.presets.value.single().configuration.minutes == 10}
        tap("Meditation presets")
        tap("Save changes to Morning")
        check("explicit save back updates only snapshot") {store.presets.value.single().configuration.minutes == 20 && store.timer.value.status == TimerStatus.IDLE}
        tap("Save current as preset")
        waitFor("preset name field") {
            ui.clearCache()
            find(ui.rootInActiveWindow) { it.isEditable } != null
        }
        val field = find(ui.rootInActiveWindow) {it.isEditable} ?: error("Name field")
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        waitFor("preset keyboard visible") {keyboardVisible()}
        val longName = "Evening practice with soft chimes and a quiet ending"
        ui.clearCache()
        val focusedField = find(ui.rootInActiveWindow) {it.isEditable} ?: error("Focused name field")
        require(focusedField.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, longName)}))
        Thread.sleep(350)
        var save = node("Save current as preset") ?: error("Save preset")
        while(!save.isClickable) save = save.parent ?: error("Save action")
        val saveBounds = Rect().also {save.getBoundsInScreen(it)}
        var keyboardTop = 0
        main {activity?.window?.decorView?.let {keyboardTop = it.height - (ViewCompat.getRootWindowInsets(it)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0)}}
        check("preset save stays above the visible keyboard") {saveBounds.bottom <= keyboardTop && saveBounds.height() > 0}
        screenshot("review-preset-keyboard")
        tap("Save current as preset")
        check("save current as creates independent preset") {store.presets.value.size == 2}
        waitFor("preset keyboard closed after save") {!keyboardVisible()}
        waitFor("long preset visible") {node("Load $longName to edit") != null}
        screenshot("review-preset-long-name")
        tap("Delete preset $longName")
        check("delete preserves current settings") {store.presets.value.size == 1 && store.duration.value == 20}
        back()
        tap("History")
        tap("Month"); tap("Previous period"); tap("App time graph")
        val chart = node("Daily app time chart") ?: error("Chart")
        require(chart.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 12f)}))
        Thread.sleep(250)
        val selectedDay = node("Daily app time chart")?.stateDescription?.toString()
        check("selected day has an accessible readout") {!selectedDay.isNullOrEmpty()}
        tap("Meditate"); tap("History")
        check("tab return restores metric period and selected day") {node("Daily app time chart")?.stateDescription?.toString() == selectedDay}
        screenshot("review-history-context")
        tap("Block")
        val apps = installedApps(context).take(3)
        check("fixture has apps") {apps.size == 3}
        main {
            store.selected.value.toList().forEach {store.select(it)}
            apps.forEach {store.select(it.packageName)}
            store.linkApp(apps[1].packageName, apps[2].packageName)
            store.allowance(apps[0].packageName,1)
            store.recordOpen(apps[1].packageName); store.recordOpen(apps[1].packageName)
        }
        Thread.sleep(500)
        tap("${apps[0].label} settings"); tap("Link apps")
        check("link picker exposes adopted source rule") {find(ui.rootInActiveWindow) {it.contentDescription?.startsWith("Linked apps adopt this rule:") == true} != null}
        check("joining another group exposes group size") {node("+2") != null}
        val prospective=store.links.value.link(apps[0].packageName,apps[1].packageName).usage(apps[0].packageName,store.dailyOpens.value,1).counter
        check("prospective over-limit count is visible before adoption") {node(prospective) != null}
        screenshot("review-link-scope")
        tap("Link ${apps[1].label}")
        check("group join still adopts rule immediately") {store.linkedMembers(apps[0].packageName).size == 3}
        back(); back()
        main {store.enable(true)}
        waitFor("blocking running") {AppPauseService.running.value}
        waitFor("running state rendered") {state("Blocking") == "Enabled, running"}
        check("blocking distinguishes enabled and running") {state("Blocking") == "Enabled, running"}
        screenshot("review-blocking")
        main {context.stopService(Intent(context, AppPauseService::class.java))}
        waitFor("enabled monitor stopped") {!AppPauseService.running.value && state("Blocking stopped") == "Enabled, not running"}
        check("stopped monitor retains enabled choice and reports not running") {store.enabled.value && state("Blocking stopped") == "Enabled, not running"}
        screenshot("review-blocking-stopped")
        tap("Blocking status")
        waitFor("focused blocking recovery") {node("Retry") != null}
        screenshot("review-blocking-recovery")
        tap("Retry")
        waitFor("explicit monitoring retry") {AppPauseService.running.value && state("Blocking") == "Enabled, running"}
        check("focused Retry resumes saved monitoring") {store.enabled.value && store.selected.value.size == 3}
        tap("Blocking")
        waitFor("blocking off") {!AppPauseService.running.value}
        check("blocking switch still turns off without clearing apps") {!store.enabled.value && store.selected.value.size == 3}
        tap("History"); tap("Week"); tap("Limits graph")
        if(node("Today")!=null) tap("Today")
        check("today's known outcome is announced by the chart") {node("Daily limits chart")?.stateDescription?.toString()?.endsWith("Over limit") == true}
        screenshot("review-history-today")
        return "$passed One Breath review workflow checks passed\n"
    }
}

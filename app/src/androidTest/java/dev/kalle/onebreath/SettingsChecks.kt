package dev.kalle.onebreath

import android.app.Instrumentation
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.FileInputStream

/** Real touch-boundary and persistence regressions on a disposable emulator. */
class SettingsChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var passed = 0
    private val density get() = context.resources.displayMetrics.density
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun check(name: String, condition: () -> Boolean) {
        require(condition()) { name }; passed++
        runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun waitFor(name: String, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 15000
        while (SystemClock.elapsedRealtime() < until) {
            if (condition()) return
            Thread.sleep(150)
        }
        error("Timed out: $name")
    }
    private fun checkVisible(name: String, label: String) {
        waitFor(name) { node(label) != null }
        check(name) { node(label) != null }
    }
    private fun find(root: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.isVisibleToUser && predicate(root)) return root
        for (i in 0 until root.childCount) find(root.getChild(i), predicate)?.let { return it }
        return null
    }
    private fun node(label: String): AccessibilityNodeInfo? {
        ui.clearCache()
        return find(ui.rootInActiveWindow) { it.contentDescription?.toString() == label ||
            (it.contentDescription.isNullOrEmpty() && it.text?.toString() == label) }
    }
    private fun bounds(label: String) = Rect().also { (node(label) ?: error(label)).getBoundsInScreen(it) }
    private fun tap(label: String) {
        waitFor(label) { node(label) != null }
        val until=SystemClock.elapsedRealtime()+5000
        while(SystemClock.elapsedRealtime()<until) {
            var item=node(label)
            while(item!=null && !item.isClickable) item=item.parent
            if(item?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true) {Thread.sleep(350); return}
            Thread.sleep(100)
        }
        error("Cannot tap $label")
    }
    private fun seek(label: String) {
        for (forward in listOf(true, false)) repeat(35) {
            if (node(label) != null) return
            find(ui.rootInActiveWindow) { it.isScrollable }?.performAction(
                if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            Thread.sleep(100)
        }
        error("Missing $label")
    }
    private fun choose(label: String) { seek(label); tap(label) }
    private fun touch(x: Float, y: Float, endY: Float) {
        val down = SystemClock.uptimeMillis()
        for (i in 0..16) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(),
                if (i == 0) MotionEvent.ACTION_DOWN else if (i == 16) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE,
                x, y + (endY - y) * i / 16, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            ui.injectInputEvent(event, true); event.recycle(); Thread.sleep(25)
        }
        Thread.sleep(400)
    }
    private fun back() { shell("input keyevent KEYCODE_BACK"); Thread.sleep(500) }
    private fun screenshot(name: String) {
        Thread.sleep(400)
        val bitmap = ui.takeScreenshot() ?: error("No screenshot")
        java.io.File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }
    private fun wheel(label: String, value: Int) {
        fun target() = find(node(label)) { it.text?.toString() == value.toString() }
        waitFor("$value in $label") { target() != null }
        var item = requireNotNull(target())
        while (!item.isClickable) item = item.parent ?: error("No wheel action")
        require(item.performAction(AccessibilityNodeInfo.ACTION_CLICK)); Thread.sleep(500)
    }
    fun run(): String {
        main {
            store.enable(false); store.stopBlockAll()
            MeditationService.command(context, MeditationService.STOP)
            AppPauseService.reconcile(context)
            store.chimes(ChimeEvent.entries.associateWith(::defaultCue)); store.chimeEvent(ChimeEvent.START)
            store.duration(10); store.intervalSeconds(120)
            store.reminders.value.toList().forEach { store.removeReminder(it.id) }
            val app=installedApps(context).first { it.label=="Chrome" }
            store.saveAppSettings(app.packageName,BlockingMode.USAGE_LIMITS,10,10,5,10,false)
        }
        shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000")
        waitFor("app ready") { node("Settings") != null }
        tap("Meditate"); tap("Meditation duration 10:00"); tap("5 minute preset")
        check("duration preset applies immediately with fitting interval") { store.duration.value == 5 && store.intervalSeconds.value == 60 }
        val slider = node("Interval chime slider") ?: error("slider")
        require(slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
            Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 5f) }))
        Thread.sleep(400)
        back()
        check("Back retains duration and interval") { BreathStore(context).duration.value == 5 && store.intervalSeconds.value == 75 }
        tap("Block")
        val app = installedApps(context).first { it.label == "Chrome" }
        main { if (app.packageName !in store.selected.value) store.select(app.packageName) }
        tap("Chrome settings"); tap("Repeat opens"); tap("4 opens per 60 minutes")
        check("per-app mode and both wheel values apply immediately") { store.mode(app.packageName) == BlockingMode.REPEAT_OPENS && store.repeatMax(app.packageName) == 4 && store.repeatMinutes(app.packageName) == 60 }
        choose("Task unlock")
        check("task setting applies immediately") { store.taskUnlock.value[app.packageName] == true }
        screenshot("settings-app-normal")
        back()
        tap("Chrome settings"); tap("Usage limits"); tap("5 opens per day, 1 minutes")
        back()
        check("per-app settings retain both independent pairs on Back") {
            val restored = BreathStore(context)
            restored.mode(app.packageName) == BlockingMode.USAGE_LIMITS && restored.usage(app.packageName).allowed == 5 &&
                restored.unlockMinutes.value[app.packageName] == 1 && restored.repeatMax(app.packageName) == 4 && restored.repeatMinutes(app.packageName) == 60
        }
        tap("Settings")
        tap("How it works"); back()
        checkVisible("Back from help returns to Settings", "Preview Block")
        tap("Background settings"); tap("Back to settings")
        tap("Preview Block"); waitFor("preview ready") { node("Not now") != null }; back()
        checkVisible("preview returns to Settings", "Reminders")
        if (!context.hasUsageAccess() || !android.provider.Settings.canDrawOverlays(context)) {
            tap("Blocking")
            waitFor("access from settings") { node("Back to settings") != null }
            back()
            waitFor("access returns to Settings") { node("Reminders") != null }
            check("Back from access leaves Blocking off") { !BreathStore(context).enabled.value && node("Reminders") != null }
        }
        tap("Reminders"); tap("Add reminder")
        check("Add creates a saved reminder") { store.reminders.value.size == 1 }
        wheel("Reminder days wheel", 1); wheel("Reminder hours wheel", 21)
        check("reminder wheels save while editor stays open") { BreathStore(context).reminders.value.single().let { it.days == 1 && it.hour == 21 } && node("Reminder days wheel") != null }
        tap("Back to reminders")
        checkVisible("reminder editor Back retains changes", "21:00")
        tap("Edit reminder, 1 day, Every day, 21:00"); wheel("Reminder minutes wheel", 1)
        back()
        checkVisible("system Back from editor shows saved time", "21:01")
        tap("Edit reminder, 1 day, Every day, 21:01")
        tap("About reminders"); back()
        checkVisible("help returns to the editor", "Reminder minutes wheel")
        back()
        if (!ReminderNotifications.allowed(context)) {
            tap("Enable notifications"); back()
            checkVisible("permission setup returns to the list", "21:01")
        }
        back()
        checkVisible("reminders return to Settings", "Preview Block")
        back()
        check("Back through Settings retains reminder edits") { BreathStore(context).reminders.value.single().minute == 1 }
        waitFor("Block all available after dismissal") {node("Block all")!=null}
        tap("Block all")
        wheel("Block all minutes wheel", store.blockAllMinutes + 1)
        val minutes = store.blockAllMinutes
        back()
        check("Block all duration saves without starting a block") { BreathStore(context).blockAllMinutes == minutes && store.blockAllRemaining() == 0L }
        return "$passed Android immediate-settings checks passed\n"
    }
}

package dev.kalle.onebreath

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileInputStream
import org.json.JSONObject

internal fun BreathStore.expectedMenuTitle(): String {
    presets.value.firstOrNull { it.id == editingPreset.value }?.let { return it.displayName }
    val guide = GuidedMeditations.find(guidedAudioId.value) ?: return "Custom"
    return "${guide.title} · ${GuidedVoice.selected(currentConfiguration()).label}, Custom"
}

/** Disposable emulator fixture; never run against personal app data. */
class PresetMenuChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var passed = 0
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun waitFor(label: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 25_000
        while(SystemClock.elapsedRealtime() < end) { if(condition()) return; Thread.sleep(150) }
        error("Timed out: $label; ${store.timer.value}")
    }
    private fun check(label: String, condition: () -> Boolean) {
        require(condition()) { label }; passed++
        runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $label\n") })
    }
    private fun find(root: AccessibilityNodeInfo?, text: String): AccessibilityNodeInfo? {
        if(root == null) return null
        if(root.isVisibleToUser && (root.text?.toString() == text || root.contentDescription?.toString() == text)) return root
        repeat(root.childCount) { find(root.getChild(it), text)?.let { node -> return node } }
        return null
    }
    private fun node(text: String): AccessibilityNodeInfo? { ui.clearCache(); return find(ui.rootInActiveWindow, text) }
    private fun tap(text: String) {
        waitFor(text) { node(text) != null }
        var target = node(text)
        while(target != null && !target.isClickable) target = target.parent
        require(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Cannot tap $text" }
        Thread.sleep(350)
    }
    private fun menu() {
        val name = store.expectedMenuTitle()
        tap("Meditation presets, $name")
    }
    private fun text(value: String) {
        fun editable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if(root == null) return null
            if(root.isEditable && root.isFocused) return root
            repeat(root.childCount) { editable(root.getChild(it))?.let { return it } }
            return null
        }
        var target = node("Meditation name") ?: error("Name editor missing")
        while(target.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT } && target.parent != null) target = target.parent
        if(target.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }) target = editable(ui.rootInActiveWindow) ?: error("Focused name missing")
        require(target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
        Thread.sleep(200)
    }
    private fun screenshot(name: String) {
        Thread.sleep(1000)
        val bitmap = ui.takeScreenshot() ?: error("Screenshot unavailable")
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private fun completionCount() = store.history.value.values.sumOf { it.sessions }
    fun runKeyboard(): String {
        require(Build.HARDWARE in setOf("ranchu", "goldfish"))
        shell("settings put secure show_ime_with_hard_keyboard 1")
        shell("wm size 864x1536"); shell("wm density 384"); shell("settings put system font_scale 1.3")
        Thread.sleep(1000)
        main { store.renamePreset("default-timer", "Basic"); store.loadPreset("default-timer") }
        val setups = store.presets.value.associate { it.id to (it.configuration to it.current) }
        runner.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        tap("Meditate"); menu()
        waitFor("dropdown rendered") { node("Load preset Basic") != null }
        Thread.sleep(2500); screenshot("preset-menu-compact-stable")
        tap("Rename preset Basic")
        waitFor("soft keyboard") { shell("dumpsys input_method").contains("mInputShown=true") }
        Thread.sleep(2500); screenshot("preset-menu-compact-keyboard-stable")
        check("compact soft keyboard is actually visible") { shell("dumpsys input_method").contains("mInputShown=true") }
        text("Basic renamed on keyboard")
        // Tap outside the popup after editing: commit without any snapshot save.
        tap("Load preset Breath"); Thread.sleep(500)
        check("outside name field keeps rename with keyboard") { store.presets.value.first { it.id == "default-timer" }.name == "Basic renamed on keyboard" }
        check("compact naming leaves complete configurations untouched") { store.presets.value.all { setups[it.id] == (it.configuration to it.current) } }
        main { store.renamePreset("default-timer", "Basic"); store.loadPreset("guided-meditation") }
        check("relaunch selection keeps guided recording identity") { store.currentConfiguration().guidedAudioId == GuidedMeditations.defaultBreath.id }
        main { store.duration(10); store.intervalSeconds(60) }
        check("stale timer controls cannot change guided type") { store.currentConfiguration().guidedAudioId == GuidedMeditations.defaultBreath.id && store.intervalSeconds.value == 0 }
        shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0")
        Thread.sleep(1200)
        menu(); waitFor("normal dropdown") { node("Load preset Breath") != null }
        Thread.sleep(2500); screenshot("preset-menu-normal-stable")
        tap("Rename preset Breath")
        waitFor("normal keyboard") { shell("dumpsys input_method").contains("mInputShown=true") }
        Thread.sleep(2500); screenshot("preset-menu-normal-keyboard-stable")
        check("normal soft keyboard is visible while renaming starter") { node("Meditation name") != null && node("Delete preset Breath") != null }
        shell("input keyevent KEYCODE_BACK"); shell("input keyevent KEYCODE_BACK")
        check("normal naming and display changes preserve all configurations") { store.presets.value.all { setups[it.id] == (it.configuration to it.current) } }
        return "$passed actual keyboard checks passed"
    }
    fun run(): String {
        require(Build.HARDWARE in setOf("ranchu", "goldfish"))
        runner.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        tap("Meditate")
        check("default is selected without setup") { store.editingPreset.value == "default-timer" }
        menu(); screenshot("preset-menu-normal")
        tap("Rename preset Default"); text("Basic")
        // Click another row: name commits, row selects, no snapshot save or extra confirmation.
        tap("Load preset Breath")
        check("outside field commits name independently") { store.presets.value.first { it.id == "default-timer" }.name == "Basic" }
        menu(); tap("Load preset Basic")
        main { store.duration(15); store.intervalSeconds(60) }
        val saved = store.presets.value.first { it.id == "default-timer" }.configuration
        check("edits detach and survive restart without changing saved preset") {
            val restored = BreathStore(context)
            restored.duration.value == 15 && restored.editingPreset.value == null &&
                restored.presets.value.first { it.id == "default-timer" }.configuration == saved
        }
        menu(); tap("Save as new preset")
        text("Discard"); tap("Cancel")
        check("cancel keeps only the draft") { store.presets.value.size == 6 && store.duration.value == 15 }
        menu(); tap("Save as new preset")
        text("Evening"); screenshot("save-as-name"); tap("Save")
        val copy = store.editingPreset.value!!
        check("new snapshot selected") { store.presets.value.last().name == "Evening" && store.presets.value.last().configuration.minutes == 15 }
        main { store.duration(20) }
        menu(); tap("Load preset Basic")
        check("original loads the saved ten minutes") { store.duration.value == 10 }
        menu(); tap("Load preset Evening")
        check("reloading a row discards later edits") { store.duration.value == 15 }
        menu()
        tap("Rename preset Evening"); text("Evening quiet practice with a long meditation name")
        screenshot("preset-menu-keyboard")
        tap("Delete preset Evening")
        waitFor("visible confirmation") { node("Delete") != null }
        check("delete requires confirmation") { store.presets.value.any { it.id == copy } && node("Delete") != null }
        tap("Keep")
        check("keep preserves preset") { store.presets.value.any { it.id == copy } }
        // Commit using another row, then reopen naming with the new label.
        tap("Load preset Breath")
        menu(); tap("Rename preset Evening quiet practice with a long meditation name")
        tap("Delete preset Evening quiet practice with a long meditation name"); screenshot("preset-menu-delete")
        tap("Delete")
        check("confirmed deletion removes only copy") { store.presets.value.none { it.id == copy } && store.presets.value.count { it.isStarter } == 6 }
        tap("Undo deletion of Evening quiet practice with a long meditation name")
        check("undo restores the saved setup") { store.presets.value.first { it.id == copy }.let { it.current.minutes == 15 && it.configuration.minutes == 15 } }
        tap("Rename preset Basic")
        check("starter can rename and exposes delete in dropdown") { node("Meditation name") != null && node("Delete preset Basic") != null }
        main { store.removePreset("default-timer") }
        check("store permits starter deletion") { store.presets.value.none { it.id == "default-timer" } }
        main { store.undoPresetDeletion() }
        tap("Load preset Basic")
        val completions = completionCount()
        main { MeditationService.command(context, MeditationService.START) }
        waitFor("timer running") { store.timer.value.status == TimerStatus.RUNNING }
        Thread.sleep(500)
        menu(); tap("Load preset Breath")
        check("running timer switches directly to ready guided setup") { store.guidedAudioId.value == GuidedMeditations.defaultBreath.id && store.timer.value.status == TimerStatus.IDLE }
        check("switch records elapsed time without completion") { completionCount() == completions && store.history.value.values.sumOf { it.meditationMs } > 0 }
        main { store.guidedPauseSeconds(20) }
        menu(); tap("Save as new preset"); text("Short pauses"); tap("Save")
        val guidedCopy = store.presets.value.first { it.id == store.editingPreset.value }
        check("guided duplicate preserves recording and pause") { GuidedMeditations.isBreath(guidedCopy.current.guidedAudioId) && guidedCopy.current.guidedPauseSeconds == 20 }
        main { MeditationService.command(context, MeditationService.START) }
        waitFor("guided running") { store.timer.value.status == TimerStatus.RUNNING }
        menu(); tap("Load preset Body Scan")
        check("preparing or playing guided session switches without playback") { store.guidedAudioId.value == GuidedMeditations.defaultBodyScan.id && store.timer.value.status == TimerStatus.IDLE }
        Thread.sleep(1500)
        check("old guided callbacks cannot restart replacement") { store.timer.value.status == TimerStatus.IDLE && completionCount() == completions }
        main { store.session(store.readySession().copy(status = TimerStatus.PAUSED)) }
        menu(); tap("Load preset Basic")
        check("paused switch returns to ready") { store.timer.value.status == TimerStatus.IDLE && store.duration.value == 10 }
        // Simulate an already queued Play carrying an old selection revision.
        main { context.startService(Intent(context, MeditationService::class.java).setAction(MeditationService.START).putExtra("preset_revision", store.presetRevision - 1)) }
        Thread.sleep(600)
        check("stale queued Play cannot start selected preset") { store.timer.value.status == TimerStatus.IDLE }
        val encoded = encodePresets(store.presets.value)
        check("schema eight roundtrip preserves snapshots") { decodePresets(encoded) == store.presets.value }
        val old = JSONObject(encoded).put("version", 6)
        val array = old.getJSONArray("presets")
        repeat(array.length()) { array.getJSONObject(it).remove("current") }
        check("legacy snapshots start with equal working version") { decodePresets(old.toString()).all { it.current == it.configuration } }
        val damaged = JSONObject(encoded).put("version",7)
        damaged.getJSONArray("presets").getJSONObject(0).put("current", JSONObject().put("minutes", "bad"))
        check("corrupt working copy recovers saved setup and neighbours") { decodePresets(damaged.toString()).let { it.size == store.presets.value.size && it.first().current == it.first().configuration } }
        shell("wm size 864x1536"); shell("wm density 384"); shell("settings put system font_scale 1.3"); Thread.sleep(1000)
        menu(); screenshot("preset-menu-compact")
        tap("Rename preset Basic"); screenshot("preset-menu-compact-keyboard")
        check("compact keyboard keeps inline editor reachable") { node("Meditation name") != null }
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(200)
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(200)
        shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0")
        return "$passed preset menu and lifecycle checks passed"
    }
}

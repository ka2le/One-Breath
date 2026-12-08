package dev.kalle.onebreath

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileInputStream

/** Own disposable emulator only: exercises the real settings surfaces and durable library. */
class PresetTypeChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var passed = 0
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun waitFor(label: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 20_000
        while(SystemClock.elapsedRealtime() < end) { if(condition()) return; Thread.sleep(150) }
        error("Timed out: $label")
    }
    private fun check(label: String, condition: () -> Boolean) {
        waitFor(label, condition); passed++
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
        Thread.sleep(400)
    }
    private fun menu() {
        val name = store.presets.value.firstOrNull { it.id == store.editingPreset.value }?.name ?: "NEW MEDITATION"
        tap("Meditation presets, $name")
    }
    private fun back() { shell("input keyevent KEYCODE_BACK"); Thread.sleep(500) }
    private fun openTime() = tap("Meditation duration ${timeLabel(store.currentConfiguration().durationMs)}")
    private fun screenshot(name: String) {
        Thread.sleep(2500)
        val bitmap = ui.takeScreenshot() ?: error("Screenshot unavailable")
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private fun text(value: String) {
        val root = node("Meditation name") ?: error("Missing name editor")
        fun editable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }) return node
            repeat(node.childCount) { editable(node.getChild(it))?.let { return it } }
            return null
        }
        val field = editable(root) ?: ui.rootInActiveWindow?.let(::editable) ?: error("No editable field")
        require(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
        Thread.sleep(200)
    }
    fun run(): String {
        require(Build.HARDWARE in setOf("ranchu", "goldfish"))
        runner.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        tap("Meditate")
        val saved = store.presets.value.first { it.id == "default-timer" }.configuration
        openTime()
        check("type is available on starter timer; config has no delete") {
            node("Meditation type, Chimes") != null && node("Delete preset Default") == null
        }
        screenshot("preset-types-chimes")
        tap("Chime settings")
        check("popup chime control opens complete cue editor") { node("Start") != null && node("Interval") != null && node("End") != null }
        tap("Close settings sheet")
        waitFor("return to time popup") { node("Meditation type, Chimes") != null }
        check("closing chimes returns to same timer settings") { node("Rename preset Default") != null }
        tap("Meditation type, Chimes"); screenshot("preset-types-choices"); tap("Choose type Guided Breath")
        check("starter ID changes to guided without changing saved baseline") {
            store.editingPreset.value == "default-timer" && GuidedMeditations.isBreath(store.guidedAudioId.value) &&
                store.presets.value.first { it.id == "default-timer" }.configuration == saved && store.timer.value.status == TimerStatus.IDLE
        }
        check("guided type swaps wheel and voice in same popup") { node("Guided pause seconds wheel") != null && node("Voice for Default, Glen") != null }
        tap("Voice for Default, Glen"); tap("Choose voice Henry Mixed")
        check("voice is a current setting independent of starter identity") { store.mixItUp.value && GuidedVoice.selected(store.currentConfiguration()) == GuidedVoice.HENRY_MIXED }
        screenshot("preset-types-breath")
        tap("Meditation type, Guided Breath"); tap("Choose type Guided Body Scan")
        check("body scan replaces mixed voice with supported Henry") { GuidedMeditations.isBodyScan(store.guidedAudioId.value) && !store.mixItUp.value && node("Voice for Default, Henry") != null }
        tap("Voice for Default, Henry")
        check("body scan does not offer mixed narration") { node("Choose voice Henry Mixed") == null }
        tap("Choose voice Glen"); screenshot("preset-types-body")
        val body = store.currentConfiguration()
        tap("Close settings sheet"); menu()
        check("preset menu no longer contains voice choices") { node("Voice for Default, Glen") == null && node("Choose voice Glen") == null }
        tap("New meditation from current setup")
        val copy = store.editingPreset.value!!
        check("plus still copies complete current into both versions") { store.presets.value.first { it.id == copy }.let { it.current == body && it.configuration == body } }
        menu(); tap("Load preset Default")
        check("switching returns type and voice edits") { store.currentConfiguration() == body }
        menu(); tap("Reset Default to saved setup")
        check("reset restores full saved timer") { store.currentConfiguration() == saved }
        tap("Load preset NEW MEDITATION"); menu(); tap("Save current setup for NEW MEDITATION")
        main { store.meditationType(MeditationType.CHIMES) }
        tap("Reset NEW MEDITATION to saved setup")
        check("save and reset include type voice and pause") { store.currentConfiguration() == body }
        tap("Rename preset Breath"); tap("Delete preset Breath")
        check("starter deletion requires explicit confirmation") { store.presets.value.any { it.id == "guided-meditation" } && node("Keep") != null }
        tap("Keep")
        check("keeping starter preserves it") { store.presets.value.any { it.id == "guided-meditation" } }
        tap("Delete preset Breath"); screenshot("preset-types-delete"); tap("Delete")
        check("starter can be deleted") { store.presets.value.none { it.id == "guided-meditation" } }
        check("reconstruction never recreates deleted starter") { BreathStore(context).presets.value.none { it.id == "guided-meditation" } }
        tap("Undo deletion of Breath")
        check("undo restores starter at original position with both versions") { store.presets.value[1].id == "guided-meditation" }
        tap("Load preset NEW MEDITATION")
        val completions = store.history.value.values.sumOf { it.sessions }
        main { store.session(store.readySession().copy(status = TimerStatus.PAUSED)); store.meditationType(MeditationType.CHIMES) }
        check("type edit replaces paused checkpoint without completion or play") { store.timer.value.status == TimerStatus.IDLE && store.history.value.values.sumOf { it.sessions } == completions }
        val emptySetup = store.currentConfiguration()
        main { store.presets.value.map { it.id }.forEach(store::removePreset) }
        check("every preset can be deleted while controls remain intact") { store.presets.value.isEmpty() && store.editingPreset.value == null && store.currentConfiguration() == emptySetup }
        check("empty library and working setup survive reconstruction") { BreathStore(context).let { it.presets.value.isEmpty() && it.editingPreset.value == null && it.currentConfiguration() == emptySetup } }
        openTime(); tap("Meditation type, Chimes"); tap("Choose type Guided Breath")
        check("empty library can recreate guided practice using type") { GuidedMeditations.isBreath(store.guidedAudioId.value) && store.presets.value.isEmpty() }
        tap("Close settings sheet"); menu(); tap("New meditation from current setup")
        check("plus can rebuild library after deleting everything") { store.presets.value.single().current.guidedAudioId == store.guidedAudioId.value }
        // Actual keyboard + small display checks use the live rendered editor.
        shell("settings put secure show_ime_with_hard_keyboard 1")
        shell("wm size 864x1536"); shell("wm density 384"); shell("settings put system font_scale 1.3"); Thread.sleep(1200)
        openTime(); screenshot("preset-types-compact")
        tap("Rename preset NEW MEDITATION"); text("A long quiet practice for the evening")
        waitFor("keyboard visible") { shell("dumpsys input_method").contains("mInputShown=true") }
        screenshot("preset-types-keyboard")
        shell("input keyevent KEYCODE_ENTER"); Thread.sleep(400)
        check("keyboard Enter keeps inline name independently of Save") { store.presets.value.single().name == "A long quiet practice for the evening" }
        tap("Close settings sheet")
        menu(); screenshot("preset-types-menu-compact")
        back()
        shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0")
        Thread.sleep(1000)
        tap("Settings")
        check("global settings no longer contains Chimes") { node("Chimes") == null }
        tap("Close settings sheet")
        return "$passed preset type, deletion, persistence and rendered workflow checks passed"
    }
}

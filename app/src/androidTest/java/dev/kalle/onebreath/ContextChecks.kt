package dev.kalle.onebreath

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileInputStream
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow

/** Focused fixture on an isolated emulator. Never run on a phone. */
class ContextChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var passed = 0
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun find(root: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if(root == null) return null
        if(root.isVisibleToUser && (root.contentDescription?.toString() == label || root.text?.toString() == label)) return root
        for(i in 0 until root.childCount) find(root.getChild(i),label)?.let {return it}
        return null
    }
    private fun node(label: String): AccessibilityNodeInfo? { ui.clearCache(); return find(ui.rootInActiveWindow,label) }
    private fun scrollable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if(root==null) return null
        if(root.isScrollable) return root
        for(i in 0 until root.childCount) scrollable(root.getChild(i))?.let {return it}
        return null
    }
    private fun reveal(label: String) {
        repeat(8) {
            if(node(label)!=null) return
            ui.clearCache(); scrollable(ui.rootInActiveWindow)?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            Thread.sleep(300)
        }
        error("Cannot reveal $label")
    }
    private fun waitFor(name: String, condition: () -> Boolean) {
        val end=SystemClock.elapsedRealtime()+20_000
        while(SystemClock.elapsedRealtime()<end) {if(condition()) return; Thread.sleep(150)}
        error("Timed out: $name")
    }
    private fun tap(label: String) {
        waitFor(label) {node(label)!=null}
        var target=node(label)
        while(target!=null && !target.isClickable) target=target.parent
        require(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true) {"Cannot tap $label"}
        Thread.sleep(400)
    }
    private fun revealPreset(label: String) {
        repeat(8) {
            if(node(label)!=null) return
            node("Saved meditation presets")?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            Thread.sleep(300)
        }
        error("Cannot reveal $label")
    }
    private fun check(name: String, condition: () -> Boolean) {
        require(condition()) {name}; passed++
        runner.sendStatus(0,Bundle().apply {putString("stream","PASS $name\n")})
    }
    private fun back() {shell("input keyevent KEYCODE_BACK"); Thread.sleep(400)}
    private fun screenshot(name: String) {
        Thread.sleep(400)
        val bitmap=ui.takeScreenshot() ?: error("Screenshot")
        File(context.getExternalFilesDir(null),"context-$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    private fun reachable(label: String): Boolean {
        var target=node(label) ?: return false
        while(!target.isClickable) target=target.parent ?: return false
        val bounds=Rect().also(target::getBoundsInScreen)
        return bounds.width()>0 && bounds.height()>0 && bounds.bottom<context.resources.displayMetrics.heightPixels
    }
    private fun selectDay(index: Int) {
        val chart=node("Daily app time chart") ?: error("Chart")
        require(chart.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
            Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,index.toFloat())}))
        Thread.sleep(250)
    }
    @Suppress("UNCHECKED_CAST")
    fun run(): String {
        shell("appops set dev.kalle.onebreath GET_USAGE_STATS deny")
        shell("settings put secure show_ime_with_hard_keyboard 1")
        val longName="Evening meditation with mixed cues"
        var deletedId=""
        var guidedId=""
        val queues=mapOf(ChimeEvent.START to ChimeCue(ChimeSound.OFF),
            ChimeEvent.INTERVAL to ChimeCue(listOf(ChimeStep(ChimeSound.WOOD),ChimeStep(ChimeSound.BOWL),ChimeStep(ChimeSound.WOOD),ChimeStep(vibration=ChimeVibration.WAVE))),
            ChimeEvent.END to ChimeCue(ChimeSound.DOUBLE))
        main {
            store.enable(false); store.stopBlockAll(); store.session(TimerSession())
            guidedId=store.presets.value.first {it.configuration.guidedAudioId!=null}.id
            store.presets.value.toList().filter {it.id!=guidedId}.forEach {store.removePreset(it.id)}
            store.useTimer(); store.duration(10); store.intervalSeconds(60); store.chimes(queues)
            store.saveCurrentPreset("First")
            store.saveCurrentPreset(longName); deletedId=store.editingPreset.value!!
            store.saveCurrentPreset("Last"); store.loadPreset(deletedId)
            store.dismissPresetUndo()
        }
        runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("navigation") {node("Meditate")!=null}
        tap("Meditate"); tap("Meditation presets")
        val original=store.presets.value.toList()
        main {store.nextChime(ChimeEvent.INTERVAL)}
        revealPreset("Delete preset $longName"); tap("Delete preset $longName")
        check("named local Undo appears after deletion") {node("Undo deletion of $longName")!=null}
        screenshot("preset-undo")
        main {store.renamePreset(original.first().id,"Edited later"); store.duration(20)}
        val working=store.currentConfiguration()
        val history=store.history.value
        val paused=TimerSession(durationMs=600_000).start(SystemClock.elapsedRealtime()).pause(SystemClock.elapsedRealtime())
        main {store.session(paused)}
        tap("Undo deletion of $longName")
        check("Undo restores exact snapshot ID and original position with later edits intact") {
            store.presets.value==original.mapIndexed {index,preset -> if(index==0) preset.copy(name="Edited later") else preset}
        }
        check("Undo never changes current controls or a paused session") {store.currentConfiguration()==working && store.timer.value==paused}
        check("Undo never reloads editing identity or changes History") {store.editingPreset.value==null && store.history.value==history}
        main {check("Undo does not restart cue rotation") {store.nextChime(ChimeEvent.INTERVAL)==ChimeCue(ChimeSound.BOWL)}}
        check("restored snapshot persists independently of transient Undo") {BreathStore(context).presets.value==store.presets.value && store.presetDeletion.value==null}
        main {
            store.removePreset(deletedId)
            val running=paused.start(SystemClock.elapsedRealtime()); store.session(running)
            store.undoPresetDeletion()
            check("Undo also leaves a running session unchanged") {store.timer.value==running}
            store.session(TimerSession())
        }
        // Deleting while the inline-name keyboard is open keeps recovery local and reachable.
        revealPreset("Preset name $longName"); tap("Preset name $longName")
        revealPreset("Delete preset $longName"); tap("Delete preset $longName")
        check("Undo remains reachable after inline name editing") {reachable("Undo deletion of $longName")}
        screenshot("preset-undo-keyboard")
        tap("Undo deletion of $longName"); back()
        if(node("Close presets")!=null) back()
        tap("History"); tap("App time graph"); tap("Previous period"); selectDay(1)
        val selection=node("Daily app time chart")?.stateDescription?.toString()?.substringBefore(":")
        tap("Month")
        check("Month preserves investigated date") {node("Daily app time chart")?.stateDescription?.toString()?.substringBefore(":")==selection}
        screenshot("history-month-anchor")
        tap("Week")
        check("Week restores same investigated date") {node("Daily app time chart")?.stateDescription?.toString()?.substringBefore(":")==selection}
        screenshot("history-week-anchor")
        tap("Meditate"); tap("History")
        check("date and metric persist across tabs") {node("Daily app time chart")?.stateDescription?.toString()?.substringBefore(":")==selection}
        // Provide only daily aggregates, including a real zero and missing days.
        main {store.saveUsageTotals((0..3).associate {LocalDate.now().minusDays(it.toLong()) to it*60_000L})}
        tap("Today")
        check("coverage counts an available zero and excludes missing days") {node("4/7 days available")!=null}
        screenshot("history-coverage")
        check("Today keeps its place and disables once selected") {node("Today")?.isEnabled == false}
        reveal("Total time · 4/7 days available")
        check("lower App time total carries the same coverage") {node("Total time · 4/7 days available")!=null}
        screenshot("history-total-coverage")
        tap("Block")
        val app=installedApps(context).first()
        main {store.selected.value.toList().forEach(store::select); store.select(app.packageName)}
        waitFor("chosen app") {node("${app.label} settings")!=null}
        tap("${app.label} settings"); tap("About app rules")
        check("Usage limits and Task unlock meanings are available locally") {node("Usage limits")!=null && node("Task unlock")!=null && node("Back to app rule")!=null}
        screenshot("usage-help")
        val usage=store.mode(app.packageName)
        back()
        check("Back from help retains the rule") {store.mode(app.packageName)==usage && node("About app rules")!=null}
        tap("Repeat opens")
        val before=store.repeatMinutes(app.packageName)
        tap("About app rules"); screenshot("repeat-help")
        check("Repeat opens has focused fixed-window help") {node("Repeat opens")!=null && node("Task unlock")!=null}
        back()
        check("help dismissal retains mode and wheel values") {store.mode(app.packageName)==BlockingMode.REPEAT_OPENS && store.repeatMinutes(app.packageName)==before}
        back(); tap("Meditate")
        val failures=MeditationService::class.java.getDeclaredField("_failure").apply {isAccessible=true}.get(null) as MutableStateFlow<ServiceFailure?>
        // Use the ordinary seeded catalogue configuration without adding a production failure hook.
        main {
            store.loadPreset(guidedId)
            val ready=TimerSession(durationMs=GuidedMeditations.first.durationMs,guidedAudioId=GuidedMeditations.first.id)
            store.session(ready.start(SystemClock.elapsedRealtime()).pause(SystemClock.elapsedRealtime()))
            failures.value=ServiceFailure.AUDIO_UNAVAILABLE
        }
        waitFor("inline narration recovery") {node(ServiceFailure.AUDIO_UNAVAILABLE.explanation)!=null}
        check("accurate narration failure and Resume are beside the timer") {reachable("Resume") && node("Meditation status")!=null}
        screenshot("narration-recovery")
        tap("Resume")
        waitFor("explicit Resume starts bundled audio") {store.timer.value.status==TimerStatus.RUNNING && failures.value==null && !store.timer.value.waitingForAudio}
        check("successful Resume clears inline failure") {node(ServiceFailure.AUDIO_UNAVAILABLE.explanation)==null}
        tap("Stop meditation")
        waitFor("stopped after recovery") {store.timer.value.status==TimerStatus.IDLE}
        return "$passed contextual workflow checks passed\n"
    }
}

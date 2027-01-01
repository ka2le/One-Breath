package dev.kalle.onebreath

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking

/** Owned emulator only: actual UI, service, persisted snapshots and assembled audio. */
class GuidedPauseChecks(private val runner: Instrumentation) {
    private val context get()=runner.targetContext
    private val store get()=context.breathStore
    private val ui get()=runner.uiAutomation
    private var activity: Activity?=null
    private var passed=0
    private fun main(block: () -> Unit)=runner.runOnMainSync(block)
    private fun shell(command: String)=ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun waitFor(name: String, condition: () -> Boolean) {
        val end=SystemClock.elapsedRealtime()+40_000
        while(SystemClock.elapsedRealtime()<end) { if(condition()) return; Thread.sleep(200) }
        error("Timed out: $name; ${store.timer.value}")
    }
    private fun check(name: String, condition: () -> Boolean) {
        require(condition()) {name}; passed++
        runner.sendStatus(0,Bundle().apply { putString("stream","PASS $name\n") })
    }
    private fun find(root: AccessibilityNodeInfo?, text: String): AccessibilityNodeInfo? {
        if(root==null) return null
        if(root.isVisibleToUser && (root.text?.toString()==text || root.contentDescription?.toString()==text)) return root
        repeat(root.childCount) { find(root.getChild(it),text)?.let { result -> return result } }
        return null
    }
    private fun node(text: String): AccessibilityNodeInfo? { ui.clearCache(); return find(ui.rootInActiveWindow,text) }
    private fun tap(text: String) {
        waitFor(text) {node(text)!=null}
        var target=node(text)
        while(target!=null && !target.isClickable) target=target.parent
        require(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true) {"Cannot tap $text"}
        Thread.sleep(450)
    }
    private fun launch() {
        activity=runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        tap("Meditate")
    }
    private fun screenshot(name: String) {
        Thread.sleep(500)
        val bitmap=ui.takeScreenshot() ?: error("Screenshot unavailable")
        File(context.getExternalFilesDir(null),"$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    private fun stop() {
        main { MeditationService.command(context,MeditationService.STOP) }
        waitFor("stopped") {store.timer.value.status==TimerStatus.IDLE}
    }
    private fun verifyWav(plan: String): Boolean {
        val timeline=GuidedPlan.resolve(plan)
        val file=runBlocking {GuidedWav.create(context,plan)}
        return RandomAccessFile(file,"r").use { wav ->
            if(wav.length()!=44+timeline.frames*2) return@use false
            var cursor=0L
            for(span in timeline.spans) {
                wav.seek(44+cursor*2)
                val gap=ByteArray(((span.start-cursor)*2).toInt()); wav.readFully(gap)
                if(gap.any {it.toInt()!=0}) return@use false
                val source=context.assets.open("${span.clip}.wav").use {it.readBytes()}
                val expected=source.takeLast((span.frames*2).toInt()).toByteArray()
                val actual=ByteArray(expected.size); wav.readFully(actual)
                if(!actual.contentEquals(expected)) return@use false
                cursor=span.start+span.frames
            }
            val tail=ByteArray(((timeline.frames-cursor)*2).toInt()); wav.readFully(tail)
            tail.all {it.toInt()==0}
        }
    }
    fun run(): String {
        require(Build.HARDWARE in setOf("ranchu","goldfish"))
        launch(); tap("Meditation presets"); tap("Load preset Body Scan")
        val id=GuidedMeditations.bodyScan.id
        val duration=store.currentConfiguration().durationMs
        tap("Meditation duration ${timeLabel(duration)}")
        check("clock opens paired practice controls") {node("Average pause")!=null && node("Amount of guidance")!=null}
        check("ten-minute default includes original quiet") {store.guidedPauseSeconds.value==26}
        main {store.guidedPauseSeconds(10)}
        check("lower pause shortens below ten minutes") {store.timer.value.durationMs<600_000L}
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(400)
        main {store.session(store.timer.value.copy(status=TimerStatus.PAUSED,remainingMs=store.timer.value.durationMs))}
        tap("Meditation duration ${timeLabel(store.timer.value.durationMs)}")
        main {store.guidedPauseSeconds(0)}
        check("paused edits replace checkpoint without starting") {store.timer.value.status==TimerStatus.IDLE && store.timer.value.guidedMixPlan==null}
        check("zero preserves complete speech and closing") {store.currentConfiguration().durationMs==GuidedPauses.durationMs(id,0)}
        main {store.session(store.timer.value.copy(status=TimerStatus.PAUSED))}
        check("paused preset switch stays ready") {store.loadPreset("guided-meditation") && store.timer.value.status==TimerStatus.IDLE}
        val snapshot=store.presets.value.first {it.id=="guided-meditation"}.configuration
        main {store.guidedPauseSeconds(20)}
        check("ordinary edit preserves snapshot") {store.presets.value.first {it.id=="guided-meditation"}.configuration==snapshot}
        check("working whole seconds survive reconstruction") {BreathStore(context).guidedPauseSeconds.value==20}
        val plan=GuidedPlan.choose(store.currentConfiguration())!!
        check("assembled WAV has intact speech and digital silence") {verifyWav(plan)}
        main {store.session(store.readySession().start(SystemClock.elapsedRealtime()))}
        check("running session remains protected") {!store.guidedPauseSeconds(10) && !store.loadPreset("body-scan")}
        main {store.session(store.readySession())}
        return "$passed whole-second pause and paused-edit checks passed"
    }
}

package dev.kalle.onebreath

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking

/** Owned emulator only: real dropdown, legacy migration and service-owned Glen playback. */
class GlenVoiceChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var passed = 0
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun waitFor(label: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 40_000
        while(SystemClock.elapsedRealtime() < end) { if(condition()) return; Thread.sleep(150) }
        error("Timed out: $label; ${store.timer.value}")
    }
    private fun check(label: String, condition: () -> Boolean) {
        require(condition()) {label}; passed++
        runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $label\n") })
    }
    private fun find(root: AccessibilityNodeInfo?, text: String): AccessibilityNodeInfo? {
        if(root == null) return null
        if(root.isVisibleToUser && (root.text?.toString() == text || root.contentDescription?.toString() == text)) return root
        repeat(root.childCount) { find(root.getChild(it), text)?.let { node -> return node } }
        return null
    }
    private fun node(text: String): AccessibilityNodeInfo? { ui.clearCache(); return find(ui.rootInActiveWindow,text) }
    private fun tap(text: String) {
        waitFor(text) { node(text) != null }
        var target = node(text)
        while(target != null && !target.isClickable) target = target.parent
        require(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {"Cannot tap $text"}
        Thread.sleep(500)
    }
    private fun menu() = tap("Meditation presets, ${store.expectedMenuTitle()}")
    private fun openTime() {
        val session = store.timer.value
        val time = if(session.status == TimerStatus.PAUSED) session.remainingMs else store.currentConfiguration().durationMs
        tap("Meditation duration ${timeLabel(time)}")
    }
    private fun voice() = tap("Voice for Breath, ${GuidedVoice.selected(store.currentConfiguration()).label}")
    private fun screenshot(name: String) {
        Thread.sleep(2500)
        val bitmap = ui.takeScreenshot() ?: error("Screenshot unavailable")
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    private fun completions() = store.history.value.values.sumOf { it.sessions }
    private fun verifyGlenPcm(plan: String): Boolean {
        val timeline = GuidedPlan.resolve(plan)
        val file = runBlocking { GuidedWav.create(context,plan) }
        return RandomAccessFile(file,"r").use { wav ->
            if(wav.length() != 44+timeline.frames*2) return@use false
            var end = 0L
            for(span in timeline.spans) {
                wav.seek(44+end*2)
                val gap = ByteArray(((span.start-end)*2).toInt()); wav.readFully(gap)
                if(gap.any { it.toInt() != 0 }) return@use false
                val source = context.assets.open("${span.clip}.wav").use { it.readBytes() }.takeLast((span.frames*2).toInt()).toByteArray()
                val actual = ByteArray(source.size); wav.readFully(actual)
                if(!actual.contentEquals(source)) return@use false
                end = span.start+span.frames
            }
            val tail = ByteArray(((timeline.frames-end)*2).toInt()); wav.readFully(tail)
            tail.all { it.toInt() == 0 }
        }
    }
    fun run(): String {
        require(Build.HARDWARE in setOf("ranchu","goldfish"))
        // Seed the actual preceding schema before the lazy application store is constructed.
        val old = guidedConfiguration(GuidedMeditations.first).normalized()
        val legacy = emptyList<MeditationPreset>().withBasePresets().map {
            if(it.id == "guided-meditation") it.copy(configuration = old, current = old) else it
        } + MeditationPreset("old-copy","Existing Henry",old)
        context.getSharedPreferences("one_breath",0).edit().clear()
            .putString("meditation_presets",encodePresets(legacy)).putString("editing_preset","guided-meditation")
            .putString("guided_audio",GuidedMeditations.first.id).putInt("guided_pause_seconds",53)
            .putInt("minutes",11).putInt("interval_seconds",0).putBoolean("guided_presets_seeded",true)
            .putBoolean("guided_catalog_v3",true).putBoolean("body_scan_pacing_v2",true).putBoolean("preset_working_v7",true)
            .putInt("boot", Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0))
            .putString("status","PAUSED").putString("session_audio",old.guidedAudioId)
            .putString("session_mix_plan",GuidedPlan.choose(old)).putLong("total",old.durationMs).putLong("remaining",300000).commit()
        main { store.enable(false) }
        check("base saved default upgrades to Glen with stable preset ID") { store.editingPreset.value == null && store.presets.value.first { it.id == "guided-meditation" }.configuration.guidedAudioId == "breath-glen-a" }
        check("legacy paused Henry remains correctly selected until deliberate voice change") { store.guidedAudioId.value == GuidedMeditations.first.id && store.timer.value.status == TimerStatus.PAUSED }
        check("custom Henry copy stays Henry") { store.presets.value.first { it.id == "old-copy" }.current.guidedAudioId == GuidedMeditations.first.id }
        runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        tap("Meditate"); openTime(); voice()
        check("both voice choices are available") { GuidedVoice.entries.all { node("Choose voice ${it.label}") != null } }
        tap("Choose voice Glen"); voice()
        check("Glen replaces a migrated Henry checkpoint without playback") { store.guidedAudioId.value == "breath-glen-a" && store.timer.value.status == TimerStatus.IDLE }
        screenshot("glen-voices-normal")
        tap("Choose voice Henry")
        check("Henry selection is ready for Play") { store.guidedAudioId.value == GuidedMeditations.first.id && store.timer.value.status == TimerStatus.IDLE }
        check("voice edit leaves saved baseline Glen") { GuidedVoice.selected(store.presets.value.first { it.id == "guided-meditation" }.configuration) == GuidedVoice.GLEN }
        tap("Close settings sheet")
        check("main timer has no separate Mix it up control") { node("Mix it up") == null }
        val count = completions()
        main { MeditationService.command(context,MeditationService.START) }
        waitFor("Henry media progresses") { store.timer.value.status == TimerStatus.RUNNING && !store.timer.value.waitingForAudio && store.timer.value.remainingMs < store.timer.value.durationMs-500 }
        val henryPlan = store.timer.value.guidedMixPlan!!
        check("Henry session uses Henry phrase folder") { GuidedPlan.resolve(henryPlan).spans.all { it.clip.startsWith("breath/") } }
        menu(); tap("Load preset Breath")
        check("loading a saved voice switches from running to ready") { store.guidedAudioId.value == "breath-glen-a" && store.timer.value.status == TimerStatus.IDLE }
        check("voice switch does not fabricate completion") { completions() == count }
        val plan = GuidedPlan.choose(store.currentConfiguration())!!
        check("Glen assembly copies all delivered PCM and every silence") { verifyGlenPcm(plan) }
        check("Glen plan identifies a distinct voice") { plan != henryPlan && GuidedPlan.resolve(plan).spans.all { it.clip.startsWith("studio/breath-") } }
        main { MeditationService.command(context,MeditationService.START) }
        waitFor("Glen media progresses") { store.timer.value.status == TimerStatus.RUNNING && !store.timer.value.waitingForAudio && store.timer.value.remainingMs < store.timer.value.durationMs-500 }
        val playing = store.timer.value.guidedMixPlan
        check("real Glen playback is service owned") { store.timer.value.guidedAudioId == "breath-glen-a" && playing != null }
        main { MeditationService.command(context,MeditationService.PAUSE) }
        waitFor("Glen paused") { store.timer.value.status == TimerStatus.PAUSED }
        check("paused reconstruction preserves Glen plan and position") { BreathStore(context).timer.value.let { it.guidedAudioId == "breath-glen-a" && it.guidedMixPlan == playing && it.remainingMs == store.timer.value.remainingMs } }
        val remaining = store.timer.value.remainingMs
        main { MeditationService.command(context,MeditationService.RESUME) }
        waitFor("Glen resumes same plan") { store.timer.value.status == TimerStatus.RUNNING && !store.timer.value.waitingForAudio && store.timer.value.remainingMs < remaining-400 }
        check("Glen resume keeps exact voice and plan") { store.timer.value.guidedMixPlan == playing && completions() == count }
        main { MeditationService.command(context,MeditationService.STOP) }
        waitFor("ready") { store.timer.value.status == TimerStatus.IDLE }
        openTime(); voice(); tap("Choose voice Henry"); tap("Close settings sheet")
        main { store.saveCurrentPreset("Henry copy") }
        val copied = store.editingPreset.value!!
        menu(); tap("Load preset Breath")
        check("loaded baseline still uses Glen") { GuidedVoice.selected(store.currentConfiguration()) == GuidedVoice.GLEN }
        menu()
        if(node("Load preset Henry copy") == null) {
            // The migrated library has more rows than fit in the dropdown.
            val bounds = android.graphics.Rect()
            requireNotNull(node("Load preset Sound")).getBoundsInScreen(bounds)
            shell("input swipe ${bounds.centerX()} ${bounds.centerY()} ${bounds.centerX()} ${bounds.centerY()/2} 400")
            Thread.sleep(500)
        }
        tap("Load preset Henry copy")
        check("new preset includes complete voice choice") { GuidedVoice.selected(store.currentConfiguration()) == GuidedVoice.HENRY }
        main { store.removePreset(copied) }
        check("deleting keeps current voice") { store.editingPreset.value == null && store.guidedAudioId.value == old.guidedAudioId }
        menu(); tap("Load preset Body Scan"); openTime()
        check("Body Scan offers its delivered Glen voice") { node("Voice for Body Scan, Glen") != null && GuidedVoice.options(store.guidedAudioId.value) == listOf(GuidedVoice.GLEN, GuidedVoice.HENRY) }
        tap("Close settings sheet")
        menu(); tap("Load preset Breath")
        main { store.guidedVoice(GuidedVoice.GLEN); store.session(TimerSession(durationMs = old.durationMs, guidedAudioId = old.guidedAudioId, guidedMixPlan = GuidedPlan.choose(old), status = TimerStatus.PAUSED)) }
        main { store.guidedVoice(GuidedVoice.GLEN) }
        openTime()
        check("explicit Glen choice replaces a legacy Henry checkpoint") { store.timer.value.status == TimerStatus.IDLE && store.timer.value.guidedAudioId == "breath-glen-a" }
        check("voice storage roundtrip preserves snapshots") { decodePresets(encodePresets(store.presets.value)) == store.presets.value }
        shell("wm size 864x1536"); shell("wm density 384"); shell("settings put system font_scale 1.3"); Thread.sleep(1500)
        // Configuration recreation retains the open time sheet.
        waitFor("compact voice control") { node("Voice for Breath, Glen") != null }
        voice(); screenshot("glen-voices-compact")
        check("compact voice options remain selectable") { GuidedVoice.entries.all { node("Choose voice ${it.label}") != null } }
        tap("Choose voice Henry")
        check("compact Henry changes only working copy") { GuidedVoice.selected(store.currentConfiguration()) == GuidedVoice.HENRY }
        shell("input keyevent KEYCODE_BACK")
        shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0")
        return "$passed Glen voice and dropdown checks passed"
    }
}

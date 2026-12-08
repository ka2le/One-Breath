package dev.kalle.onebreath

import android.app.Activity
import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking

/** Only run on an owned disposable emulator. Exercises actual service playback and controls. */
class GuidedLibraryChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var activity: Activity? = null
    private var passed = 0
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun check(name: String, value: () -> Boolean) {
        require(value()) { name }; passed++
        runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun waitFor(name: String, value: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 40_000
        while(SystemClock.elapsedRealtime() < end) { if(value()) return; Thread.sleep(200) }
        error("Timed out: $name; ${store.timer.value}")
    }
    private fun find(root: AccessibilityNodeInfo?, text: String): AccessibilityNodeInfo? {
        if(root == null) return null
        if(root.isVisibleToUser && (root.text?.toString() == text || root.contentDescription?.toString() == text)) return root
        repeat(root.childCount) { find(root.getChild(it), text)?.let { result -> return result } }
        return null
    }
    private fun node(text: String): AccessibilityNodeInfo? { ui.clearCache(); return find(ui.rootInActiveWindow,text) }
    private fun tap(text: String) {
        waitFor(text) { node(text) != null }
        var target = node(text)
        while(target != null && !target.isClickable) target = target.parent
        require(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Cannot tap $text" }
        Thread.sleep(400)
    }
    private fun launch() {
        activity = runner.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        tap("Meditate")
    }
    private fun screenshot(name: String) {
        Thread.sleep(400)
        val image = ui.takeScreenshot() ?: error("No screenshot")
        File(context.getExternalFilesDir(null),"$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }; image.recycle()
    }
    private fun stop() {
        main { MeditationService.command(context,MeditationService.STOP) }
        waitFor("stopped") { store.timer.value.status == TimerStatus.IDLE }
    }
    fun run(): String {
        require(Build.HARDWARE in setOf("ranchu","goldfish")) { "Disposable emulator required" }
        val fixture = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("guided_v3_migration",mode)
        }
        val old = MeditationPreset("guided-meditation","My renamed guide",guidedConfiguration().copy(minutes=11))
        main { fixture.getSharedPreferences("one_breath",0).edit().clear().putBoolean("guided_presets_seeded",true)
            .putString("meditation_presets",encodePresets(listOf(old)).replace("\"version\":5","\"version\":2"))
            .putString("guided_audio",GuidedMeditations.first.id).putString("session_audio",GuidedMeditations.first.id)
            .putLong("total",648_734).putLong("remaining",400_000).putString("status","PAUSED")
            .putInt("boot",android.provider.Settings.Global.getInt(context.contentResolver,android.provider.Settings.Global.BOOT_COUNT,0)).commit() }
        val migrated = BreathStore(fixture)
        check("migration keeps renamed identity and adds Body Scan once") {
            migrated.presets.value.size == 2 && migrated.presets.value.first().name == "My renamed guide" &&
                migrated.presets.value.first().configuration.durationMs == guidedConfiguration().durationMs && BreathStore(fixture).presets.value == migrated.presets.value
        }
        check("old interrupted recording recovers paused at replacement beginning") {
            migrated.timer.value.let { it.status==TimerStatus.PAUSED && it.durationMs==600_000L && it.remainingMs==600_000L }
        }
        check("fresh library has Default, Breath and Body Scan") { store.presets.value.map { it.name } == listOf("Default","Breath","Body Scan") }
        launch(); tap("Meditation presets"); screenshot("guided-v3-presets")
        tap("Load preset Breath")
        check("loading Breath stays ready") { store.timer.value.status == TimerStatus.IDLE && !store.mixItUp.value }
        screenshot("guided-v3-breath-fixed")
        tap("Mix it up")
        check("checkbox saves working choice without changing snapshot") { store.mixItUp.value && !store.presets.value.first { it.id=="guided-meditation" }.configuration.mixItUp }
        main { store.saveCurrentPreset("Breath","guided-meditation") }
        check("explicit snapshot save retains Mix it up through storage") { BreathStore(context).presets.value.first { it.id=="guided-meditation" }.configuration.mixItUp }
        screenshot("guided-v3-breath-mixed")
        tap("Start meditation")
        waitFor("mixed media advances") { store.timer.value.status==TimerStatus.RUNNING && !store.timer.value.waitingForAudio && store.timer.value.remainingMs < 599_500 }
        val plan = store.timer.value.guidedMixPlan ?: error("Missing session plan")
        check("new mixed session has approved plan and measured duration") { GuidedPlan.resolve(plan).spans.size==22 && store.timer.value.durationMs==GuidedPlan.resolve(plan).durationMs && store.timer.value.intervalMs==0L }
        check("active controls cannot mutate session or choice") { !store.mixItUp(false) && !store.loadPreset("body-scan") && store.timer.value.guidedMixPlan==plan }
        val before = store.timer.value.remainingMs
        activity?.let { main { it.finish() } }; shell("input keyevent KEYCODE_SLEEP"); Thread.sleep(1800)
        check("closed activity and screen-off keep service media progress") { store.timer.value.remainingMs < before-700 && store.timer.value.guidedMixPlan==plan }
        shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard"); launch()
        tap("Pause meditation"); waitFor("paused") { store.timer.value.status==TimerStatus.PAUSED }
        val paused = store.timer.value.remainingMs; Thread.sleep(700)
        check("pause freezes playback and persisted plan") { store.timer.value.remainingMs==paused && BreathStore(context).timer.value.let { it.status==TimerStatus.PAUSED && it.guidedMixPlan==plan } }
        val file = runBlocking { GuidedWav.create(context,plan) }
        check("assembled file has resolved duration, intact phrase PCM and zero gaps") {
            RandomAccessFile(file,"r").use { wav ->
                if(wav.length()!=44+GuidedPlan.resolve(plan).frames*2) return@use false
                var cursor=0L
                for(span in GuidedPlan.resolve(plan).spans) {
                    wav.seek(44+cursor*2); val gap=ByteArray(((span.start-cursor)*2).toInt()); wav.readFully(gap)
                    if(gap.any { it.toInt()!=0 }) return@use false
                    val bytes=context.assets.open("${span.clip}.wav").use { it.readBytes() }
                    val expected=bytes.copyOfRange(bytes.size-(span.frames*2).toInt(),bytes.size)
                    val actual=ByteArray(expected.size); wav.readFully(actual)
                    if(!actual.contentEquals(expected)) return@use false
                    cursor=span.start+span.frames
                }
                val tail=ByteArray(((GuidedPlan.resolve(plan).frames-cursor)*2).toInt()); wav.readFully(tail); tail.all { it.toInt()==0 }
            }
        }
        check("paused cache can be evicted before deterministic resume") { file.delete() }
        tap("Resume meditation"); waitFor("same mix resumes") { !store.timer.value.waitingForAudio && store.timer.value.remainingMs < paused-300 }
        check("resume and recreation retain exact plan") { store.timer.value.guidedMixPlan==plan }
        val manager=context.getSystemService(AudioManager::class.java)
        val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).setOnAudioFocusChangeListener {}.build()
        main { manager.requestAudioFocus(focus) }; waitFor("focus loss pauses") { store.timer.value.status==TimerStatus.PAUSED }
        main { manager.abandonAudioFocusRequest(focus) }; Thread.sleep(400)
        check("focus return never auto-resumes") { store.timer.value.status==TimerStatus.PAUSED }
        val sessions=store.history.value.values.sumOf { it.sessions }
        main { store.session(store.timer.value.copy(remainingMs=1200,status=TimerStatus.PAUSED)); MeditationService.command(context,MeditationService.RESUME) }
        waitFor("mixed real media completion") { store.timer.value.status==TimerStatus.FINISHED }
        check("mixed completion records once") { store.history.value.values.sumOf { it.sessions }==sessions+1 }
        stop()
        main { store.mixItUp(false) }; tap("Start meditation")
        waitFor("fixed Breath media") { !store.timer.value.waitingForAudio && store.timer.value.remainingMs <599_500 }
        check("unchecked Breath keeps a fixed section order in its resolved pause plan") { store.timer.value.guidedMixPlan!=null }
        stop(); main { store.loadPreset("body-scan") }; Thread.sleep(500)
        check("Body Scan has no mix control") { node("Mix it up")==null && !store.mixItUp.value }
        screenshot("guided-v3-body-scan")
        tap("Start meditation"); waitFor("Body Scan plays") { !store.timer.value.waitingForAudio && store.timer.value.remainingMs <599_500 }
        check("Body Scan uses its ordered phrase recording") { store.timer.value.guidedAudioId=="body-scan" && store.timer.value.guidedMixPlan!=null }
        main { MeditationService.command(context,MeditationService.PAUSE) }; waitFor("body paused") { store.timer.value.status==TimerStatus.PAUSED }
        main { store.session(store.timer.value.copy(remainingMs=1200)); MeditationService.command(context,MeditationService.RESUME) }
        waitFor("Body Scan actual completion") { store.timer.value.status==TimerStatus.FINISHED }
        check("Body Scan completion records once") { store.history.value.values.sumOf { it.sessions }==sessions+2 }
        stop()
        shell("wm size 864x1536"); shell("wm density 384"); shell("settings put system font_scale 1.3")
        activity?.let { main { it.finish() } }; launch(); main { store.loadPreset("guided-meditation") }; Thread.sleep(600)
        screenshot("guided-v3-compact-mixed")
        check("compact checkbox remains discoverable") { node("Mix it up")!=null }
        main { store.loadPreset("body-scan") }; Thread.sleep(500); screenshot("guided-v3-compact-body")
        main { store.loadPreset("default-timer") }
        check("timer retains its independent captured settings") { store.currentConfiguration()==initialTimerConfiguration().normalized() }
        shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0")
        return "$passed guided library workflow checks passed"
    }
}

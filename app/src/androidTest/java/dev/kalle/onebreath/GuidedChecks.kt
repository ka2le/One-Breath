package dev.kalle.onebreath

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.FileInputStream
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Disposable-emulator workflow check. Never installed or run on a physical phone. */
class GuidedChecks(private val runner: Instrumentation, private val compactOnly: Boolean = false) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var activity: Activity? = null
    private var passed = 0
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun check(name: String, condition: () -> Boolean) {
        require(condition()) { name }; passed++
        runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun waitFor(name: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 25_000
        while(SystemClock.elapsedRealtime() < end) { if(condition()) return; Thread.sleep(150) }
        error("Timed out: $name; timer=${store.timer.value}")
    }
    private fun find(root: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if(root == null) return null
        if(root.isVisibleToUser && (root.contentDescription?.toString() == label || root.text?.toString() == label)) return root
        for(i in 0 until root.childCount) find(root.getChild(i), label)?.let { return it }
        return null
    }
    private fun node(label: String): AccessibilityNodeInfo? { ui.clearCache(); return find(ui.rootInActiveWindow, label) }
    private fun matching(root: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if(root == null) return null
        if(root.isVisibleToUser && predicate(root)) return root
        for(i in 0 until root.childCount) matching(root.getChild(i), predicate)?.let { return it }
        return null
    }
    private fun reveal(label: String) {
        // Names can be outside the visible portion of the real scrolling preset list.
        for(direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            repeat(4) {
                if(node(label) == null) {
                    matching(ui.rootInActiveWindow) { it.isScrollable }?.performAction(direction)
                    Thread.sleep(250)
                }
            }
        }
        waitFor(label) { node(label) != null }
    }
    private fun reachable(label: String): Boolean {
        var target = node(label) ?: return false
        while(!target.isClickable && target.parent != null) target = target.parent
        val bounds = Rect().also { target.getBoundsInScreen(it) }
        var safeBottom = 0
        main {
            val view = activity?.window?.decorView
            safeBottom = (view?.height ?: 0) - (view?.let { ViewCompat.getRootWindowInsets(it)?.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime())?.bottom } ?: 0)
        }
        return bounds.height() > 0 && bounds.top >= 0 && bounds.bottom <= safeBottom
    }
    private fun tap(label: String) {
        reveal(label)
        var item = node(label)
        while(item != null && !item.isClickable) item = item.parent
        require(item?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Cannot tap $label" }
        Thread.sleep(450)
    }
    private fun setName(old: String, value: String) {
        var target = node("Preset name $old") ?: error("Missing name $old")
        while(target.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }) {
            target = target.parent ?: break
        }
        val field = target.takeIf { it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT } }
            ?: matching(ui.rootInActiveWindow) { it.isEditable && it.isFocused }
            ?: error("Missing focused editable name $old")
        require(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        })) { "Name is not directly editable" }
        Thread.sleep(350)
    }
    private fun keyboardVisible(): Boolean {
        var value = false
        main { value = activity?.window?.decorView?.let { ViewCompat.getRootWindowInsets(it)?.isVisible(WindowInsetsCompat.Type.ime()) } == true }
        return value
    }
    private fun screenshot(name: String) {
        Thread.sleep(400)
        val image = ui.takeScreenshot() ?: error("No screenshot")
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }
    private fun launch() {
        activity = runner.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("Meditate tab") { node("Meditate") != null }
        tap("Meditate")
    }
    fun run(): String {
        require(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Disposable emulator required" }
        if(compactOnly) return compactReview()
        val upgradeContext = object : android.content.ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("guided_upgrade_fixture", mode)
        }
        val oldCues = mapOf(ChimeEvent.START to ChimeCue(ChimeSound.GONG),
            ChimeEvent.INTERVAL to ChimeCue(listOf(ChimeStep(ChimeSound.WOOD), ChimeStep(ChimeSound.WOOD), ChimeStep(vibration = ChimeVibration.WAVE))),
            ChimeEvent.END to ChimeCue(ChimeSound.OFF))
        val oldConfiguration = MeditationConfiguration(10, 60, oldCues).normalized()
        val oldPreset = MeditationPreset("old-sit", "My saved sit", oldConfiguration)
        val upgradePreferences = upgradeContext.getSharedPreferences("one_breath", 0)
        main {
            upgradePreferences.edit().clear().putInt("minutes", 10).putInt("interval_seconds", 60)
                .putString("meditation_presets", encodePresets(listOf(oldPreset)).replace("\"version\":2", "\"version\":1"))
                .apply { oldCues.forEach { (event, cue) -> putString("queue:${event.key}", cue.entryKeys) } }.commit()
        }
        val upgrade = BreathStore(upgradeContext)
        check("upgrade preserves existing working queues and timer") { upgrade.currentConfiguration() == oldConfiguration }
        check("upgrade retains the existing version1 preset") { upgrade.presets.value.first { it.id == "old-sit" } == oldPreset }
        check("Default snapshots the installation rather than the fresh-install template") { upgrade.presets.value.first { it.id == "default-timer" }.configuration == oldConfiguration }
        main { context.getSharedPreferences("one_breath", 0).edit().clear().commit() }
        main { store.enable(false) }
        check("fresh install seeds two independent presets") { store.presets.value.size == 2 }
        check("Default matches captured phone settings") { store.presets.value.first { it.id == "default-timer" }.configuration == initialTimerConfiguration().normalized() }
        check("guided duration is full audio length") { store.presets.value.first { it.id == "guided-meditation" }.configuration.durationMs == 648_734L }
        check("guided cues are double / none / double") { guidedConfiguration().cues.let { it.getValue(ChimeEvent.START).sound == ChimeSound.DOUBLE && it.getValue(ChimeEvent.INTERVAL).entries.isEmpty() && it.getValue(ChimeEvent.END).sound == ChimeSound.DOUBLE } }
        main { store.saveCurrentPreset("Existing user preset") }
        val extra = store.presets.value.last().id
        launch(); tap("Meditation presets")
        waitFor("settled preset footer") { reachable("Save current as preset") }
        screenshot("guided-presets")
        tap("Preset name Guided Meditation")
        waitFor("inline rename keyboard") { keyboardVisible() }
        setName("Guided Meditation", "Evening meditation")
        check("name saves without loading or starting") { store.presets.value.first { it.id == "guided-meditation" }.name == "Evening meditation" && store.guidedAudioId.value == null && store.timer.value.status == TimerStatus.IDLE }
        setName("Evening meditation", " ")
        check("blank draft cannot erase saved name") { store.presets.value.first { it.id == "guided-meditation" }.name == "Evening meditation" }
        waitFor("inline blank name validation") { node("Name required") != null }
        setName("Evening meditation", "Evening meditation")
        screenshot("guided-rename-keyboard")
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(400)
        tap("Preset name Default"); setName("Default", "My timer")
        check("Default can rename without losing timer queue") { store.presets.value.first { it.id == "default-timer" }.configuration == initialTimerConfiguration().normalized() }
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(400)
        tap("Preset name Existing user preset"); setName("Existing user preset", "My other timer")
        check("existing user preset can rename with same ID") { store.presets.value.first { it.id == extra }.name == "My other timer" }
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(400)
        reveal("Delete preset My other timer")
        check("normal lower row actions are reachable above navigation") { reachable("Delete preset My other timer") }
        check("normal preset creation remains reachable") { reachable("Save current as preset") }
        screenshot("guided-presets-lower")
        val restored = BreathStore(context)
        check("renamed built-ins do not reseed or duplicate") { restored.presets.value.size == 3 && restored.presets.value.first { it.id == "guided-meditation" }.name == "Evening meditation" }
        check("rename retains recording identity and exact duration") { restored.presets.value.first { it.id == "guided-meditation" }.configuration.let { it.guidedAudioId == GuidedMeditations.first.id && it.durationMs == 648_734L } }
        tap("Load preset Evening meditation")
        waitFor("guided selection") { store.guidedAudioId.value != null }
        check("load never starts narration") { store.timer.value.status == TimerStatus.IDLE }
        screenshot("guided-ready")
        tap("Start meditation")
        waitFor("starting double cue") { store.timer.value.waitingForAudio }
        check("starting cue consumes no narration time") { store.timer.value.remainingMs == 648_734L }
        waitFor("narration plays") { !store.timer.value.waitingForAudio && store.timer.value.remainingMs < 648_300 }
        check("guided interval disabled in live service") { store.timer.value.intervalMs == 0L && store.timer.value.lastChime == 0L }
        tap("Pause meditation")
        waitFor("paused narration") { store.timer.value.status == TimerStatus.PAUSED }
        val paused = store.timer.value.remainingMs
        Thread.sleep(1800)
        check("pause freezes exact media progress") { store.timer.value.remainingMs == paused }
        tap("Resume meditation")
        waitFor("quiet resume advances narration") { store.timer.value.status == TimerStatus.RUNNING && !store.timer.value.waitingForAudio && store.timer.value.remainingMs < paused - 350 }
        val manager = context.getSystemService(AudioManager::class.java)
        check("resume plays speech without starting chime") { manager.activePlaybackConfigurations.any { it.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_SPEECH } && manager.activePlaybackConfigurations.none { it.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_SONIFICATION } }
        val beforeOff = store.timer.value.remainingMs
        shell("input keyevent KEYCODE_SLEEP"); Thread.sleep(2200)
        check("screen-off narration continues") { store.timer.value.status == TimerStatus.RUNNING && store.timer.value.remainingMs < beforeOff - 1200 }
        shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard"); Thread.sleep(500)
        val otherFocus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).setOnAudioFocusChangeListener {}.build()
        main { manager.requestAudioFocus(otherFocus) }
        waitFor("audio focus interruption pauses narration") { store.timer.value.status == TimerStatus.PAUSED }
        main { manager.abandonAudioFocusRequest(otherFocus) }
        Thread.sleep(500)
        check("focus restoration never auto-resumes") { store.timer.value.status == TimerStatus.PAUSED }
        val sessions = store.history.value.values.sumOf { it.sessions }
        main {
            store.session(store.readySession().copy(remainingMs = 2200L, status = TimerStatus.PAUSED))
            MeditationService.command(context, MeditationService.RESUME)
        }
        waitFor("last real audio samples complete") { store.timer.value.status == TimerStatus.FINISHED }
        check("actual audio completion records once") { store.history.value.values.sumOf { it.sessions } == sessions + 1 }
        waitFor("ending double dispatch after completion transition") { store.preferences.getString("last_sound:end", null) == "double" }
        check("end uses basic double") { store.preferences.getString("last_sound:end", null) == "double" }
        Thread.sleep(4800)
        check("completion remains once after cue cleanup") { store.history.value.values.sumOf { it.sessions } == sessions + 1 }
        screenshot("guided-finished-ready")
        tap("Meditation presets"); tap("Load preset My timer")
        check("returning to Default restores all original timer settings") { store.currentConfiguration() == initialTimerConfiguration().normalized() }
        main { store.chimes(ChimeEvent.entries.associateWith { ChimeCue(ChimeSound.OFF) }); store.intervalSeconds(0) }
        tap("Start meditation"); waitFor("normal timer starts") { store.timer.value.status == TimerStatus.RUNNING }
        check("ordinary timer remains independent of media") { store.timer.value.guidedAudioId == null && store.timer.value.durationMs == 600_000L }
        tap("Stop meditation")
        waitFor("ordinary timer stops") { store.timer.value.status == TimerStatus.IDLE }
        // Compact keyboard/long-label checks retain all row actions in the same list.
        shell("wm size 864x1536"); shell("wm density 384"); shell("settings put system font_scale 1.3")
        activity?.let { main { it.finish() } }; Thread.sleep(600); launch(); tap("Meditation presets")
        tap("Preset name Evening meditation")
        val longName = "An evening meditation with a deliberately long editable preset name"
        setName("Evening meditation", longName)
        screenshot("guided-compact-keyboard")
        check("compact inline long name is retained") { store.presets.value.first { it.id == "guided-meditation" }.name == longName }
        check("compact preset creation remains above keyboard") { reachable("Save current as preset") }
        shell("input keyevent KEYCODE_BACK"); Thread.sleep(400)
        check("compact preset creation remains above navigation") { reachable("Save current as preset") }
        screenshot("guided-compact-presets")
        main { store.renamePreset("guided-meditation", "Guided Meditation"); store.renamePreset("default-timer", "Default"); store.removePreset(extra) }
        main { store.loadPreset("guided-meditation"); store.removePreset("default-timer") }
        tap("Use timer")
        check("deleting every timer preset retains a direct timer recovery") { store.currentConfiguration() == initialTimerConfiguration().normalized() }
        check("timer recovery does not recreate deleted snapshots") { BreathStore(context).presets.value.size == 1 && store.presets.value.single().id == "guided-meditation" }
        shell("wm size reset"); shell("wm density reset"); shell("settings put system font_scale 1.0")
        return "$passed Guided Meditation/preset workflow checks passed"
    }
    private fun compactReview(): String {
        main { context.getSharedPreferences("one_breath", 0).edit().clear().commit() }
        main { store.enable(false); store.saveCurrentPreset("Another timer"); store.loadPreset("guided-meditation") }
        launch(); tap("Meditation presets"); tap("Preset name Guided Meditation")
        waitFor("compact inline keyboard actually visible") { keyboardVisible() }
        val longName = "An evening meditation with a deliberately long editable preset name"
        setName("Guided Meditation", longName)
        waitFor("compact keyboard stays visible after editing") { keyboardVisible() }
        check("compact actual keyboard visible") { keyboardVisible() }
        check("compact edited recording keeps exact identity") { store.presets.value.first { it.id == "guided-meditation" }.configuration.durationMs == 648_734L }
        check("compact long name persisted in place") { store.presets.value.first { it.id == "guided-meditation" }.name == longName }
        check("compact footer is fully above the visible IME") { reachable("Save current as preset") }
        reveal("Delete preset $longName")
        check("compact row actions can be revealed with keyboard open") { reachable("Delete preset $longName") && keyboardVisible() }
        screenshot("guided-compact-keyboard-verified")
        shell("input keyevent KEYCODE_BACK")
        waitFor("compact keyboard dismissed") { !keyboardVisible() }
        check("compact footer remains above navigation") { reachable("Save current as preset") }
        reveal("Delete preset $longName")
        check("compact recording row actions are reachable") { reachable("Delete preset $longName") }
        screenshot("guided-compact-presets-verified")
        return "$passed compact keyboard workflow checks passed"
    }
}

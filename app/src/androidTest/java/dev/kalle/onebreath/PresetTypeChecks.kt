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
        val name = store.expectedMenuTitle()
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
    fun runExport(): String {
        require(Build.HARDWARE in setOf("ranchu", "goldfish"))
        for(sound in ChimeSound.entries) {
            val pcm = context.chimePcm(sound)
            check("decoded ${sound.key}") {
                if(sound == ChimeSound.OFF) pcm.isEmpty() else {
                    val header = context.resources.openRawResource(sound.resource!!).use { input ->
                        ByteArray(42).also { java.io.DataInputStream(input).readFully(it) }
                    }
                    pcm.any { it.toInt() != 0 } && (header.decodeToString(0,4) != "fLaC" ||
                        java.security.MessageDigest.getInstance("MD5").digest(pcm).contentEquals(header.copyOfRange(26,42)))
                }
            }
        }
        val destination = File(context.getExternalFilesDir(null), "export")
        destination.mkdirs()
        fun cursors() = store.preferences.all.filterKeys { it.startsWith("last_index:") || it.startsWith("last_sound:") }
        val before = cursors()
        val history = store.history.value
        fun render(name: String): File {
            val audio = MeditationAudio.capture(store)
            val file = File(destination, "$name.wav")
            kotlinx.coroutines.runBlocking {
                file.outputStream().buffered().use { out ->
                    audio.render(out, context::chimePcm) { timeline, stream ->
                        GuidedWav.writePcm(context, timeline, stream)
                    }
                }
            }
            return file
        }
        val timerFile = render("timer")
        check("timer export leaves live cursors untouched") { before == cursors() }
        val boundary = context.chimePcm(ChimeSound.DOUBLE)
        check("timer includes complete ending") { timerFile.length() == 44L + BELL_RATE * 1200 + boundary.size }
        main { store.loadPreset("together"); store.guidedPauseSeconds(17) }
        val plan = GuidedPlan.choose(store.currentConfiguration())!!
        val timeline = GuidedPlan.resolve(plan)
        main { store.session(TimerSession(durationMs = timeline.durationMs, status = TimerStatus.PAUSED,
            guidedAudioId = "together", guidedMixPlan = plan, remainingMs = 30_000)) }
        val paused = store.timer.value
        val guidedFile = render("guided")
        val cached = kotlinx.coroutines.runBlocking { GuidedWav.create(context, plan) }
        val identical = java.io.RandomAccessFile(guidedFile, "r").use { wav ->
            wav.seek(44L + boundary.size * 2)
            cached.inputStream().use { input ->
                require(input.skip(44) == 44L)
                val a = ByteArray(65536)
                val b = ByteArray(65536)
                while(true) {
                    val count = input.read(a)
                    if(count < 0) break
                    wav.readFully(b,0,count)
                    require(a.contentEquals(b))
                }
            }
            wav.filePointer + boundary.size * 2 == wav.length()
        }
        check("paused export contains same full PCM plus both bells") { identical }
        check("export keeps session, cue cursor and history") { paused == store.timer.value && history == store.history.value &&
            before == cursors() }
        main { store.loadPreset("guided-meditation") }
        runner.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        tap("Meditate")
        openTime()
        screenshot("audio-placement")
        tap("Download meditation audio")
        waitFor("document picker") { ui.rootInActiveWindow?.packageName?.toString()?.contains("documentsui") == true }
        screenshot("audio-destination")
        back()
        check("file picker cancel keeps the sheet and configuration") {
            node("Download meditation audio") != null && store.editingPreset.value == "guided-meditation"
        }
        tap("Download meditation audio")
        waitFor("document save button") { node("SAVE") != null || node("Save") != null }
        tap(if(node("SAVE") != null) "SAVE" else "Save")
        val export = (context.applicationContext as BreathApplication).export
        check("document provider wrote guided WAV") {
            node("Download meditation audio") != null && !export.status.value.busy && export.status.value.error == null &&
                shell("ls -l /sdcard/Download/").contains("Breath.wav")
        }
        return "$passed audio checks passed"
    }

    fun runStudio(): String {
        require(Build.HARDWARE in setOf("ranchu", "goldfish"))
        // SHA-256 of each delivered full WAV, including authored pauses and exact sound placements.
        val masters = listOf(
            Triple("breath-glen-a", "a", "10bc20cc5f4e0469ceb59d91f4163d033db65a8db688a9b5ebe3d69ce44b67ef"),
            Triple("breath-glen-a", "b", "5b5ba79cc0f2aa87171a3daeb221a78261f997961318b3fb8695f3b3253bff7a"),
            Triple("body-scan-glen-a", "a", "f3a374fdd3ccd50a124fd1f6e32487e25fa9c2f9c1bf03b99beda980f7d5875a"),
            Triple("body-scan-glen-a", "b", "ecc95e86a198e2d1e65def91236415bf2de72e3870b29015219d01536e8579f8"),
            Triple("vision", "a", "82ade3c6df74863f2a06ce4ceae5aa18d8ff784f6efcb8302be669de52164a5c"),
            Triple("vision", "b", "4c913ae78dbb839fe9c90f60eecfc4a6a8e4d342c4aacd0d5e304650463cd916"),
            Triple("sound", "a", "cd0cae70fc9410ac1c4e8946828f34ea98a194eaf23e3288f232dfaedbb9474e"),
            Triple("sound", "b", "5ccb2ccc4daa5ca6b2caf84075f48bfb3c7a574ee0c9331fd745934c7be57e28"),
            Triple("together", "a", "4a1ed39146bb203027ef3bae44571ec06b473e29b74f69b871faa36ef0869174"),
            Triple("together", "b", "3b33a0a0ed1b4cbe78e99c68bee2dc1653b5864357adcd50fc3079e693df7f36"),
        )
        for ((id, take, expected) in masters) {
            val practice = Studio[id]!!
            val plan = "studio-v1;" + id + ";" + practice.defaultSeconds + ";" + take.repeat(practice.gaps+1)
            val file = kotlinx.coroutines.runBlocking { GuidedWav.create(context, plan) }
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(actual == expected) { "Unexpected WAV for $id $take, $actual" }
            check("$id $take matches studio master") { true }
        }
        runner.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        tap("Meditate")
        check("eight starter presets") { store.presets.value.map { it.name } ==
            listOf("Default", "Breath", "Body Scan", "Vision", "Sound", "Split attention", "One at a Time", "Deep Breath") }
        menu()
        screenshot("studio-presets")
        tap("Load preset Breath")
        openTime()
        tap("Voice for Breath, Glen")
        check("only two narrators") { node("Choose voice Henry") != null && node("Choose voice Henry Mixed") == null }
        tap("Choose voice Henry")
        tap("Meditation type, Breath")
        screenshot("studio-types")
        tap("Choose type Body Scan")
        check("Henry still available for body") { node("Voice for Body Scan, Henry") != null }
        tap("Meditation type, Body Scan")
        tap("Choose type Sound")
        check("Sound uses Glen with no redundant menu") { store.guidedAudioId.value == "sound" && node("Voice for Sound, Glen") == null }
        tap("Close settings sheet")
        menu()
        tap("Load preset Sound")
        openTime()
        screenshot("studio-sound")
        tap("Close settings sheet")
        for (recording in listOf(GuidedMeditations.sound, GuidedMeditations.vision, GuidedMeditations.together,
                GuidedMeditations.defaultBreath, GuidedMeditations.defaultBodyScan)) {
            if (store.guidedAudioId.value != recording.id) {
                menu()
                tap("Load preset " + recording.title)
            }
            check(recording.title + " ready") { store.guidedAudioId.value == recording.id && store.currentConfiguration().durationMs == recording.durationMs }
            tap("Start meditation")
            check(recording.title + " media advances") {
                val t = store.timer.value
                t.status == TimerStatus.RUNNING && !t.waitingForAudio && t.remainingMs < t.durationMs - 400 &&
                    t.durationMs == recording.durationMs && GuidedPlan.validFor(t.guidedMixPlan, recording.id, t.durationMs)
            }
            if (recording == GuidedMeditations.sound) {
                val plan = store.timer.value.guidedMixPlan
                tap("Pause meditation")
                check("pause persists choices") { store.timer.value.status == TimerStatus.PAUSED && BreathStore(context).timer.value.guidedMixPlan == plan }
                val time = store.timer.value.remainingMs
                tap("Resume meditation")
                check("same mix resumes") { store.timer.value.let { it.guidedMixPlan == plan && it.remainingMs < time - 400 } }
            }
            tap("Stop meditation")
            waitFor("stop") { store.timer.value.status == TimerStatus.IDLE }
        }
        main { store.removePreset("sound") }
        check("deleted studio preset stays deleted") { BreathStore(context).presets.value.none { it.id == "sound" } }
        return "$passed studio checks passed"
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
        tap("Meditation type, Chimes"); screenshot("preset-types-choices"); tap("Choose type Breath")
        check("starter ID changes to guided without changing saved baseline") {
            store.editingPreset.value == null && GuidedMeditations.isBreath(store.guidedAudioId.value) &&
                store.presets.value.first { it.id == "default-timer" }.configuration == saved && store.timer.value.status == TimerStatus.IDLE
        }
        check("Breath shows paired controls and voice in same popup") {
            node("Average pause") != null && node("Amount of guidance") != null && node("Voice for Breath, Glen") != null
        }
        tap("Voice for Breath, Glen"); tap("Choose voice Henry")
        check("voice is a current setting independent of starter identity") { GuidedVoice.selected(store.currentConfiguration()) == GuidedVoice.HENRY }
        screenshot("preset-types-breath")
        tap("Meditation type, Breath"); tap("Choose type Body Scan")
        check("body scan retains Henry") { GuidedMeditations.isBodyScan(store.guidedAudioId.value) && node("Voice for Body Scan, Henry") != null }
        tap("Voice for Body Scan, Henry")
        check("body scan does not offer mixed narration") { node("Choose voice Henry Mixed") == null }
        tap("Choose voice Glen"); screenshot("preset-types-body")
        val body = store.currentConfiguration()
        tap("Close settings sheet"); menu()
        check("preset menu no longer contains voice choices") { node("Voice for Breath, Glen") == null && node("Choose voice Glen") == null }
        tap("Save as new preset"); text("Evening"); tap("Save")
        check("saved copy contains current type, voice and pause") { store.presets.value.last().configuration == body }
        menu(); tap("Load preset Default")
        check("loading returns to saved timer") { store.currentConfiguration() == saved }
        menu(); tap("Load preset Evening")
        check("loading copy keeps complete setup") { store.currentConfiguration() == body }
        menu()
        tap("Rename preset Breath"); tap("Delete preset Breath")
        check("starter deletion requires explicit confirmation") { store.presets.value.any { it.id == "guided-meditation" } && node("Keep") != null }
        tap("Keep")
        check("keeping starter preserves it") { store.presets.value.any { it.id == "guided-meditation" } }
        tap("Delete preset Breath"); screenshot("preset-types-delete"); tap("Delete")
        check("starter can be deleted") { store.presets.value.none { it.id == "guided-meditation" } }
        check("reconstruction never recreates deleted starter") { BreathStore(context).presets.value.none { it.id == "guided-meditation" } }
        tap("Undo deletion of Breath")
        check("undo restores starter at original position with both versions") { store.presets.value[1].id == "guided-meditation" }
        tap("Load preset Evening")
        val completions = store.history.value.values.sumOf { it.sessions }
        main { store.session(store.readySession().copy(status = TimerStatus.PAUSED)); store.meditationType(MeditationType.CHIMES) }
        check("type edit replaces paused checkpoint without completion or play") { store.timer.value.status == TimerStatus.IDLE && store.history.value.values.sumOf { it.sessions } == completions }
        val emptySetup = store.currentConfiguration()
        main { store.presets.value.map { it.id }.forEach(store::removePreset) }
        check("every preset can be deleted while controls remain intact") { store.presets.value.isEmpty() && store.editingPreset.value == null && store.currentConfiguration() == emptySetup }
        check("empty library and working setup survive reconstruction") { BreathStore(context).let { it.presets.value.isEmpty() && it.editingPreset.value == null && it.currentConfiguration() == emptySetup } }
        openTime(); tap("Meditation type, Chimes"); tap("Choose type Breath")
        check("empty library can recreate guided practice using type") { GuidedMeditations.isBreath(store.guidedAudioId.value) && store.presets.value.isEmpty() }
        tap("Close settings sheet"); menu(); tap("Save as new preset"); text("Quiet"); tap("Save")
        check("save can rebuild library after deleting everything") { store.presets.value.single().current.guidedAudioId == store.guidedAudioId.value }
        // Actual keyboard + small display checks use the live rendered editor.
        shell("settings put secure show_ime_with_hard_keyboard 1")
        shell("wm size 864x1536"); shell("wm density 384"); shell("settings put system font_scale 1.3"); Thread.sleep(1200)
        openTime(); screenshot("preset-types-compact")
        tap("Rename preset Quiet"); text("A long quiet practice for the evening")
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

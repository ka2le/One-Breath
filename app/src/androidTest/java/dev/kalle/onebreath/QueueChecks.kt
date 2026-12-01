package dev.kalle.onebreath

import android.app.Instrumentation
import android.media.AudioAttributes
import android.media.AudioManager
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.FileInputStream

/** Real touch-boundary and persistence regressions on a disposable emulator. */
class QueueChecks(private val runner: Instrumentation) {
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
        var item = find(node(label)) { it.text?.toString() == value.toString() } ?: error("$value in $label")
        while (!item.isClickable) item = item.parent ?: error("No wheel action")
        require(item.performAction(AccessibilityNodeInfo.ACTION_CLICK)); Thread.sleep(500)
    }
    private fun drag(source: String, target: String, after: Boolean = false, cancel: Boolean = false) {
        seek(source); seek(target)
        val a = bounds(source); val b = bounds(target)
        runner.sendStatus(0,Bundle().apply {putString("stream","DRAG $source $a to $target $b\n")})
        val x = a.centerX().toFloat(); val y = a.centerY().toFloat()
        val endY = if(after) b.bottom - 4f else b.top + 4f
        val down = SystemClock.uptimeMillis()
        for(i in 0..24) {
            val action = if(i==0) MotionEvent.ACTION_DOWN else if(i==24) {
                if(cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
            } else MotionEvent.ACTION_MOVE
            val event = MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y+(endY-y)*i/24,0)
            event.source=InputDevice.SOURCE_TOUCHSCREEN; ui.injectInputEvent(event,true); event.recycle(); Thread.sleep(25)
            if(i==12) screenshot("chime-queues-drag")
        }
        Thread.sleep(700)
    }
    private fun playing() = context.getSystemService(AudioManager::class.java).activePlaybackConfigurations.any { it.audioAttributes.usage==AudioAttributes.USAGE_ALARM }
    fun runScroll(): String {
        main {
            store.enable(false); AppPauseService.reconcile(context); store.chimeEvent(ChimeEvent.START)
            store.chimes(ChimeEvent.entries.associateWith { ChimeCue(ChimeSound.OFF) }+
                (ChimeEvent.START to ChimeCue(List(12) { if(it==0) ChimeSound.GONG else ChimeSound.WOOD })))
        }
        shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000")
        waitFor("app ready") { node("Settings")!=null }
        tap("Settings"); tap("Chimes")
        waitFor("long queue") { node("Move Start Gong 1")!=null }
        val a=bounds("Move Start Gong 1")
        val x=a.centerX().toFloat(); val y=a.centerY().toFloat()
        val bottom=context.resources.displayMetrics.heightPixels-65*density
        val down=SystemClock.uptimeMillis()
        fun inject(action: Int, at: Float) {
            val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,at,0)
            e.source=InputDevice.SOURCE_TOUCHSCREEN; ui.injectInputEvent(e,true); e.recycle()
        }
        inject(MotionEvent.ACTION_DOWN,y)
        for(step in 1..20) {inject(MotionEvent.ACTION_MOVE,y+(bottom-y)*step/20); Thread.sleep(25)}
        repeat(35) { inject(MotionEvent.ACTION_MOVE,bottom); Thread.sleep(100) }
        screenshot("chime-queues-edge-scroll")
        inject(MotionEvent.ACTION_UP,bottom)
        waitFor("offscreen drop saved") {store.chimes.value.getValue(ChimeEvent.END).queue==listOf(ChimeSound.GONG)}
        check("drag edge-scroll reaches an offscreen section and transfers one occurrence") {store.chimes.value.getValue(ChimeEvent.START).queue.size==11}
        tap("Close settings sheet")
        return "$passed Android queue edge-scroll checks passed\n"
    }
    fun runPlayback(): String {
        main {
            store.enable(false); store.stopBlockAll(); AppPauseService.reconcile(context)
            MeditationService.command(context,MeditationService.STOP)
            store.chimes(ChimeEvent.entries.associateWith { ChimeCue(listOf(ChimeSound.WOOD,ChimeSound.WOOD,ChimeSound.GONG)) })
            store.duration(1); store.intervalSeconds(0); store.chimeEvent(ChimeEvent.START)
        }
        for(index in 0..2) {
            main { MeditationService.command(context,MeditationService.START) }
            waitFor("actual start slot $index") {store.preferences.getInt("last_index:start",-1)==index && playing()}
            check("service dispatches duplicate-aware slot $index") {store.preferences.getString("last_sound:start",null)==if(index<2) "wood" else "gong"}
            if(index<2) {
                main {MeditationService.command(context,MeditationService.STOP)}
                waitFor("stopped") {store.timer.value.status==TimerStatus.IDLE && !playing()}
            }
        }
        shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000")
        waitFor("app ready") {node("Settings")!=null}
        tap("Settings"); tap("Chimes")
        check("row previews disabled while running") {node("Play Start Wood 1")?.isEnabled==false}
        tap("Add Interval chime")
        check("chooser previews disabled while running") {node("Preview sound Gong")?.isEnabled==false}
        choose("Add Bowl to Interval")
        check("running timer accepts saved edits for next cue") {store.timer.value.status==TimerStatus.RUNNING && store.chimes.value.getValue(ChimeEvent.INTERVAL).queue.last()==ChimeSound.BOWL}
        tap("Close settings sheet")
        val previousVibrations=shell("dumpsys vibrator_manager")
        main {
            val entries=List(3) {ChimeStep(ChimeSound.WOOD)}+ChimeStep(vibration=ChimeVibration.WAVE)
            store.chimes(store.chimes.value+(ChimeEvent.INTERVAL to ChimeCue(entries)))
            store.session(TimerSession(durationMs=9000,intervalMs=1000).start(SystemClock.elapsedRealtime()))
            MeditationService.command(context,MeditationService.RESUME)
        }
        waitFor("fourth interval slot is vibration-only") {store.preferences.getInt("last_index:interval",-1)==3 && !playing()}
        val fourthWasSilent=store.preferences.getString("last_sound:interval",null)=="off"
        main {MeditationService.command(context,MeditationService.STOP)}
        waitFor("actual interval vibration record") {
            shell("dumpsys vibrator_manager").lineSequence().any {it.contains("usage: ALARM") && it.contains("dev.kalle.onebreath") && !previousVibrations.contains(it)}
        }
        check("fourth interval dispatches vibration with no audio") {fourthWasSilent}
        main {MeditationService.command(context,MeditationService.STOP); store.chimeEvent(ChimeEvent.INTERVAL)}
        waitFor("playback cleanup") {store.timer.value.status==TimerStatus.IDLE && !playing()}
        main {
            store.chimes(store.chimes.value+(ChimeEvent.START to defaultCue(ChimeEvent.START))+(ChimeEvent.END to defaultCue(ChimeEvent.END)))
            store.chimeEvent(ChimeEvent.START)
        }
        tap("Settings"); tap("Chimes")
        waitFor("mixed sequence visible") {node("Play Interval Wave vibration 4")!=null}
        screenshot("mixed-cues-normal")
        tap("Add Interval chime"); tap("Add vibrations")
        screenshot("mixed-vibration-picker")
        tap("Back to chime list"); tap("Close settings sheet")
        return "$passed Android queue playback checks passed\n"
    }
    fun run(): String {
        main {
            store.enable(false); store.stopBlockAll(); AppPauseService.reconcile(context)
            MeditationService.command(context,MeditationService.STOP)
            store.session(TimerSession()); store.chimeEvent(ChimeEvent.START)
            store.chimes(ChimeEvent.entries.associateWith(::defaultCue))
        }
        shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000")
        waitFor("app ready") { node("Settings")!=null }
        tap("Settings"); tap("Chimes")
        waitFor("all three sections") { node("Add Start chime")!=null && node("Add Interval chime")!=null && node("Add End chime")!=null }
        check("all three ordered sections visible together") { bounds("Add Start chime").top < bounds("Add Interval chime").top && bounds("Add Interval chime").top < bounds("Add End chime").top }
        val top = bounds("Close settings sheet").top
        val statusBar = context.resources.getIdentifier("status_bar_height","dimen","android").let { if(it==0) 0 else context.resources.getDimensionPixelSize(it) }
        check("real outside strip below status bar") { top >= statusBar+24*density-1 }
        check("no tab or save confirmation") { node("Start chime")==null && node("Save chimes")==null }
        screenshot("chime-queues-normal")
        tap("Add Interval chime")
        check("adding remembers the section") { BreathStore(context).chimeEvent.value==ChimeEvent.INTERVAL }
        choose("Preview sound Bowl"); waitFor("preview playing") { playing() }
        check("preview does not consume rotation") { !store.preferences.contains("last_index:interval") }
        choose("Add Bowl to Interval")
        waitFor("added row") { node("Play Interval Bowl 2")!=null && !playing() }
        check("selection adds and saves immediately") { BreathStore(context).chimes.value.getValue(ChimeEvent.INTERVAL).queue==listOf(ChimeSound.CHIME,ChimeSound.BOWL) }
        tap("Add Interval chime"); choose("Add Bowl to Interval")
        check("same sound can be added twice") { BreathStore(context).chimes.value.getValue(ChimeEvent.INTERVAL).queue==listOf(ChimeSound.CHIME,ChimeSound.BOWL,ChimeSound.BOWL) }
        screenshot("chime-queues-duplicates")
        tap("Play Interval Bowl 2"); waitFor("row playback") { playing() }
        tap("Stop Interval Bowl 2"); waitFor("row stopped") { !playing() }
        check("row has working Play and Stop") { node("Play Interval Bowl 2")!=null }
        tap("Remove Interval Bowl 2")
        check("remove deletes only one duplicate") { store.chimes.value.getValue(ChimeEvent.INTERVAL).queue==listOf(ChimeSound.CHIME,ChimeSound.BOWL) }
        tap("Add Interval chime"); choose("Add Bowl to Interval")
        drag("Move Interval Bowl 3","Move Interval Chime 1")
        waitFor("reordered") { store.chimes.value.getValue(ChimeEvent.INTERVAL).queue==listOf(ChimeSound.BOWL,ChimeSound.CHIME,ChimeSound.BOWL) }
        check("touch drag reorders within section") { BreathStore(context).chimes.value.getValue(ChimeEvent.INTERVAL).queue==listOf(ChimeSound.BOWL,ChimeSound.CHIME,ChimeSound.BOWL) }
        drag("Move Interval Bowl 1","Move Start Chime 1")
        waitFor("cross-section move") { store.chimes.value.getValue(ChimeEvent.START).queue==listOf(ChimeSound.BOWL,ChimeSound.CHIME) }
        check("touch drag moves between sections without copying") { store.chimes.value.getValue(ChimeEvent.INTERVAL).queue==listOf(ChimeSound.CHIME,ChimeSound.BOWL) }
        val before=store.chimes.value
        drag("Move Start Bowl 1","Move Start Chime 2",after=true,cancel=true)
        check("cancelled drag changes nothing") { store.chimes.value==before }
        tap("Remove End Double 1")
        check("last removal makes section silent") { node("End sound Off")!=null && store.chimes.value.getValue(ChimeEvent.END).queue.isEmpty() }
        drag("Move Start Bowl 1","End sound Off")
        waitFor("move into empty section") { store.chimes.value.getValue(ChimeEvent.END).queue==listOf(ChimeSound.BOWL) }
        check("empty section accepts drag") { store.chimes.value.getValue(ChimeEvent.START).queue==listOf(ChimeSound.CHIME) }
        screenshot("chime-queues-moved")
        // Exercise the accessible alternative without relying on drag gestures.
        val row=node("Interval chime Bowl, item 2") ?: error("row")
        val action=row.actionList.firstOrNull { it.label?.toString()=="Move earlier" } ?: error("move action")
        require(row.performAction(action.id)); Thread.sleep(500)
        check("accessible reorder applies immediately") { store.chimes.value.getValue(ChimeEvent.INTERVAL).queue==listOf(ChimeSound.BOWL,ChimeSound.CHIME) }
        tap("Add Interval chime"); choose("Add Bowl to Interval")
        tap("Add Interval chime"); tap("Add vibrations"); tap("Preview vibration Wave")
        tap("Add Wave vibration to Interval")
        check("fourth entry can be a vibration") {store.chimes.value.getValue(ChimeEvent.INTERVAL).entries[3]==ChimeStep(vibration=ChimeVibration.WAVE)}
        tap("Play Interval Wave vibration 4")
        tap("Remove Interval Wave vibration 4")
        check("vibration occurrence removes independently") {store.chimes.value.getValue(ChimeEvent.INTERVAL).entries.size==3}
        tap("Add Interval chime"); tap("Add vibrations"); tap("Add Single vibration to Interval")
        tap("Add Interval chime"); tap("Add vibrations"); tap("Add Single vibration to Interval")
        check("vibration duplicates persist") {BreathStore(context).chimes.value.getValue(ChimeEvent.INTERVAL).entries.takeLast(2)==List(2) {ChimeStep(vibration=ChimeVibration.SINGLE)}}
        drag("Move Interval Single vibration 5","Move End Bowl 1")
        waitFor("vibration moved") {store.chimes.value.getValue(ChimeEvent.END).entries.first()==ChimeStep(vibration=ChimeVibration.SINGLE)}
        check("vibration drag transfers between sections") {store.chimes.value.getValue(ChimeEvent.INTERVAL).entries.size==4}
        tap("Add Interval chime")
        choose("Preview sound Gong"); waitFor("gong preview") { playing() }
        back()
        waitFor("Back returns from chooser") { node("Add Interval chime")!=null && !playing() }
        check("chooser Back keeps list and stops preview") { node("Add Start chime")!=null }
        tap("Add Interval chime")
        choose("Add Wind-chime sparkle to Interval")
        check("last available sound can be added") { store.chimes.value.getValue(ChimeEvent.INTERVAL).queue.last()==ChimeSound.WIND_CHIMES }
        tap("Add Interval chime")
        val handleTop=bounds("Close settings sheet").top
        val h=context.resources.displayMetrics.heightPixels.toFloat()
        repeat(6) { touch(80*density,h-100*density,handleTop+130*density) }
        check("chooser bottom scrolling never drags sheet") { bounds("Close settings sheet").top==handleTop }
        repeat(8) { touch(80*density,handleTop+140*density,h-100*density) }
        check("chooser top scrolling never drags sheet") { bounds("Close settings sheet").top==handleTop && node("Add Chime to Interval")!=null }
        screenshot("chime-chooser-normal")
        tap("Back to chime list")
        val handle=bounds("Close settings sheet")
        touch(handle.centerX().toFloat(),handle.centerY().toFloat(),handle.centerY()+20*density)
        check("short handle drag settles back") { bounds("Close settings sheet").top==top }
        touch(handle.centerX().toFloat(),handle.centerY().toFloat(),handle.centerY()+140*density)
        waitFor("handle dismissal") { node("Add Interval chime")==null }
        check("handle dismissal keeps queues") { BreathStore(context).chimes.value==store.chimes.value }
        tap("Settings"); tap("Chimes")
        waitFor("reopened queues") { node("Add Interval chime")!=null }
        check("reopening remembers last edited section") { store.chimeEvent.value==ChimeEvent.INTERVAL }
        val outsideY=bounds("Close settings sheet").top-12*density
        touch(20*density,outsideY,outsideY)
        waitFor("outside dismissal") { node("Add Interval chime")==null }
        check("outside dismissal keeps queues") { BreathStore(context).chimes.value==store.chimes.value }
        tap("Settings"); tap("Chimes")
        waitFor("queues reopened") { node("Add Interval chime")!=null }
        val font=shell("settings get system font_scale").trim()
        try {
            shell("wm size 864x1536"); shell("settings put system font_scale 1.3"); Thread.sleep(1800)
            waitFor("compact queues") { node("Add Interval chime")!=null }
            screenshot("chime-queues-compact")
            tap("Add Interval chime"); choose("Preview sound Two tones, a fifth apart")
            screenshot("chime-chooser-compact")
            tap("Back to chime list")
            seek("Remove End Bowl 2"); screenshot("chime-queues-compact-end")
            check("compact end controls reachable") { node("Play End Bowl 2")!=null && node("Remove End Bowl 2")!=null }
        } finally { shell("wm size reset"); shell("settings put system font_scale $font"); Thread.sleep(1200) }
        tap("Close settings sheet")
        // Save/read bounded slot positions across recreated stores, including adjacent duplicates.
        main {
            store.chimes(ChimeEvent.entries.associateWith { ChimeCue(listOf(ChimeSound.WOOD,ChimeSound.WOOD,ChimeSound.GONG)) })
            check("first duplicate slot") { store.nextChime(ChimeEvent.START).sound==ChimeSound.WOOD }
            check("second duplicate slot after store recreation") { BreathStore(context).nextChime(ChimeEvent.START).sound==ChimeSound.WOOD }
            check("rotation advances beyond duplicates") { BreathStore(context).nextChime(ChimeEvent.START).sound==ChimeSound.GONG }
            store.chimeEvent(ChimeEvent.INTERVAL)
        }
        return "$passed Android chime-queue checks passed\n"
    }
}

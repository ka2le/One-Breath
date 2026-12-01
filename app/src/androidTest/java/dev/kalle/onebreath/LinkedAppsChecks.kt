package dev.kalle.onebreath

import android.app.Instrumentation
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.FileInputStream
import java.time.LocalDate

/** Disposable-emulator UI, persistence and real transition coverage for shared rules. */
class LinkedAppsChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private var passed = 0
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun check(name: String, condition: () -> Boolean) {
        require(condition()) {name}; passed++
        runner.sendStatus(0,Bundle().apply {putString("stream","PASS $name\n")})
    }
    private fun waitFor(name: String, condition: () -> Boolean) {
        val until=SystemClock.elapsedRealtime()+20000
        while(SystemClock.elapsedRealtime()<until) {if(condition()) return; Thread.sleep(150)}
        error("Timed out: $name")
    }
    private fun find(root: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if(root==null) return null
        if(root.isVisibleToUser && predicate(root)) return root
        for(i in 0 until root.childCount) find(root.getChild(i),predicate)?.let {return it}
        return null
    }
    private fun node(label: String): AccessibilityNodeInfo? {
        ui.clearCache()
        return find(ui.rootInActiveWindow) {it.contentDescription?.toString()==label ||
            (it.contentDescription.isNullOrEmpty() && it.text?.toString()==label)}
    }
    private fun tap(label: String) {
        waitFor(label) {node(label)!=null}
        var item=node(label)
        while(item!=null && !item.isClickable) item=item.parent
        require(item?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true) {"Cannot tap $label"}
        Thread.sleep(450)
    }
    private fun back() {shell("input keyevent KEYCODE_BACK"); Thread.sleep(500)}
    private fun bounds(label: String): Rect {
        waitFor(label) {node(label)!=null}
        return Rect().also {(node(label) ?: error(label)).getBoundsInScreen(it)}
    }
    private fun screenshot(name: String) {
        Thread.sleep(400)
        val bitmap=ui.takeScreenshot() ?: error("No screenshot")
        java.io.File(context.getExternalFilesDir(null),"$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
        }
        bitmap.recycle()
    }
    private fun search(text: String) {
        val field=find(ui.rootInActiveWindow) {it.isEditable} ?: error("Search")
        require(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
        }))
        Thread.sleep(350)
    }
    private fun open(pkg: String) {
        val intent=context.packageManager.getLaunchIntentForPackage(pkg) ?: error(pkg)
        shell("am start -n ${intent.component!!.flattenToString()}")
        Thread.sleep(1200)
    }
    private fun todayOpens()=store.history.value[LocalDate.now()]?.opens ?: 0

    fun runLayout(): String {
        val apps=installedApps(context)
        val source=apps.first {it.label=="Chrome"}
        main {
            store.enable(false); store.stopBlockAll(); AppPauseService.reconcile(context)
            store.selected.value.toList().forEach(store::select)
            listOf("Chrome","Calendar","Clock","Camera").forEach {name -> store.select(apps.first {it.label==name}.packageName)}
            store.saveAppSettings(source.packageName,BlockingMode.USAGE_LIMITS,10,10,5,10,false)
        }
        shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000")
        tap("Chrome settings")
        check("compact link and Remove do not overlap") {bounds("Link apps").right<=bounds("Remove").left}
        check("compact link remains 48dp") {bounds("Link apps").height()>=48*context.resources.displayMetrics.density-1}
        screenshot("linked-compact-editor")
        tap("Link apps")
        check("compact blocked section before other apps") {bounds("Blocked apps").top<bounds("Other apps").top}
        check("compact Back and info remain 48dp") {bounds("Back to app settings").height()>=48*context.resources.displayMetrics.density-1 && bounds("About linked apps").height()>=48*context.resources.displayMetrics.density-1}
        screenshot("linked-compact-picker")
        tap("Link Calendar"); tap("Link Clock")
        check("compact multiple selection immediately saved") {BreathStore(context).linkedMembers(source.packageName).size==3}
        screenshot("linked-compact-selected")
        search("com.google.android.calendar")
        check("package search retains checked result") {node("Unlink Calendar")!=null && node("Link Camera")==null}
        val field=find(ui.rootInActiveWindow) {it.isEditable} ?: error("Search")
        field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        Thread.sleep(1000)
        check("keyboard keeps selector controls visible") {node("Back to app settings")!=null && node("Unlink Calendar")!=null}
        screenshot("linked-compact-keyboard")
        back()
        if(node("Back to app settings")==null) {tap("Chrome settings"); tap("Link apps")}
        tap("About linked apps")
        screenshot("linked-compact-info")
        check("info scrolls on compact screen") {find(ui.rootInActiveWindow) {it.isScrollable}!=null}
        tap("About linked apps")
        tap("Back to app settings")
        check("picker back returns to editor with linked state") {node("Link apps")!=null && store.linkedMembers(source.packageName).size==3}
        back(); tap("Chrome settings"); tap("Link apps")
        check("compact links survive dismissal") {node("Unlink Clock")!=null && node("Unlink Calendar")!=null}
        return "$passed Android linked-app layout checks passed\n"
    }

    fun run(): String {
        val apps=installedApps(context)
        val a=apps.first {it.label=="Chrome"}
        val b=apps.first {it.label=="Calendar"}
        val c=apps.first {it.label=="Clock"}
        val runtimeOther=apps.first {it.label=="Camera"}.packageName
        val ap=a.packageName; val bp=b.packageName; val cp=c.packageName
        main {
            store.enable(false); store.stopBlockAll(); AppPauseService.reconcile(context)
            store.selected.value.toList().forEach(store::select)
            store.select(ap); store.select(bp)
            store.saveAppSettings(ap,BlockingMode.USAGE_LIMITS,5,7,2,10,false)
            store.saveAppSettings(bp,BlockingMode.USAGE_LIMITS,8,20,3,30,true)
            store.recordOpen(ap); store.recordOpen(ap); store.recordOpen(bp)
        }
        val historyBefore=todayOpens()
        shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000")
        tap("Chrome settings")
        check("link action sits beside app icon before Remove") {bounds("Link apps").right<bounds("Remove").left}
        check("link action has 48dp target") {bounds("Link apps").height()>=48*context.resources.displayMetrics.density-1}
        screenshot("linked-rule-before")
        tap("Link apps")
        check("other blocked apps appear before remaining apps") {bounds("Blocked apps").top<bounds("Other apps").top}
        screenshot("linked-picker-before")
        tap("Link Calendar")
        check("link combines existing daily counts on both tiles") {store.usage(ap).opens==3 && store.usage(bp).opens==3}
        check("link takes editor usage values and independent repeat values") {
            store.usage(bp).allowed==5 && store.unlockMinutes.value[bp]==7 && store.repeatMax(bp)==2 && store.repeatMinutes(bp)==10 && store.taskUnlock.value[bp]==false
        }
        check("link changes no History total") {todayOpens()==historyBefore}
        check("chosen link has checkbox state") {
            var item=node("Unlink Calendar")
            while(item!=null && !item.isCheckable) item=item.parent
            item?.isChecked==true
        }
        search("clo")
        check("search filters labels") {node("Link Clock")!=null && node("Link Calendar")==null}
        tap("Link Clock")
        check("linking an unblocked app selects it") {cp in store.selected.value && store.linkedMembers(ap)==setOf(ap,bp,cp)}
        tap("Clear search")
        screenshot("linked-picker-selected")
        tap("Back to app settings")
        check("group shows shared count in rule editor") {node("Today: 3/5")!=null}
        screenshot("linked-rule-normal")
        back(); tap("Calendar settings"); tap("Repeat opens"); tap("2 opens per 10 minutes")
        check("editing other member changes whole group mode") {listOf(ap,bp,cp).all {store.mode(it)==BlockingMode.REPEAT_OPENS && store.repeatMax(it)==2 && store.repeatMinutes(it)==10}}
        tap("Task unlock")
        check("Task unlock is shared") {listOf(ap,bp,cp).all {store.taskUnlock.value[it]==true}}
        tap("Task unlock")
        back()
        main {store.recordRepeatOpen(ap); store.recordRepeatOpen(bp)}
        check("different apps fill one repeat bucket through maximum") {store.repeatUsage(ap).opens==2 && store.repeatUsage(bp).opens==2 && !store.repeatShouldPause(cp)}
        val start=store.repeatWindows.value.values.single().start
        main {store.recordRepeatOpen(cp)}
        check("third app exceeds shared repeat maximum") {listOf(ap,bp,cp).all {store.repeatShouldPause(it) && store.repeatUsage(it).opens==3}}
        check("combined visits are counted once in History") {todayOpens()==historyBefore+3}
        check("attempt alone does not mark day over limit") {store.history.value[LocalDate.now()]?.limitExceeded!=true}
        main {store.approveRepeatOpen(bp); store.recordRepeatOpen(ap)}
        check("approval ignores whole group without extending original window") {
            store.repeatWindows.value.values.single().let {it.start==start && it.count==4 && it.ignored} && listOf(ap,bp,cp).none {store.repeatShouldPause(it)}
        }
        check("approval marks over-limit outcome and adds no second visit") {store.history.value[LocalDate.now()]?.limitExceeded==true && todayOpens()==historyBefore+4}
        check("shared rules counts and ignore survive recreation") {
            val restored=BreathStore(context)
            restored.linkedMembers(bp)==setOf(ap,bp,cp) && restored.repeatUsage(cp).opens==4 && !restored.repeatShouldPause(ap) && restored.usage(cp).opens==3
        }
        check("one repeat aggregate persisted per group") {store.preferences.all.keys.count {it.startsWith("repeat_window:")}==1}
        main {store.unlinkApp(ap)}
        check("unlink retains remaining bucket and detaches only selected member") {
            store.linkedMembers(bp)==setOf(bp,cp) && store.repeatUsage(bp).opens==4 && store.repeatUsage(ap).opens==0 && store.usage(ap).opens==2 && store.usage(bp).opens==1
        }
        check("unlink preserves settings and History") {store.repeatMax(ap)==2 && todayOpens()==historyBefore+4}
        main {store.recordRepeatOpen(ap)}
        check("detached repeat rule starts independent bucket") {store.repeatUsage(ap).opens==1 && store.repeatUsage(bp).opens==4}
        main {store.linkApp(bp,ap)}
        check("joining groups merges current buckets without changing History") {store.repeatUsage(ap).opens==5 && store.repeatWindows.value.values.single().start==start && todayOpens()==historyBefore+5}
        main {store.expireRepeatWindows(start+600000)}
        check("exact expiry removes shared bucket") {store.repeatWindows.value.isEmpty()}
        main {
            store.saveAppSettings(cp,BlockingMode.USAGE_LIMITS,5,1,2,10,false)
            store.unlock(bp,SystemClock.elapsedRealtime())
        }
        check("usage mode retained independent pair across shared mode changes") {listOf(ap,bp,cp).all {store.usage(it).allowed==5 && store.repeatMax(it)==2}}
        check("usage approval window unlocks every member") {store.unlockedPackages(SystemClock.elapsedRealtime()).containsAll(setOf(ap,bp,cp))}
        check("shared usage deadline survives recreation") {BreathStore(context).unlockedPackages(SystemClock.elapsedRealtime()).containsAll(setOf(ap,bp,cp))}
        main {store.select(ap)}
        check("removing member preserves remaining shared unlock") {ap !in store.selected.value && store.linkedMembers(bp)==setOf(bp,cp) && store.unlockedPackages(SystemClock.elapsedRealtime()).containsAll(setOf(bp,cp))}
        main {store.select(ap); store.linkApp(bp,ap)}
        check("readding and relinking preserves daily contributions") {store.usage(ap).opens==3 && store.usage(bp).opens==3}
        main {
            store.linkApp(ap,runtimeOther)
            store.saveAppSettings(ap,BlockingMode.REPEAT_OPENS,5,7,2,10,false)
            store.enable(true)
        }
        shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
        shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
        main {AppPauseService.reconcile(context)}
        waitFor("monitor running") {AppPauseService.running.value}
        shell("input keyevent KEYCODE_HOME"); Thread.sleep(700)
        open(cp)
        waitFor("first actual group visit") {store.repeatUsage(cp).opens==1}
        check("first group visit passes") {node("Not now")==null}
        open(runtimeOther)
        waitFor("second actual group visit") {store.repeatUsage(ap).opens==2}
        check("second app passes at shared maximum") {node("Not now")==null}
        open(cp)
        waitFor("third shared visit pause") {node("Not now")!=null}
        check("pause displays shared counter") {store.repeatUsage(ap).opens>2 && node("10min: ${store.repeatUsage(ap).counter}")!=null && node("Maximum reached")!=null}
        screenshot("linked-repeat-pause")
        tap("Not now")
        check("declining leaves shared repeat rule enforced") {store.repeatShouldPause(ap)}
        open(runtimeOther)
        waitFor("fourth shared visit pause") {node("Not now")!=null}
        tap("Open App")
        waitFor("shared approval dismissed cover") {node("Not now")==null}
        val approvedCount=store.repeatUsage(ap).opens
        open(cp)
        waitFor("ignored group return still counts") {store.repeatUsage(ap).opens==approvedCount+1}
        check("approval bypass applies to another app") {node("Not now")==null && !store.repeatShouldPause(cp)}
        val usageBefore=store.usage(ap).opens
        val historyBeforeUsage=todayOpens()
        main {store.saveAppSettings(ap,BlockingMode.USAGE_LIMITS,5,7,2,10,false)}
        shell("input keyevent KEYCODE_HOME"); Thread.sleep(700)
        open(runtimeOther)
        waitFor("usage group pause") {node("Not now")!=null}
        tap("Not now")
        check("declining usage group does not count") {store.usage(ap).opens==usageBefore && todayOpens()==historyBeforeUsage}
        open(cp)
        waitFor("usage group prompt on other member") {node("Not now")!=null}
        tap("Open App")
        waitFor("usage approval closes prompt") {node("Not now")==null}
        check("usage approval increments shared total and History once") {store.usage(ap).opens==usageBefore+1 && store.usage(cp).opens==usageBefore+1 && todayOpens()==historyBeforeUsage+1}
        open(runtimeOther)
        check("actual shared usage unlock bypasses another app without count") {node("Not now")==null && store.usage(ap).opens==usageBefore+1}
        main {store.enable(false); AppPauseService.reconcile(context); store.select(runtimeOther)}
        shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000")
        tap("Chrome settings"); tap("Link apps")
        tap("Unlink Calendar")
        check("UI unlink takes effect immediately") {store.linkedMembers(ap)==setOf(ap,cp) && store.linkedMembers(bp)==setOf(bp)}
        tap("Back to app settings"); back(); tap("Chrome settings"); tap("Link apps")
        check("UI unlink survives dismissal and recreation") {node("Link Calendar")!=null && BreathStore(context).linkedMembers(bp)==setOf(bp)}
        tap("Link Calendar"); tap("Back to app settings")
        screenshot("linked-rule-final")
        return "$passed Android linked-app checks passed\n"
    }
}

package dev.kalle.onebreath

import android.app.*
import android.content.Intent
import android.graphics.Rect
import android.os.*
import android.view.accessibility.AccessibilityNodeInfo
import java.io.FileInputStream
import java.time.LocalDate

/** Focused disposable-emulator checks using real notifications, UI and AlarmManager. */
class ReminderChecks(private val runner: Instrumentation) {
    private val context get() = runner.targetContext
    private val store get() = context.breathStore
    private val ui get() = runner.uiAutomation
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    private var passed = 0
    private fun main(block: () -> Unit) = runner.runOnMainSync(block)
    private fun shell(command: String) = ui.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    private fun check(name: String, condition: () -> Boolean) {
        require(condition()) { name }
        passed++
        runner.sendStatus(0, Bundle().apply { putString("stream", "PASS $name\n") })
    }
    private fun waitFor(name: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 15000
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) { check(name) { true }; return }
            Thread.sleep(150)
        }
        error("Timed out: $name")
    }
    private fun find(label: String, root: AccessibilityNodeInfo? = ui.rootInActiveWindow): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.isVisibleToUser && (root.contentDescription?.toString() == label ||
                (root.contentDescription.isNullOrEmpty() && root.text?.toString() == label))) return root
        for (i in 0 until root.childCount) find(label, root.getChild(i))?.let { return it }
        return null
    }
    private fun node(label: String): AccessibilityNodeInfo? { ui.clearCache(); return find(label) }
    private fun tap(label: String) {
        waitFor("visible $label") { node(label) != null }
        var current = node(label)
        while (current != null && !current.isClickable) current = current.parent
        require(current?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Cannot tap $label" }
        Thread.sleep(350)
    }
    private fun wheel(label: String, number: String) {
        val parent = node(label) ?: error(label)
        var child = find(number, parent) ?: error("$number in $label")
        while (!child.isClickable) child = child.parent ?: error("No wheel item action")
        require(child.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        Thread.sleep(350)
    }
    private fun screenshot(name: String) {
        Thread.sleep(500)
        val bitmap = ui.takeScreenshot() ?: error("No screenshot")
        java.io.File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }
    private fun launch() {
        shell("cmd statusbar collapse")
        shell("am start -n dev.kalle.onebreath/.MainActivity -f 0x34000000")
        waitFor("app ready") { node("Settings") != null }
        tap("Settings"); tap("Reminders")
        waitFor("reminder list ready") { node("Add reminder") != null }
    }
    private fun reminderRecords() = notifications.activeNotifications.filter { it.tag?.startsWith("meditation_reminder:") == true }
    private fun due(rules: List<MeditationReminder>) {
        main {
            rules.forEach { store.saveReminder(it) }
            val at = System.currentTimeMillis() - 1000
            store.preferences.edit().apply {
                rules.forEach { putLong("reminder_next:${it.id}", at); remove("reminder_considered:${it.id}") }
                putLong("reminder_alarm", at)
            }.commit()
            ReminderNotifications.deliver(context, at)
        }
    }
    fun run(layoutOnly: Boolean): String {
        check("platform foreground-start rejection is handled") {
            !tryForegroundServiceStart("Regression check") { throw ForegroundServiceStartNotAllowedException("Denied restart") }
        }
        check("revoked foreground permission is handled") {
            !tryForegroundServiceStart("Regression check") { throw SecurityException("Revoked") }
        }
        check("unrelated programming errors are not hidden") {
            runCatching { tryForegroundServiceStart("Regression check") { error("Unexpected bug") } }.exceptionOrNull() is IllegalStateException
        }
        main {
            store.enable(false); store.stopBlockAll()
            MeditationService.command(context, MeditationService.STOP)
            AppPauseService.reconcile(context)
            store.reminders.value.toList().forEach { store.removeReminder(it.id) }
        }
        if (layoutOnly) {
            main { listOf(MeditationReminder("layout-a", 0, 8, 30), MeditationReminder("layout-b", 0, 20, 0),
                MeditationReminder("layout-c", 3, 20, 0, false)).forEach(store::saveReminder) }
            launch()
            screenshot("reminders-compact-list")
            tap("Add reminder")
            tap("Mon, selected"); tap("Tue, selected")
            check("one reminder supports multiple selected weekdays") { store.reminders.value.last().weekdays == setOf(3, 4, 5, 6, 7) }
            check("compact three wheels visible") { node("Reminder days wheel") != null && node("Reminder hours wheel") != null && node("Reminder minutes wheel") != null }
            val bounds = Rect().also { node("Reminder minutes wheel")!!.getBoundsInScreen(it) }
            check("compact wheels remain above navigation") { bounds.bottom < context.resources.displayMetrics.heightPixels - 20 }
            screenshot("reminders-compact-editor")
            tap("Back to reminders")
            check("weekday edits persist after dismissal and reload") { BreathStore(context).reminders.value.last().weekdays == setOf(3, 4, 5, 6, 7) }
            tap("Edit reminder, 0 days, Wed · Thu · Fri · Sat · Sun, 20:00")
            check("selected weekdays restore in editor") { node("Mon, not selected") != null && node("Wed, selected") != null }
            tap("Back to reminders"); tap("About reminders")
            screenshot("reminders-compact-info")
            return "$passed Android reminder layout checks passed\n"
        }
        shell("pm revoke dev.kalle.onebreath android.permission.POST_NOTIFICATIONS")
        launch()
        check("reminders start empty and notifications remain denied") { store.reminders.value.isEmpty() && !ReminderNotifications.allowed(context) }
        screenshot("reminders-empty")
        tap("Add reminder")
        wheel("Reminder days wheel", "1")
        screenshot("reminders-editor")
        tap("Back to reminders")
        check("first independent rule saved") { store.reminders.value.single().days == 1 && store.reminders.value.single().hour == 20 }
        tap("Enable notifications")
        waitFor("explicit permission explanation") { node("Allow notifications") != null }
        screenshot("reminders-permission")
        tap("Allow notifications")
        waitFor("Android notification permission prompt") { node("Allow") != null }
        tap("Allow")
        waitFor("permission granted for reminders") { ReminderNotifications.allowed(context) && node("Done") != null }
        tap("Done")
        waitFor("reminders return after permission setup") { node("Add reminder") != null }
        tap("Add reminder")
        wheel("Reminder days wheel", "1"); wheel("Reminder hours wheel", "21")
        tap("Back to reminders")
        check("same day threshold different times persist") { store.reminders.value.size == 2 && store.reminders.value.all { it.days == 1 } && store.reminders.value.map { it.hour }.toSet() == setOf(20, 21) }
        val first = store.reminders.value.first()
        val second = store.reminders.value.last()
        main { store.saveReminder(MeditationReminder("third", 3, 20, 0)) }
        screenshot("reminders-list")
        check("different thresholds can share a time") { store.reminders.value.count { it.hour == 20 } == 2 }
        // Reminder times always use the requested 24-hour format.
        val time = java.time.LocalTime.of(first.hour, first.minute).format(java.time.format.DateTimeFormatter.ofPattern(
            "HH:mm", java.util.Locale.getDefault()))
        check("reminder list uses 24-hour time") { node("20:00") != null && node("21:00") != null && node("8:00 PM") == null }
        tap("Edit reminder, 1 days, Every day, $time")
        wheel("Reminder days wheel", "2")
        tap("Back to reminders")
        check("back retains reminder edits") { store.reminders.value.first() == first.copy(days = 2) }
        tap("Edit reminder, 2 days, Every day, $time")
        wheel("Reminder days wheel", "2"); tap("Back to reminders")
        check("editing affects only its instance") { store.reminders.value.first().days == 2 && store.reminders.value[1] == second }
        main { store.saveReminder(store.reminders.value.first().copy(enabled = false)) }
        check("disabling cancels only that instance target") { !store.preferences.contains("reminder_next:${first.id}") && store.preferences.contains("reminder_next:${second.id}") }
        main { store.removeReminder(first.id) }
        check("remove retains other reminders") { store.reminders.value.size == 2 && store.reminders.value.any { it.id == second.id } }
        val restored = BreathStore(context)
        check("independent rules restore from disk") { restored.reminders.value == store.reminders.value }
        val savedRules = store.preferences.getString("reminders", "[]")
        store.preferences.edit().putString("reminders", """[{"id":"broken","days":0,"hour":20,"minute":0,"weekdays":[0,8]}]""").commit()
        check("malformed persisted weekdays recover to daily") { BreathStore(context).reminders.value.single().weekdays == (1..7).toSet() }
        store.preferences.edit().putString("reminders", savedRules).commit()
        check("one alarm schedules the earliest instance") {
            val next = store.reminders.value.minOf { store.preferences.getLong("reminder_next:${it.id}", Long.MAX_VALUE) }
            store.preferences.getLong("reminder_alarm", 0) == next && shell("dumpsys alarm").contains(ReminderNotifications.ACTION)
        }
        main { store.reminders.value.toList().forEach { store.removeReminder(it.id) } }
        val today = LocalDate.now()
        main {
            store.preferences.edit().putString("reminder_since", today.minusDays(5).toString()).commit()
        }
        val a = MeditationReminder("due-a", 0, 20, 0)
        val b = a.copy(id = "due-b")
        val excluded = a.copy(id = "excluded", weekdays = setOf(today.plusDays(1).dayOfWeek.value))
        due(listOf(excluded))
        check("unselected weekday never posts even for a stale target") { reminderRecords().isEmpty() }
        main { store.removeReminder(excluded.id) }
        main {
            val now = SystemClock.elapsedRealtime()
            store.session(TimerSession(durationMs = 60_000).start(now - 1000))
            store.session(store.timer.value.pause(now))
        }
        check("unfinished meditation records no completion") { store.history.value[today]?.sessions ?: 0 == 0 }
        due(listOf(a, b))
        waitFor("equal time instances each post their own notification") { reminderRecords().size == 2 }
        check("never meditated wording does not invent a last session") {
            reminderRecords().all { it.notification.extras.getCharSequence("android.text").toString() == "It's been 5 days without a completed meditation." }
        }
        val considered = store.preferences.getString("reminder_considered:${a.id}", null)
        check("due rules advance independently to the next date") { considered == today.toString() && store.reminders.value.all { store.preferences.getLong("reminder_next:${it.id}", 0) > System.currentTimeMillis() } }
        main { ReminderNotifications.deliver(context, System.currentTimeMillis() - 9999) }
        check("stale broadcasts cannot replay") { reminderRecords().size == 2 }
        shell("cmd statusbar expand-notifications"); Thread.sleep(800)
        screenshot("reminders-notifications")
        shell("cmd statusbar collapse")
        val open = reminderRecords().first().notification.contentIntent
        open.send()
        waitFor("notification opens meditation without starting it") {
            (node("Start meditation") != null || node("Resume meditation") != null) && store.timer.value.status != TimerStatus.RUNNING
        }
        // A real completed transition updates daily history and removes already posted reminders.
        main {
            val now = SystemClock.elapsedRealtime()
            store.session(TimerSession(durationMs = 60_000).start(now - 60_001))
            store.session(store.timer.value.tick(now).session)
        }
        waitFor("completion clears posted reminders") { reminderRecords().isEmpty() }
        check("completion persists in daily aggregates") { BreathStore(context).history.value[today]?.sessions == 1 }
        due(listOf(a, b))
        check("today completion suppresses every due instance including zero days") { reminderRecords().isEmpty() }
        main {
            store.reminders.value.toList().forEach { store.removeReminder(it.id) }
        }
        main { store.session(TimerSession()) }
        val before = store.preferences.getLong("reminder_alarm", 0)
        check("removing last reminder cancels scheduling") { before == 0L }
        check("service channels are separate and silent") {
            context.createServiceChannel("meditation", "Meditation timer")
            context.createServiceChannel("app_pauses", "App pauses")
            notifications.getNotificationChannel("meditation").sound == null &&
                notifications.getNotificationChannel("app_pauses").sound == null
        }
        // Android forces a channel's first foreground notice through, even if blocked before use.
        // Block both after a real first use, matching the explicit setup notes.
        shell("appops set dev.kalle.onebreath GET_USAGE_STATS allow")
        shell("appops set dev.kalle.onebreath SYSTEM_ALERT_WINDOW allow")
        main {
            val browser = installedApps(context).first { it.label == "Chrome" }.packageName
            if (browser !in store.selected.value) store.select(browser)
            store.enable(true); AppPauseService.reconcile(context)
            MeditationService.command(context, MeditationService.START)
        }
        waitFor("timer and monitor first-use records exist") { store.timer.value.status == TimerStatus.RUNNING && AppPauseService.running.value }
        Thread.sleep(1000)
        for (channel in listOf("meditation", "app_pauses")) {
            main {
                context.startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            waitFor("Android channel setting for $channel") { node("Show notifications") != null }
            tap("Show notifications")
            waitFor("user blocks only $channel") { notifications.getNotificationChannel(channel).importance == NotificationManager.IMPORTANCE_NONE }
            shell("input keyevent KEYCODE_BACK")
        }
        waitFor("services keep running after their channels are hidden") { store.timer.value.status == TimerStatus.RUNNING && AppPauseService.running.value }
        Thread.sleep(1500)
        shell("cmd statusbar expand-notifications"); Thread.sleep(800)
        check("user-blocked services stay hidden with reminder permission") { node("Meditation") == null && node("App pauses on") == null && node("One Breath") == null }
        screenshot("reminders-hidden-timer")
        shell("cmd statusbar collapse")
        main { store.enable(false); AppPauseService.reconcile(context); MeditationService.command(context, MeditationService.STOP) }
        return "$passed Android reminder checks passed\n"
    }
}


package dev.kalle.onebreath

import android.Manifest
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A single inexact wakeup handles every due instance together, including equal times. */
object ReminderNotifications {
    const val CHANNEL = "meditation_reminders"
    const val ACTION = "dev.kalle.onebreath.REMIND"
    const val OPEN_MEDITATION = "open_meditation"
    private const val NEXT_ALARM = "reminder_alarm"
    private const val TAG = "meditation_reminder"

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, uiText("Meditation reminders", "Meditationspåminnelser"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = uiText("Optional reminders after days without a completed meditation", "Valfria påminnelser efter dagar utan slutförd meditation")
            })
    }

    fun allowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun alarm(context: Context, at: Long = 0) = PendingIntent.getBroadcast(context, 41,
        Intent(context, ReminderReceiver::class.java).setAction(ACTION).putExtra("at", at),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Reset wall-clock targets after clock/time-zone changes. Boot keeps future targets. */
    fun reconcile(context: Context, resetTimes: Boolean = false) {
        val store = context.breathStore
        val prefs = store.preferences
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val editor = prefs.edit()
        var earliest: Long? = null
        store.reminders.value.filter { it.enabled }.forEach { rule ->
            val saved = prefs.getLong("reminder_next:${rule.id}", 0)
            val savedDate = Instant.ofEpochMilli(saved).atZone(zone).toLocalDate()
            val lastConsidered = considered(store, rule.id)
            val next = if (resetTimes || saved == 0L || savedDate < now.atZone(zone).toLocalDate() ||
                savedDate.dayOfWeek.value !in rule.weekdays || (lastConsidered != null && savedDate <= lastConsidered)) {
                nextReminderTime(rule, now, zone, considered(store, rule.id)).toEpochMilli().also {
                    editor.putLong("reminder_next:${rule.id}", it)
                }
            } else saved
            earliest = earliest?.coerceAtMost(next) ?: next
        }
        val old = prefs.getLong(NEXT_ALARM, 0)
        val next = earliest ?: 0
        // Reapply on boot/update/resume as Android can clear alarms independently of preferences.
        editor.putLong(NEXT_ALARM, next).apply()
        val manager = context.getSystemService(AlarmManager::class.java)
        if (next == 0L) {
            if (old != 0L) manager.cancel(alarm(context))
        } else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm(context, next))
    }

    fun clear(context: Context, id: String) {
        context.breathStore.preferences.edit { remove("reminder_next:$id") }
        context.getSystemService(NotificationManager::class.java).cancel("$TAG:$id", 0)
    }

    fun clearDelivered(context: Context) {
        context.breathStore.reminders.value.forEach { rule ->
            context.getSystemService(NotificationManager::class.java).cancel("$TAG:${rule.id}", 0)
        }
    }

    private fun considered(store: BreathStore, id: String) = store.preferences.getString("reminder_considered:$id", null)
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    @android.annotation.SuppressLint("MissingPermission") // Rechecked immediately before notify, with revocation handled.
    fun deliver(context: Context, expected: Long) {
        val store = context.breathStore
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        if (expected == 0L || expected != store.preferences.getLong(NEXT_ALARM, 0) || now.toEpochMilli() < expected) return
        val last = store.history.value.filter { it.key <= today && it.value.completedSessions > 0 }.keys.maxOrNull()
        val since = store.reminderSince
        val due = store.reminders.value.filter { rule ->
            val at = store.preferences.getLong("reminder_next:${rule.id}", 0)
            rule.enabled && at > 0 && at <= now.toEpochMilli()
        }
        // Persist consumption before posting. Process death/repeated broadcasts cannot replay it.
        val editor = store.preferences.edit()
        val eligible = due.filter { rule ->
            val at = store.preferences.getLong("reminder_next:${rule.id}", 0)
            val date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
            date == today && considered(store, rule.id) != today && reminderEligible(rule, today, last, since)
        }
        due.forEach { rule ->
            editor.putString("reminder_considered:${rule.id}", today.toString())
            editor.putLong("reminder_next:${rule.id}", nextReminderTime(rule, now, zone, today).toEpochMilli())
        }
        if (!editor.commit()) return
        reconcile(context)
        if (!allowed(context)) return
        eligible.forEach { rule ->
            val open = PendingIntent.getActivity(context, 42,
                Intent(context, MainActivity::class.java).putExtra(OPEN_MEDITATION, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val text = meditationReminderText(missedMeditationDays(today, last, since), last != null)
            val notification = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_breath)
                .setContentTitle("One Breath").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build()
            try {
                context.getSystemService(NotificationManager::class.java).notify("$TAG:${rule.id}", 0, notification)
            } catch (_: SecurityException) { /* Permission can be revoked between checking and posting. */ }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ReminderNotifications.ACTION -> ReminderNotifications.deliver(context, intent.getLongExtra("at", 0))
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> ReminderNotifications.reconcile(context, resetTimes = true)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> ReminderNotifications.reconcile(context)
        }
    }
}

/** Android requires LOW for foreground services; only the user can block these channels. */
fun Context.createServiceChannel(legacyId: String, name: String): String {
    getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(legacyId, name, NotificationManager.IMPORTANCE_LOW)
            .apply { setSound(null, null); enableVibration(false); setShowBadge(false) })
    return legacyId
}

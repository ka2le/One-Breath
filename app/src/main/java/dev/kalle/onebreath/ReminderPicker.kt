@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

@Composable
fun ReminderPicker(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = context.breathStore
    val reminders by store.reminders.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var info by rememberSaveable { mutableStateOf(false) }
    var permissionSetup by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(ReminderNotifications.allowed(context)) }
    val owner = LocalLifecycleOwner.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = ReminderNotifications.allowed(context)
        permissionSetup = it
        ReminderNotifications.reconcile(context)
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = ReminderNotifications.allowed(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    fun notificationSettings(channel: String = ReminderNotifications.CHANNEL) {
        if (channel == "meditation") context.createServiceChannel(channel, "Meditation timer")
        if (channel == "app_pauses") context.createServiceChannel(channel, "App pauses")
        context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channel))
    }
    val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    SettingsSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconAction(if (editing != null || info || permissionSetup) Mark.BACK else Mark.CLOSE,
                    if (editing != null || info || permissionSetup) "Back to reminders" else "Close reminders") {
                    if (permissionSetup) permissionSetup = false else if (info) info = false else if (editing != null) {
                        editing = null
                    } else onDismiss()
                }
                Spacer(Modifier.weight(1f))
                if (!info && !permissionSetup) IconAction(Mark.INFO, "About reminders") { info = true }
            }
            when {
                info -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text("Each reminder has its own weekdays, local time and on/off switch. Choose one or several weekdays for a single reminder. On selected days, it repeats at that time once its day count is reached, until you complete a meditation.", lineHeight = 24.sp)
                    Text("0 days reminds you only if you haven't completed a meditation that day. 1 day can remind you the day after your last completion. A completed session silences all reminders for that day; starting, pausing or stopping early does not. Notifications show the actual days since your last completed meditation.", color = Quiet, lineHeight = 24.sp)
                    Text("If you haven't completed a meditation yet, days count from when you first enable a reminder, and the notification says days without a completed meditation. Only your local daily history and reminder settings are used.", color = Quiet, lineHeight = 24.sp)
                    Text("Android notification permission is requested only for reminders. Allowing it also permits silent timer and app-pause notices. To show only reminders, turn off those two categories using the shortcuts below, after first using the timer or blocking. Android can show a feature's first service notice even if you switched its category off earlier. Its active-apps indicator remains. Reminders follow your phone's local time and time-zone changes. Android may deliver them late to save power. Earlier dates are not replayed. Force-stop prevents reminders until you reopen One Breath. Sound and visibility follow your notification and Do Not Disturb settings.", color = Quiet, lineHeight = 24.sp)
                    TextButton(onClick = { notificationSettings("meditation") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Timer notifications") }
                    TextButton(onClick = { notificationSettings("app_pauses") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("App-pause notifications") }
                }
                permissionSetup -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    BreathIcon(Mark.BELL)
                    Text(if (allowed) "Reminders are allowed. To show only reminders, turn off the timer and app-pause notification categories below, after first using those features. Android can show a feature's first service notice even if you switched it off earlier. Its active-apps indicator remains."
                        else "Allow notifications for your meditation reminders. They work without app blocking or a running timer. You can change or turn off each reminder here at any time. Allowing notifications also permits silent timer and app-pause notices; you can hide those categories separately below.", lineHeight = 24.sp)
                    Text("Android may deliver reminders later than the selected time. Notification sound and Do Not Disturb follow your system settings.", color = Quiet, lineHeight = 24.sp)
                    if (!allowed) Button(onClick = {
                        ReminderNotifications.createChannel(context)
                        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            // A previous permanent denial requires the Android settings shortcut below.
                            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else notificationSettings()
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Allow notifications") }
                    TextButton(onClick = { ReminderNotifications.createChannel(context); notificationSettings() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Notification settings") }
                    TextButton(onClick = { notificationSettings("meditation") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Timer notifications") }
                    TextButton(onClick = { notificationSettings("app_pauses") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("App-pause notifications") }
                    if (allowed) Button(onClick = { permissionSetup = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Done") }
                }
                editing != null -> key(editing) {
                    reminders.firstOrNull { it.id == editing }?.let { rule ->
                        ReminderEditor(rule, onChange = store::saveReminder,
                            onRemove = { store.removeReminder(rule.id); editing = null })
                    }
                }
                else -> {
                    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 16.dp)) {
                        items(reminders, key = { it.id }) { rule ->
                            Surface(shape = RoundedCornerShape(22.dp), color = Ink.copy(alpha = .5f)) {
                                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Row(Modifier.weight(1f).heightIn(min = 76.dp).clickable { editing = rule.id }
                                        .semantics { contentDescription = "Edit reminder, ${rule.days} days, ${reminderWeekdaysSummary(rule.weekdays)}, ${LocalTime.of(rule.hour, rule.minute).format(formatter)}" }
                                        .padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        BreathIcon(if (rule.enabled) Mark.BELL else Mark.MUTE, color = if (rule.enabled) Sage else Quiet)
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(LocalTime.of(rule.hour, rule.minute).format(formatter), fontSize = 22.sp)
                                            Text("${rule.days} ${if (rule.days == 1) "day" else "days"}", color = Quiet)
                                            Text(reminderWeekdaysSummary(rule.weekdays), color = Quiet, fontSize = 12.sp)
                                        }
                                    }
                                    Switch(checked = rule.enabled, onCheckedChange = { enabled ->
                                        store.saveReminder(rule.copy(enabled = enabled))
                                        if (enabled && !allowed) permissionSetup = true
                                    }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                        .semantics { contentDescription = "Reminder ${rule.days} days at ${LocalTime.of(rule.hour, rule.minute).format(formatter)}" })
                                }
                            }
                        }
                    }
                    if (reminders.any { it.enabled } && !allowed) TextButton(onClick = { permissionSetup = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Enable notifications") }
                    FilledIconButton(onClick = {
                        val rule = MeditationReminder(UUID.randomUUID().toString(), 0, 20, 0)
                        store.saveReminder(rule)
                        editing = rule.id
                    }, modifier = Modifier.fillMaxWidth().height(60.dp),
                        shape = RoundedCornerShape(22.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Sage, contentColor = Ink)) {
                        BreathIcon(Mark.ADD, "Add reminder", color = Ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderEditor(rule: MeditationReminder, onChange: (MeditationReminder) -> Unit, onRemove: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove", color = OverAllowance) }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("Days", "Reminder days wheel", 0..999), Triple("Hours", "Reminder hours wheel", 0..23),
                    Triple("Minutes", "Reminder minutes wheel", 0..59)).forEachIndexed { index, (label, description, range) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, color = Quiet, fontSize = 14.sp)
                        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.fillMaxWidth().height(48.dp).background(Sage.copy(alpha = .08f), RoundedCornerShape(14.dp)))
                            NumberWheel(when (index) { 0 -> rule.days; 1 -> rule.hour; else -> rule.minute }, range, 0, Modifier.fillMaxWidth(),
                                description, label.lowercase(), height = 192.dp) {
                                onChange(when (index) { 0 -> rule.copy(days = it); 1 -> rule.copy(hour = it); else -> rule.copy(minute = it) })
                            }
                        }
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 372.dp) 7 else 4
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.values().toList().chunked(columns).forEach { days ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            days.forEach { day ->
                                val selected = day.value in rule.weekdays
                                Surface(modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    .toggleable(value = selected, role = Role.Checkbox) {
                                        val next = if (selected) rule.weekdays - day.value else rule.weekdays + day.value
                                        if (next.isNotEmpty()) onChange(rule.copy(weekdays = next))
                                    }.semantics { contentDescription = "${reminderWeekdayLabel(day)}, ${if (selected) "selected" else "not selected"}" },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) Sage else Ink.copy(alpha = .5f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Sage else Quiet.copy(alpha = .35f))) {
                                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                        Text(day.name.take(2).lowercase().replaceFirstChar { it.uppercase() }, color = if (selected) Ink else Quiet, fontSize = 13.sp)
                                    }
                                }
                            }
                            repeat(columns - days.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.core.content.edit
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
fun ReminderPicker(onBack: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val store = context.breathStore
    val deletion by store.reminderDeletion.collectAsStateWithLifecycle()
    var reveal by rememberSaveable { mutableStateOf<String?>(null) }
    var untouched by rememberSaveable { mutableStateOf<String?>(null) }
    val reminders by store.reminders.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var info by rememberSaveable { mutableStateOf(false) }
    var permissionSetup by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(ReminderNotifications.allowed(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = ReminderNotifications.allowed(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    fun notificationSettings(channel: String? = ReminderNotifications.CHANNEL.takeIf { ReminderNotifications.appAllowed(context) }) {
        if (channel == null) {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            return
        }
        if (channel == "meditation") context.createServiceChannel(channel, uiText("Meditation timer", "Meditationstimer"))
        if (channel == "app_pauses") context.createServiceChannel(channel, uiText("App pauses", "App-pauser"))
        context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channel))
    }
    val permission = Manifest.permission.POST_NOTIFICATIONS
    fun showRationale() = Build.VERSION.SDK_INT >= 33 &&
        activity?.shouldShowRequestPermissionRationale(permission) == true
    var firstRequest by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // An empty result means dismissal. Keep the system prompt available in that case.
        if (permission in result) {
            store.preferences.edit { putBoolean("notification_requested", true) }
            // An existing installation can have a fixed denial before it has our request marker.
            if (firstRequest && result[permission] == false && !showRationale()) notificationSettings(null)
        }
        allowed = ReminderNotifications.allowed(context)
        ReminderNotifications.reconcile(context)
    }
    val formatter = DateTimeFormatter.ofPattern("HH:mm", AppLanguage.locale)
    val listState = rememberLazyListState()
    val editorScroll = key(editing) { rememberScrollState() }
    val goBack: () -> Unit = {
        when {
            permissionSetup -> permissionSetup = false
            info -> info = false
            editing != null -> editing = null
            else -> onBack()
        }
    }
    SettingsSheet(onDismissRequest = onDismiss) {
        BackHandler(onBack = goBack)
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = settingsInset()).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val destination = when {
                    info && editing != null -> uiText("Back to reminder editor", "Tillbaka till redigering av påminnelsen")
                    info || permissionSetup || editing != null -> uiText("Back to reminders", "Tillbaka till påminnelser")
                    else -> uiText("Back to settings", "Tillbaka till inställningar")
                }
                IconAction(Mark.BACK, destination, Modifier.offset(x = 4.dp - settingsInset()), onClick = goBack)
                Spacer(Modifier.weight(1f))
                if (!info && !permissionSetup) {
                    IconAction(Mark.INFO, uiText("About reminders", "Om påminnelser"), Modifier.offset(x = 12.dp)) { info = true }
                    editing?.let { id ->
                        TextButton(onClick = {
                            store.removeReminder(id)
                            if (untouched == id) untouched = null
                            reveal = null
                            editing = null }, modifier = Modifier.offset(x = 12.dp).heightIn(min = 48.dp)) {
                            Text(uiText("Remove", "Ta bort"), color = OverAllowance)
                        }
                    }
                }
            }
            when {
                info -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text(uiText("Each reminder has its own weekdays, local time and on/off switch. Choose one or several weekdays for a single reminder. On selected days, it repeats at that time once its day count is reached, until you complete a meditation.", "Varje påminnelse har egna veckodagar, en lokal tid och en av- och påknapp. Välj en eller flera veckodagar för samma påminnelse. När dagantalet är uppnått upprepas påminnelsen vid vald tid på valda dagar tills du slutför en meditation."), lineHeight = 24.sp)
                    Text(uiText("0 days reminds you only if you haven't completed a meditation that day. 1 day can remind you the day after your last completion. A completed session silences all reminders for that day; starting, pausing or stopping early does not. Notifications show the actual days since your last completed meditation.", "0 dagar påminner dig bara om du inte har slutfört en meditation den dagen. 1 dag kan påminna dig dagen efter ditt senaste slutförda pass. Ett slutfört pass tystar dagens alla påminnelser. Att starta, pausa eller sluta i förtid räcker inte. Aviseringarna visar det faktiska antalet dagar sedan du senast slutförde en meditation."), color = Quiet, lineHeight = 24.sp)
                    Text(uiText("If you haven't completed a meditation yet, days count from when you first enable a reminder, and the notification says days without a completed meditation. Only your local daily history and reminder settings are used.", "Om du aldrig har slutfört en meditation räknas dagarna från det att du först aktiverar en påminnelse. Aviseringen visar då dagar utan slutförd meditation. Bara din lokala dagshistorik och dina påminnelseinställningar används."), color = Quiet, lineHeight = 24.sp)
                    Text(uiText("Android notification permission is requested only for reminders. Allowing it also permits silent timer and app-pause notices. To show only reminders, turn off those two categories using the shortcuts below, after first using the timer or blocking. Android can show a feature's first service notice even if you switched its category off earlier. Its active-apps indicator remains. Reminders follow your phone's local time and time-zone changes. Android may deliver them late to save power. Earlier dates are not replayed. Force-stop prevents reminders until you reopen One Breath. Sound and visibility follow your notification and Do Not Disturb settings.", "Androids aviseringsbehörighet begärs bara för påminnelser. Den tillåter även tysta aviseringar för timer och app-pauser. Vill du bara se påminnelser stänger du av de två kategorierna via genvägarna nedan efter att du använt timern eller blockering. Android kan visa en tjänsts första avisering även om du stängt av kategorin tidigare. Indikatorn för aktiva appar finns kvar. Påminnelser följer telefonens lokala tid och tidszon. Android kan fördröja dem för att spara batteri. Tidigare datum spelas inte upp i efterhand. Efter tvångsstopp krävs att du öppnar One Breath igen. Ljud och synlighet styrs av aviseringsinställningar och Stör ej."), color = Quiet, lineHeight = 24.sp)
                    TextButton(onClick = { notificationSettings("meditation") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Timer notifications", "Timeraviseringar")) }
                    TextButton(onClick = { notificationSettings("app_pauses") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("App-pause notifications", "Aviseringar om app-pauser")) }
                }
                permissionSetup -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    BreathIcon(Mark.BELL)
                    Text(if (allowed) uiText("Reminders are allowed. To show only reminders, turn off the timer and app-pause notification categories below, after first using those features. Android can show a feature's first service notice even if you switched it off earlier. Its active-apps indicator remains.", "Påminnelser är tillåtna. Vill du bara se påminnelser stänger du av kategorierna för timer och app-pauser nedan efter att du har använt funktionerna. Android kan visa en första avisering även om du stängt av den tidigare. Indikatorn för aktiva appar finns kvar.")
                        else uiText("Allow notifications for your meditation reminders. They work without app blocking or a running timer. You can change or turn off each reminder here at any time. Allowing notifications also permits silent timer and app-pause notices; you can hide those categories separately below.", "Tillåt aviseringar för meditationspåminnelser. De fungerar även utan appblockering eller en aktiv timer. Här kan du när som helst ändra eller stänga av varje påminnelse. Behörigheten tillåter också tysta aviseringar för timer och app-pauser. Du kan dölja kategorierna separat nedan."), lineHeight = 24.sp)
                    Text(uiText("Android may deliver reminders later than the selected time. Notification sound and Do Not Disturb follow your system settings.", "Android kan skicka påminnelser senare än den valda tiden. Ljud och Stör ej följer systeminställningarna."), color = Quiet, lineHeight = 24.sp)
                    if (!allowed) Button(onClick = {
                        ReminderNotifications.createChannel(context)
                        val route = reminderNotificationRoute(
                            canRequest = Build.VERSION.SDK_INT >= 33 &&
                                context.checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED,
                            appAllowed = ReminderNotifications.appAllowed(context),
                            previouslyAsked = store.preferences.getBoolean("notification_requested", false),
                            showRationale = showRationale()
                        )
                        when (route) {
                            NotificationRoute.REQUEST -> {
                                firstRequest = !showRationale()
                                launcher.launch(arrayOf(permission))
                            }
                            NotificationRoute.APP -> notificationSettings(null)
                            NotificationRoute.CHANNEL -> notificationSettings(ReminderNotifications.CHANNEL)
                        }
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(uiText("Allow notifications", "Tillåt aviseringar")) }
                    TextButton(onClick = { ReminderNotifications.createChannel(context); notificationSettings() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Notification settings", "Aviseringsinställningar")) }
                    TextButton(onClick = { notificationSettings("meditation") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Timer notifications", "Timeraviseringar")) }
                    TextButton(onClick = { notificationSettings("app_pauses") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("App-pause notifications", "Aviseringar om app-pauser")) }
                    if (allowed) Button(onClick = { permissionSetup = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(uiText("Done", "Klar")) }
                }
                editing != null -> key(editing) {
                    reminders.firstOrNull { it.id == editing }?.let { rule ->
                        ReminderEditor(rule, editorScroll) { next ->
                            if (untouched == rule.id && next != rule) untouched = null
                            store.saveReminder(next)
                        }
                    }
                }
                else -> {
                    LaunchedEffect(reveal, reminders) {
                        val id = reveal ?: return@LaunchedEffect
                        val index = reminders.indexOfFirst { it.id == id }
                        if (index >= 0) listState.scrollToItem(index)
                        reveal = null
                    }
                    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), state = listState,
                        contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(reminders, key = { it.id }) { rule ->
                            val time = LocalTime.of(rule.hour, rule.minute).format(formatter)
                            val days = if (rule.days == 1) uiText("1 day", "1 dag") else (if (AppLanguage.swedish) "${rule.days} dagar" else "${rule.days} days")
                            val weekdays = reminderWeekdaysSummary(rule.weekdays)
                            val description = "$days, $weekdays, $time"
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).heightIn(min = 72.dp)
                                    .clickable(role = Role.Button) { editing = rule.id }
                                    .semantics { contentDescription = (if (AppLanguage.swedish) "Redigera påminnelse, $description" else "Edit reminder, $description") }
                                    .padding(end = 12.dp, top = 10.dp, bottom = 10.dp),
                                    verticalArrangement = Arrangement.Center) {
                                    Text(time, fontSize = 22.sp, lineHeight = 28.sp)
                                    Text("$days · $weekdays", color = Quiet, fontSize = 14.sp, lineHeight = 20.sp)
                                }
                                SettingsSwitch(rule.enabled, Modifier.heightIn(min = 48.dp)
                                    .semantics { contentDescription = (if (AppLanguage.swedish) "Påminnelse, $description" else "Reminder, $description") }) { enabled ->
                                    if (untouched == rule.id) untouched = null
                                    store.saveReminder(rule.copy(enabled = enabled))
                                    if (enabled && !allowed) permissionSetup = true
                                }
                            }
                            if (untouched == rule.id) TextButton(
                                onClick = {
                                    if (store.reminders.value.any { it == MeditationReminder(rule.id) })
                                        store.removeReminder(rule.id, offerUndo = false)
                                    untouched = null
                                }, modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text(uiText("Undo addition", "Ångra tillägg")) }
                        }
                    }
                    deletion?.let { removed ->
                        val time = LocalTime.of(removed.rule.hour, removed.rule.minute).format(formatter)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(uiText("Removed $time", "Tog bort $time"), Modifier.weight(1f), color = Quiet,
                                fontSize = 13.sp, lineHeight = 17.sp)
                            TextButton(onClick = {
                                reveal = removed.rule.id
                                store.undoReminderDeletion()
                            }, modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Undo", "Ångra")) }
                            IconAction(Mark.CLOSE, uiText("Dismiss reminder undo", "Stäng alternativet att ångra")) {
                                store.dismissReminderUndo()
                            }
                        }
                    }
                    if (reminders.any { it.enabled } && !allowed) TextButton(onClick = { permissionSetup = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Enable notifications", "Aktivera aviseringar")) }
                    FilledIconButton(onClick = {
                        val rule = MeditationReminder(UUID.randomUUID().toString(), 0, 20, 0)
                        store.saveReminder(rule)
                        reveal = rule.id
                        untouched = rule.id
                        editing = rule.id
                    }, modifier = Modifier.fillMaxWidth().height(60.dp),
                        shape = RoundedCornerShape(22.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = Sage, contentColor = Ink)) {
                        BreathIcon(Mark.ADD, uiText("Add reminder", "Lägg till påminnelse"), color = Ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderEditor(rule: MeditationReminder, scroll: ScrollState, onChange: (MeditationReminder) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wheelHeight = if (maxHeight < 450.dp) 144.dp else 192.dp
        Column(Modifier.verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple(uiText("Days", "Dagar"), uiText("Reminder days wheel", "Daghjul för påminnelser"), 0..999), Triple(uiText("Hours", "Timmar"), uiText("Reminder hours wheel", "Timhjul för påminnelser"), 0..23),
                    Triple(uiText("Minutes", "Minuter"), uiText("Reminder minutes wheel", "Minuthjul för påminnelser"), 0..59)).forEachIndexed { index, (label, description, range) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, color = Quiet, fontSize = 14.sp)
                        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                            WheelBand()
                            NumberWheel(when (index) { 0 -> rule.days; 1 -> rule.hour; else -> rule.minute }, range, 0, Modifier.fillMaxWidth(),
                                description, label.lowercase(), height = wheelHeight) {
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
                                    }.semantics { contentDescription = (if (AppLanguage.swedish) "${reminderWeekdayLabel(day)}, ${if (selected) "vald" else "inte vald"}" else "${reminderWeekdayLabel(day)}, ${if (selected) "selected" else "not selected"}") },
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (selected) Sage else Well,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Sage else Quiet.copy(alpha = .35f))) {
                                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                        Text(reminderWeekdayLabel(day).take(2), color = if (selected) Ink else Quiet, fontSize = 13.sp)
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

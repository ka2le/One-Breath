@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.net.toUri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.times
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlin.math.*

val Ink=Color(0xFF101718)
val Panel=Color(0xFF192224)
val Line=Color(0xFF2A3738)
val Quiet=Color(0xFF8FA2A3)
val Paper=Color(0xFFE5EBE7)
val Sage=Color(0xFFB9CDB6)
val OverAllowance=Color(0xFFE6A29B)

class MainActivity : ComponentActivity() {
    private var meditationRequest by mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (intent.getBooleanExtra(ReminderNotifications.OPEN_MEDITATION, false)) meditationRequest++
        setContent { LocalizedInterface { BreathApp(meditationRequest) } }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(ReminderNotifications.OPEN_MEDITATION, false)) meditationRequest++
    }
}

@Composable
fun BreathApp(meditationRequest: Int = 0) {
    val context=LocalContext.current
    val store=context.breathStore
    val selected by store.selected.collectAsStateWithLifecycle()
    val links by store.links.collectAsStateWithLifecycle()
    val dailyOpens by store.dailyOpens.collectAsStateWithLifecycle()
    val allowances by store.allowances.collectAsStateWithLifecycle()
    val unlockMinutes by store.unlockMinutes.collectAsStateWithLifecycle()
    val taskUnlock by store.taskUnlock.collectAsStateWithLifecycle()
    val modes by store.modes.collectAsStateWithLifecycle()
    val repeatWindows by store.repeatWindows.collectAsStateWithLifecycle()
    val enabled by store.enabled.collectAsStateWithLifecycle()
    val blockAll by store.blockAll.collectAsStateWithLifecycle()
    val exceptions by store.exceptions.collectAsStateWithLifecycle()
    var blockAllRemaining by remember { mutableLongStateOf(store.blockAllRemaining()) }
    val minutes by store.duration.collectAsStateWithLifecycle()
    val guidedAudioId by store.guidedAudioId.collectAsStateWithLifecycle()
    val guidedPauseSeconds by store.guidedPauseSeconds.collectAsStateWithLifecycle()
    val interval by store.intervalSeconds.collectAsStateWithLifecycle()
    val session by store.timer.collectAsStateWithLifecycle()
    val chimes by store.chimes.collectAsStateWithLifecycle()
    val chimeEvent by store.chimeEvent.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabStates=rememberSaveableStateHolder()
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var appToEdit by rememberSaveable { mutableStateOf<String?>(null) }
    val backToSettings: () -> Unit = { sheet = "settings" }
    val closeSheet: () -> Unit = { sheet = null }
    LaunchedEffect(meditationRequest) {
        if (meditationRequest > 0) { tab = 2; sheet = null; appToEdit = null }
    }
    var serviceReady by remember { mutableStateOf(false) }
    var usageReady by remember { mutableStateOf(false) }
    var overlayReady by remember { mutableStateOf(false) }
    val monitoring by AppPauseService.running.collectAsStateWithLifecycle()
    val blockingFailure by AppPauseService.failure.collectAsStateWithLifecycle()
    val timerFailure by MeditationService.failure.collectAsStateWithLifecycle()
    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    val owner=LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(isActive) { store.refreshDay(); store.expireBlockAll(); store.expireRepeatWindows(); blockAllRemaining=store.blockAllRemaining(); delay(250) }
        }
    }
    DisposableEffect(owner) {
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_RESUME) {
                usageReady=context.hasUsageAccess()
                overlayReady=Settings.canDrawOverlays(context)
                serviceReady=usageReady && overlayReady
                AppPauseService.reconcile(context)
                ReminderNotifications.reconcile(context)
                reload++
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(enabled,selected,blockAll,serviceReady) { AppPauseService.reconcile(context) }
    LaunchedEffect(reload) {
        apps=withContext(Dispatchers.IO) { installedApps(context) }
        store.seedExceptions(apps)
        loading=false
        // Reconnect a session if Android recreated our process while its deadline is still valid.
        if(store.timer.value.status==TimerStatus.RUNNING) MeditationService.command(context,MeditationService.RESUME)
    }
    fun startTimer() {
        MeditationService.command(context,if(session.status==TimerStatus.PAUSED) MeditationService.RESUME else MeditationService.START)
    }
    MaterialTheme(colorScheme=darkColorScheme(primary=Sage,onPrimary=Ink,background=Ink,surface=Panel,onSurface=Paper,
        onSurfaceVariant=Quiet,outline=Line,secondary=Sage,secondaryContainer=Line,onSecondaryContainer=Sage)) {
        Box(Modifier.fillMaxSize().background(Ink)) {
            GrassStrip(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(100.dp),moving=session.status==TimerStatus.RUNNING)
            Scaffold(containerColor=Color.Transparent,bottomBar={
                Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(top=10.dp,bottom=14.dp),contentAlignment=Alignment.Center) {
                    Row(Modifier.widthIn(max=420.dp).fillMaxWidth().padding(horizontal=20.dp)
                        .clip(RoundedCornerShape(30.dp)).background(Panel.copy(alpha=.7f))
                        .border(1.dp,Quiet.copy(alpha=.45f),RoundedCornerShape(30.dp)).padding(5.dp),
                        horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        listOf(Mark.BLOCK to uiText("Block", "Blockera"),Mark.HISTORY to uiText("History", "Historik"),Mark.MEDITATE to uiText("Meditate", "Meditera")).forEachIndexed { index,(mark,label) ->
                            val on=tab==index
                            Column(Modifier.weight(1f).heightIn(min=62.dp).clip(RoundedCornerShape(25.dp))
                                .background(if(on) Sage.copy(alpha=.13f) else Color.Transparent)
                                .selectable(on,role=Role.Tab) { tab=index }
                                .semantics { contentDescription=label }
                                .padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterVertically)) {
                                BreathIcon(mark,modifier=Modifier.size(20.dp),color=if(on) Sage else Quiet)
                                Text(label,fontSize=12.sp,color=if(on) Sage else Quiet,fontWeight=if(on) FontWeight.Medium else FontWeight.Normal)
                            }
                        }
                    }
                }
            }) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).padding(horizontal=24.dp)) {
                    Row(Modifier.fillMaxWidth().padding(top=4.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        if(tab==2) PresetMenu(store, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                        if(tab==0 && blockAllRemaining>0 && !monitoring) IconAction(Mark.INFO,uiText("Blocking status", "Blockeringsstatus")) {sheet="blocking_status"}
                        if(tab==1) IconAction(Mark.INFO,uiText("About history", "Om historiken")) { sheet="history_info" }
                        IconAction(Mark.SETTINGS,uiText("Settings", "Inställningar")) { sheet="settings" }
                    }
                    tabStates.SaveableStateProvider(tab) {
                    if(tab==0) {
                        BlockStatus(serviceReady,enabled,selected.size,monitoring,blockAllRemaining,
                            onBlockAll={sheet="block_all"},
                            onSetup={ sheet="access" },
                            onStatus={sheet="blocking_status"},
                            onToggle={store.enable(!enabled)})
                        Spacer(Modifier.height(16.dp))
                        AppsScreen(apps,selected,loading,dailyOpens,allowances,onSelect=store::select,onSettings={appToEdit=it},
                            modes=modes,repeatUsage=(repeatWindows.keys+modes.keys).associateWith {store.repeatUsage(it)},
                            dailyUsage=selected.associateWith {links.usage(it,dailyOpens,allowances[it] ?: DEFAULT_DAILY_ALLOWANCE)},links=links)
                    }
                    else if(tab==1) HistoryScreen(store,usageReady,onUsageAccess={sheet="usage_history"})
                    else MeditationScreen(minutes,interval,session,GuidedMeditations.find(guidedAudioId),
                        onTime={sheet="time"},onInterval=store::intervalSeconds,onChimes={sheet="chimes"},
                        onPreset=store::duration,onStart=::startTimer,
                        onPause={ MeditationService.command(context,MeditationService.PAUSE) },
                        onStop={ MeditationService.command(context,MeditationService.STOP) },failure=timerFailure,
                        onFailureDetails={sheet="timer_status"},
                        guidedPauseSeconds=guidedPauseSeconds,onGuidedPause={store.guidedPauseSeconds(it)})
                    }
                }
            }
        }
        val settingsScroll = if (sheet != null) rememberScrollState() else null
        when(sheet) {
            "blocking_status", "timer_status" -> SettingsSheet(onDismissRequest={sheet=null}) {
                val timerStatus=sheet=="timer_status"
                val failure=if(timerStatus) timerFailure else blockingFailure
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=24.dp).padding(bottom=24.dp),
                    verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    Text(if(timerStatus) uiText("Meditation stopped", "Meditationen har stoppats") else uiText("App pauses stopped", "App-pauserna har stoppats"),color=Paper)
                    Text(failure?.explanation ?: if(!serviceReady) uiText("Blocking access is missing.", "Behörighet för blockering saknas.") else uiText("Monitoring is not running. Retry here; Android may limit background operation.", "Övervakningen körs inte. Försök igen här. Android kan begränsa bakgrundsaktivitet."),color=Quiet,lineHeight=24.sp)
                    Button(onClick={if(timerStatus) startTimer() else AppPauseService.reconcile(context); sheet=null},
                        modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {Text(if(timerStatus && session.status==TimerStatus.PAUSED) uiText("Resume", "Fortsätt") else uiText("Retry", "Försök igen"))}
                    if(!timerStatus && !serviceReady) TextButton(onClick={sheet="access"}) {Text(uiText("Review access", "Kontrollera behörigheter"))}
                    if(failure != ServiceFailure.AUDIO_UNAVAILABLE) TextButton(onClick={sheet="background"}) {Text(uiText("Background settings", "Bakgrundsinställningar"))}
                }
            }
            "reminders" -> ReminderPicker(onBack = backToSettings, onDismiss = closeSheet)
            "block_all" -> BlockAllPicker(apps,loading,exceptions,store.blockAllMinutes,store.blockAllRemaining(),serviceReady,
                onDismiss={sheet=null},onSetup={sheet="access"},
                onMinutesChange=store::blockAllMinutes,
                onToggleException=store::toggleException,
                onStart={duration ->
                    if(store.blockAllRemaining()==0L) store.startBlockAll(duration,store.exceptions.value)
                    AppPauseService.reconcile(context); sheet=null
                },onRemove={store.stopBlockAll(); AppPauseService.reconcile(context); sheet=null})
            "history_info", "usage_history" -> SettingsSheet(onDismissRequest={sheet=null}) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=28.dp).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(18.dp)) {
                    BreathIcon(Mark.HISTORY)
                    Text(uiText("Meditation streaks count days with a completed meditation, allowing the configured calendar-day gap between meditations (3 days by default). For example, Monday and Thursday stay connected. Missed days add no streak days. Register meditation adds an outside-app completion on your chosen date, with Undo for the latest registration. It counts for streaks, sessions and reminder eligibility without adding minutes. Time in app includes actual running time from completed and stopped sessions, excluding pauses, split at local midnight.", "Meditationssviten räknar dagar med en slutförd meditation. Det får gå ett visst antal kalenderdagar mellan passen, tre som standard. Måndag och torsdag hör då till samma svit. Överhoppade dagar räknas inte. Med Registrera meditation kan du lägga till ett pass utanför appen på valfritt datum och ångra den senaste registreringen. Passet räknas för sviter, antal pass och påminnelser men lägger inte till minuter. Tid i appen räknar aktiv tid för slutförda och avbrutna pass, utan pauser. Tiden delas upp vid lokal midnatt."),lineHeight=24.sp)
                    Text(uiText("Limit streaks grow after each completed monitored day within limits. An over-limit approval breaks the streak that day. In Repeat opens, Not now, Back and an unfinished Task unlock preserve the streak, and those attempts still count toward total opens. Total opens combines Usage limits approvals and Repeat opens visits. Missing or unmonitored days cannot extend a streak. Saved outcomes from earlier versions may include declined repeat attempts.", "Sviten för användningsgränser växer efter varje avslutad dag med övervakning då du höll dig inom gränserna. Ett godkännande över gränsen bryter sviten samma dag. Vid Upprepade öppningar behåller du sviten om du väljer Inte nu, går tillbaka eller avbryter upplåsningsuppgiften. Försöken räknas ändå som öppningar. Antalet öppningar omfattar godkännanden vid Användningsgränser och besök vid Upprepade öppningar. Dagar utan data eller övervakning förlänger inte sviten. Äldre resultat kan även omfatta nekade försök till upprepade öppningar."),color=Quiet,lineHeight=24.sp)
                    Text(uiText("App time uses Android's available daily foreground-app totals, including One Breath and Settings, excluding Home, keyboards and system permission UI. Usage access is required; overlays are not required for history. Figures can be delayed, unavailable, or differ from screen time, especially in multi-window. Missing data is shown as a dash. Daily totals are saved locally when you view History; older Android data may expire between visits.", "Apptid använder Androids tillgängliga dagssummor för appar i förgrunden, även One Breath och Inställningar. Startskärmen, tangentbord och systemets behörighetsrutor räknas inte. Historik kräver åtkomst till användningsdata men inte rätt att visas ovanpå andra appar. Siffrorna kan vara fördröjda, saknas eller avvika från skärmtiden, särskilt vid flera fönster. Ett streck betyder att data saknas. Dagssummor sparas lokalt när du öppnar Historik. Äldre Android-data kan försvinna mellan besöken."),color=Quiet,lineHeight=24.sp)
                    Text(uiText("Week and Month show 7 or 30 days. Tap a bar for its day, use the arrows for earlier periods. Delta compares equal periods and is shown only with complete data and a nonzero previous total; today is partial. Only daily totals are retained, with no event timeline, screen content, account or uploads.", "Vecka och Månad visar 7 respektive 30 dagar. Tryck på en stapel för att välja dag och använd pilarna för tidigare perioder. Förändringen jämför lika långa perioder och visas bara om alla data finns och föregående summa inte är noll. Dagens värde är preliminärt. Bara dagssummor sparas. Det finns ingen händelselogg, skärminspelning, kontokoppling eller uppladdning."),color=Quiet,lineHeight=24.sp)
                    if(sheet=="usage_history") Button(onClick={
                        runCatching {context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,Uri.parse("package:${context.packageName}")))}
                            .onFailure {context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))}
                        sheet=null
                    },modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)) {Text(uiText("Usage access", "Åtkomst till användningsdata"))}
                }
            }
            "chimes", "time_chimes" -> ChimePicker(chimes, chimeEvent, session.status == TimerStatus.RUNNING, onDismiss={sheet=if(sheet=="time_chimes") "time" else null},
                onEventChange=store::chimeEvent, onChange=store::chimes)
            "time" -> MeditationTimeEditor(store, onDismiss={sheet=null}, onChimes={sheet="time_chimes"})
            "access", "settings_access" -> SettingsChildSheet(backToSettings.takeIf { sheet == "settings_access" }, closeSheet) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=28.dp).padding(bottom=30.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    if (sheet == "access") BreathIcon(Mark.BLOCK,modifier=Modifier.size(36.dp))
                    Text(uiText("Usage access lets One Breath notice which app opens. Display over other apps lets it show your pause. No accessibility service is used; screen contents are never read and nothing is sent anywhere.", "Åtkomst till användningsdata gör att One Breath kan se vilken app som öppnas. Behörigheten att visas ovanpå andra appar gör att pausen kan visas. Ingen tillgänglighetstjänst används. Skärminnehåll läses aldrig och inga uppgifter skickas vidare."),
                        color=Paper,fontSize=16.sp,lineHeight=25.sp,modifier=Modifier.padding(vertical=24.dp))
                    Text(uiText("Pauses stay on when One Breath is closed and restart after reboot or an app update. Queries sleep while the screen is off. In Background settings, allow unrestricted battery use and, if your phone offers it, auto-start. Detection can still be delayed. After force-stop or Android’s Stop control, reopen One Breath.", "Pauserna fortsätter när One Breath stängs och startar igen efter omstart eller uppdatering. Inga kontroller görs när skärmen är släckt. Tillåt obegränsad batterianvändning och, om det finns, automatisk start i bakgrundsinställningarna. Identifieringen kan ändå dröja. Öppna One Breath igen efter tvångsstopp eller om du har valt Stoppa i Android."),color=Quiet,lineHeight=23.sp)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick={
                        val action=if(!usageReady) Settings.ACTION_USAGE_ACCESS_SETTINGS else Settings.ACTION_MANAGE_OVERLAY_PERMISSION
                        runCatching { context.startActivity(Intent(action,Uri.parse("package:${context.packageName}"))) }
                            .onFailure { context.startActivity(Intent(action)) }
                    },modifier=Modifier.fillMaxWidth().height(60.dp),shape=RoundedCornerShape(22.dp)) {
                        Text(if(!usageReady) uiText("Usage access", "Åtkomst till användningsdata") else if(!overlayReady) uiText("Display over apps", "Visa ovanpå andra appar") else uiText("Review access", "Kontrollera behörigheter"))
                        Spacer(Modifier.width(12.dp)); BreathIcon(Mark.ARROW,color=Ink)
                    }
                    if(serviceReady) {
                        TextButton(onClick={ store.enable(true); AppPauseService.reconcile(context); sheet=if (sheet=="settings_access") "settings" else null },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text(uiText("Done", "Klar")) }
                    }
                }
            }
            "settings" -> SettingsSheet(onDismissRequest={sheet=null}) {
                val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
                Column(Modifier.verticalScroll(checkNotNull(settingsScroll)).padding(horizontal=settingsInset()).padding(bottom=24.dp)) {
                    SettingsToggle(uiText("Blocking", "Blockering"),enabled && serviceReady,Mark.BLOCK) {
                        if (serviceReady) store.enable(it) else sheet="settings_access"
                    }
                    SettingsRow(Mark.PREVIEW,uiText("Preview Block", "Förhandsvisa blockering")) { sheet="preview" }
                    SettingsRow(Mark.BELL,uiText("Reminders", "Påminnelser")) { sheet="reminders" }
                    Spacer(Modifier.height(20.dp))
                    SettingsRow(Mark.SHIELD,uiText("Background settings", "Bakgrundsinställningar")) { sheet="settings_background" }
                    if(Build.VERSION.SDK_INT<33) SettingsRow(Mark.MUTE,uiText("Notifications", "Aviseringar")) {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))
                    }
                    SettingsRow(Mark.INFO,uiText("How it works", "Så fungerar det")) { sheet="about" }
                    Text("One Breath · $version",color=Quiet,fontSize=12.sp,modifier=Modifier.padding(top=16.dp,bottom=8.dp))
                }
            }
            "background", "settings_background" -> SettingsChildSheet(backToSettings.takeIf { sheet == "settings_background" }, closeSheet) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal=28.dp).padding(bottom=32.dp),
                    verticalArrangement=Arrangement.spacedBy(20.dp)) {
                    if (sheet == "background") BreathIcon(Mark.SHIELD)
                    Text(uiText("App pauses stay active when you leave or swipe away One Breath. Enabled pauses restart after reboot and app updates. Android can still stop the app; reopen it after force-stop or Android’s Stop control.", "App-pauserna är aktiva även när du lämnar eller sveper bort One Breath. Aktiverade pauser startar igen efter omstart och appuppdateringar. Android kan ändå stoppa appen. Öppna den igen efter tvångsstopp eller om du har valt Stoppa i Android."),color=Paper,lineHeight=24.sp)
                    Text(uiText("In Android’s app settings, choose Battery and allow Unrestricted use. On phones with sleeping apps or auto-start controls, keep One Breath out of sleeping apps and allow auto-start. Names vary by phone. Monitoring sleeps while the screen is off and uses no wake lock.", "Välj Batteri i Androids appinställningar och tillåt obegränsad användning. Om telefonen har vilande appar eller automatisk start ska du undanta One Breath från vila och tillåta automatisk start. Namnen varierar mellan telefoner. Övervakningen vilar när skärmen är släckt och håller inte telefonen vaken."),color=Quiet,lineHeight=23.sp)
                    Button(onClick={ context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        "package:${context.packageName}".toUri())) },modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)) {
                        Text(uiText("App settings", "Appinställningar"))
                    }
                }
            }
            "about" -> SettingsChildSheet(backToSettings, closeSheet) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=28.dp).padding(bottom=32.dp),verticalArrangement=Arrangement.spacedBy(20.dp)) {
                    Text(uiText("Choose apps to block, then tap a chosen app for Usage limits or Repeat opens. Not now returns home; Open App lets that visit continue.", "Välj appar att blockera. Tryck på en vald app för att ställa in Användningsgränser eller Upprepade öppningar. Inte nu går till startskärmen. Öppna appen låter dig gå vidare."),lineHeight=24.sp)
                    Text(uiText("Block all starts a separate 1–180 minute countdown. Suggested exceptions include task-focused tools, maps, camera and recognised banking or authentication apps; review the list for your phone. Search to add exceptions; tap an excluded app to remove it. Exception changes save immediately, even without starting a block. Play starts the countdown; Back keeps your exception changes. While it runs, exceptions stay usable even if selected for regular blocking, and every other app gets Its all blocked with the remaining time. Keep Blocking or Back returns Home. Remove Block ends the countdown and regular app rules resume. Existing unlock windows cannot bypass Block all. The countdown survives closing the app and uses elapsed time; reboot clears it. Home, Settings, keyboards, permission UI and One Breath remain usable. Android’s Stop action stops both kinds of blocking. Block all adds no open counts or limit-streak days of its own.", "Blockera allt startar en separat nedräkning på 1–180 minuter. Bland föreslagna undantag finns verktyg, kartor, kamera och kända bank- och inloggningsappar. Granska listan för din telefon. Sök för att lägga till undantag och tryck på en undantagen app för att ta bort den. Ändringar sparas direkt, även om du inte startar blockeringen. Uppspelningsknappen startar nedräkningen. Tillbaka behåller undantagen. Under nedräkningen kan du använda undantagna appar även om de normalt blockeras. Övriga appar visar Allt är blockerat och återstående tid. Fortsätt blockera eller Tillbaka går till startskärmen. Ta bort blockering avslutar nedräkningen och återställer vanliga regler. Tidigare upplåsningar gäller inte under Blockera allt. Nedräkningen fortsätter när appen stängs och mäter förfluten tid. Omstart nollställer den. Startskärmen, Inställningar, tangentbord, behörighetsrutor och One Breath förblir tillgängliga. Stoppa i Android avslutar båda typerna av blockering. Blockera allt lägger inte till öppningar eller dagar i gränssviten."),color=Quiet,lineHeight=23.sp)
                    Text(uiText("Usage limits gives each new visit a pause. Set its daily allowance, unlock duration and optional Task unlock in the app settings. Presets show opens per day / minutes unlocked: 5/1 means five opens with a one-minute unlock each. Task unlock asks for five multiplication or exact-division answers in a row after Open App; a mistake resets progress. Not now or Back leaves without unlocking. Answers are not saved. Only completing the task counts an open and starts the unlock window. With Task unlock off, Open App unlocks immediately. Reopening during the window adds no count or pause; a continuous visit stays open after expiry. At the daily maximum, Open App turns red and says Maximum reached; it remains available. Counters reset at local midnight. History saves local daily totals and streaks.", "Användningsgränser ger en paus vid varje nytt besök. Ställ in dagsgräns, upplåsningstid och eventuell uppgift för upplåsning i appens inställningar. Förvalen visar öppningar per dag och upplåsta minuter. 5/1 betyder fem öppningar med en minuts upplåsning per gång. Med uppgift för upplåsning behöver du efter Öppna appen svara rätt fem gånger i rad på multiplikationer eller divisioner som går jämnt upp. Fel svar nollställer räknaren. Inte nu eller Tillbaka lämnar utan att låsa upp. Svaren sparas inte. Bara en slutförd uppgift räknas som en öppning och startar upplåsningen. Utan uppgift låser Öppna appen upp direkt. Om du återvänder under upplåsningen blir det ingen ny paus eller öppning. Ett pågående besök fortsätter när tiden går ut. Vid dagsgränsen blir Öppna appen röd och visar Gränsen är nådd, men går fortfarande att använda. Räknarna nollställs vid lokal midnatt. Historik sparar dagssummor och sviter lokalt."),color=Quiet,lineHeight=23.sp)
                    Text(uiText("Repeat opens counts returns to each app while regular blocking is on. The first open starts a fixed time window. A 5-open limit in 10 minutes lets the first five through and pauses on the sixth. Open App, or completing Task unlock, marks the day over limit and ignores further pauses until that same window ends. The open padlock and remaining time beside Open App show how long. Returns while ignored still count, as do attempts declined with Not now or Back. At expiry the counter and any pending pause clear. Editing the repeat rule, changing modes, removing the app or rebooting clears its window. One Breath stores each app’s active window and daily totals. Switching back retains the daily allowance and unlock duration.", "Upprepade öppningar räknar återbesök i varje app medan vanlig blockering är aktiv. Första öppningen startar en fast period. Med fem öppningar på tio minuter går de första fem igenom och den sjätte pausas. Öppna appen eller en slutförd upplåsningsuppgift markerar dagen som över gränsen och hoppar över pauser tills samma period tar slut. Det öppna hänglåset och tiden bredvid Öppna appen visar hur länge. Även återbesök under upplåsningen och försök som avvisas med Inte nu eller Tillbaka räknas. När perioden tar slut rensas räknaren och en eventuell paus. Ändrar du regeln, byter läge, tar bort appen eller startar om telefonen nollställs perioden. One Breath sparar varje apps aktiva period och dagssummor. Dagsgränsen och upplåsningstiden finns kvar om du byter tillbaka."),color=Quiet,lineHeight=23.sp)
                    Text(uiText("Usage access and display over apps are needed for pauses. Android may delay detection or stop monitoring to save power. Some apps hide overlays. Notification previews, split screen and picture-in-picture aren’t blocked.", "Pauser kräver åtkomst till användningsdata och behörighet att visas ovanpå andra appar. Android kan fördröja upptäckten eller stoppa övervakningen för att spara batteri. Vissa appar döljer överlägg. Förhandsvisningar av aviseringar, delad skärm och bild i bild blockeras inte."),color=Quiet,lineHeight=23.sp)
                    Text(uiText("Choose sounds and optional vibrations separately for Start, Interval and End in Chimes. Tap the bell beside the interval slider, or beside the total in time settings with the Chimes type selected. Start, Interval and End share one list. Use each section’s plus to preview and add any of the 24 sounds, including the same sound more than once. Drag a row by its grip to reorder it or move it to another section. Each row has Play/Stop and Remove. Sounds and vibrations rotate in their visible order, with a separate saved position for each section. Editing a list restarts only its rotation; previews do not advance it. An empty section is silent. In the add view, choose the sound or vibration icon. Vibrations occupy their own positions in the sequence, so the fourth interval entry can be a vibration. Existing paired sound/vibration choices stay paired when updating. Changes save immediately. Gong starts fuller, settles, then fades slowly over 32 seconds. Temple is a rounded 28-second bell; Singing bowl has gently pulsing overtones over 32 seconds; Shimmer is a brighter 30-second metallic tone. A new cue replaces the previous sound, so choose an interval longer than its fade to hear the whole tail. Removing every entry makes a section silent; interval Off skips the whole interval sequence. Changes apply to the next cue. Previews are available while the timer is not running. Resuming stays quiet. Vibration strength and Wave’s fade depend on your device; Android vibration settings and Do Not Disturb can suppress it. Timer bells and Chimes previews use alarm volume. Guided narration and its start/end bells use media volume and your selected media output. On Meditate, volume buttons adjust media volume for guided practices and alarm volume for timers. Sound still depends on device volume and Do Not Disturb settings. The timer keeps running with the screen off. Each seed around the timer is a sixtieth of the session and drifts off as time passes; blue seeds mark interval chimes.", "Under Signaler väljer du ljud och valfria vibrationer för Start, Intervall och Slut. Tryck på klockan vid intervallreglaget eller vid totaltiden i tidsinställningarna när Signaler är valt. Alla tre delar finns i samma lista. Tryck på plus i en del för att förhandslyssna och lägga till något av de 24 ljuden, även samma ljud flera gånger. Dra i handtaget för att ändra ordningen eller flytta en rad till en annan del. Varje rad har Spela upp, Stoppa och Ta bort. Ljud och vibrationer spelas i den ordning de visas. Varje del minns sin plats. Redigering börjar om från början i just den delen. Förhandslyssning flyttar inte fram positionen. En tom del är tyst. Välj ljud- eller vibrationsikonen när du lägger till något. Vibrationer har egna platser, så exempelvis den fjärde intervallsignalen kan vara en vibration. Äldre kombinationer av ljud och vibration behålls. Ändringar sparas direkt. Gong börjar fylligt, lugnar sig och klingar av under 32 sekunder. Tempel är en mjuk klockton på 28 sekunder, Klangskål har svagt pulserande övertoner i 32 sekunder och Skimmer är en ljusare metallisk ton på 30 sekunder. En ny signal ersätter den förra. Välj ett intervall längre än efterklangen om du vill höra hela ljudet. Ta bort alla poster för att tysta en del. Intervall Av hoppar över hela intervallföljden. Ändringar gäller från nästa signal. Du kan förhandslyssna när timern inte går. Ingen signal spelas vid återupptagning. Vibrationsstyrka och avtoningen i Våg beror på telefonen. Vibrationsinställningar och Stör ej kan tysta dem. Timern och förhandslyssningen använder larmvolymen. Guidning och dess start- och slutsignaler använder medievolymen och vald ljudutgång. Under Meditera styr volymknapparna medievolymen vid guidning och larmvolymen vid timer. Ljudet påverkas av volymen och Stör ej. Timern fortsätter med släckt skärm. Varje frö runt timern motsvarar en sextiondel av passet och glider iväg med tiden. Blå frön markerar intervallsignaler."),color=Quiet,lineHeight=23.sp)
                    Text(uiText("Try following a tone as it changes: its layers, pulses, and the point where it blends into surrounding sound. Notice the sense of sound being near or far, inside or outside, without needing an answer. Let attention rest in the quiet afterward. These are original synthesized listening cues; their names describe the sound, not recordings of traditional instruments or special therapeutic frequencies.", "Följ gärna hur en ton förändras. Lyssna på lagren, pulserna och ögonblicket då tonen smälter in i omgivningen. Lägg märke till om ljudet känns nära eller långt borta, inuti eller utanför, utan att behöva hitta något svar. Låt uppmärksamheten vila i tystnaden efteråt. Ljuden är specialgjorda syntetiska toner. Namnen beskriver hur de låter. De är inga inspelningar av traditionella instrument och har inga särskilda terapeutiska frekvenser."),color=Quiet,lineHeight=23.sp)
                    Text(uiText("Optional meditation reminders are in Settings → Reminders. Add separate day counts and local times; 0 days checks whether you completed a meditation today. Each rule repeats daily once its count is reached, until a completed session. About reminders explains timing and notification permission.", "Valfria meditationspåminnelser finns under Inställningar → Påminnelser. Lägg till olika dagantal och lokala tider. Noll dagar kontrollerar om du har mediterat i dag. Varje regel upprepas dagligen när gränsen är nådd tills du slutför ett pass. Om påminnelser förklarar tider och aviseringsbehörighet."),color=Quiet,lineHeight=23.sp)
                    Text(if(Build.VERSION.SDK_INT>=33)
                        uiText("Only enabling reminders asks for notification permission. Without it, timer and app-pause notices stay hidden. With it, use the Timer notifications and App-pause notifications shortcuts in About reminders to hide those categories in Android settings while keeping reminders. Android may still show One Breath in active apps while pauses or a timer are running. Stop them here or through Android’s active apps control.", "Bara påminnelser begär aviseringsbehörighet. Utan den döljs aviseringar för timern och app-pauser. Med behörighet kan du använda genvägarna Timeraviseringar och Aviseringar om app-pauser under Om påminnelser för att dölja kategorierna i Android och behålla påminnelserna. Android kan ändå visa One Breath bland aktiva appar när pauser eller timern är igång. Stoppa dem här eller via Androids kontroll för aktiva appar.")
                        else uiText("To hide notifications, turn them off in Notifications in settings. Pauses and the timer keep running; use this app to stop them.", "Stäng av aviseringar under Aviseringar i inställningarna om du vill dölja dem. Pauser och timer fortsätter. Stoppa dem i appen."),color=Quiet,lineHeight=23.sp)
                    Text(uiText("Tap the meditation name at the top to switch. Each meditation remembers your current edits. The upload-file icon resets it to its saved setup; the download-file icon saves the current setup. Plus copies the current setup as NEW MEDITATION. Use the pen to rename; names keep when you tap outside or press Enter. Delete appears while naming and asks first. Every preset can be deleted. Deleting keeps the current setup usable; Undo restores the latest deletion. Choose Chimes or any guided practice in time settings to recreate any type. Switching stops the current session and leaves the selected setup ready for Play.", "Tryck på meditationens namn högst upp för att byta. Varje meditation minns dina ändringar. Ikonen med pil upp återställer sparade inställningar. Ikonen med pil ned sparar aktuella inställningar. Plus kopierar inställningarna till NY MEDITATION. Använd pennan för att byta namn. Det sparas när du trycker utanför eller på Retur. Ta bort visas när du redigerar namnet och kräver bekräftelse. Alla förval kan tas bort. Nuvarande inställningar går fortfarande att använda. Ångra återställer det senast borttagna förvalet. Välj Signaler eller en guidad övning i tidsinställningarna för att återskapa en typ. Ett byte stoppar det pågående passet och gör det valda förvalet redo att startas."),color=Quiet,lineHeight=23.sp)
                    Text(uiText("Breath, Vision, Sound and Together start at ten minutes. Body Scan starts at fourteen. Glen guides all five. You can also choose Henry for Breath and Body Scan. Each new session varies the wording where alternatives are available. Pause and Resume keep the same recording. Tap the clock to adjust the pauses. Glen’s pauses vary by step. Even at zero, spoken phrases, listening cues and closing pauses stay intact. The clock shows an estimate until you start. A double chime marks the start and end.", "Andning, Syn, Ljud och Helhet börjar på tio minuter och Kroppsskanning på fjorton. Glen leder alla fem. Du kan också välja Henry för Andning och Kroppsskanning. Varje nytt pass varierar formuleringarna där det finns alternativ. Pausa och Fortsätt behåller samma inspelning. Tryck på klockan för att justera pauserna. Glens pauser varierar mellan stegen. Även vid noll finns allt tal, alla ljud i övningen och avslutningspauserna kvar. Klockan visar en uppskattad tid tills du startar. En dubbelsignal markerar början och slutet."),color=Quiet,fontSize=14.sp)
                    LanguageChoice()
                }
            }
        }
        appToEdit?.let { pkg ->
            apps.firstOrNull { it.packageName==pkg && pkg in selected }?.let { app ->
                AppSettings(app,links.usage(pkg,dailyOpens,allowances[pkg] ?: DEFAULT_DAILY_ALLOWANCE),unlockMinutes[pkg] ?: DEFAULT_UNLOCK_MINUTES,taskUnlock[pkg] == true,
                    initialMode=modes[pkg] ?: BlockingMode.USAGE_LIMITS,initialRepeatMax=store.repeatMax(pkg),initialRepeatMinutes=store.repeatMinutes(pkg),repeatUsage=store.repeatUsage(pkg),
                    apps=apps,selected=selected,linked=links.members(pkg),linkGroups=links,daily=dailyOpens,onLink={store.linkApp(pkg,it)},onUnlink=store::unlinkApp,
                    onDismiss={appToEdit=null},onChange={mode,limit,window,maximum,minutes,task -> store.saveAppSettings(pkg,mode,limit,window,maximum,minutes,task)},
                    onRemove={store.select(pkg); appToEdit=null})
            }
        }
        if (sheet == "preview") {
            androidx.compose.ui.window.Dialog(onDismissRequest=backToSettings,
                properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
                Box(Modifier.fillMaxSize()) {
                    AndroidView(factory={ PausePromptView(it,context.packageName,backToSettings,backToSettings) },modifier=Modifier.fillMaxSize())
                    IconAction(Mark.BACK,uiText("Back to settings", "Tillbaka till inställningar"),Modifier.safeDrawingPadding().padding(start=16.dp),onClick=backToSettings)
                }
            }
        }
    }
}

/** Direct setup and service recovery have no Settings parent. The handle and scrim always dismiss. */
@Composable
private fun SettingsChildSheet(onBack: (() -> Unit)?, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    SettingsSheet(onDismissRequest = onDismiss) {
        if (onBack != null) {
            BackHandler(onBack = onBack)
            IconAction(Mark.BACK, uiText("Back to settings", "Tillbaka till inställningar"), Modifier.padding(start=settingsInset()), onClick=onBack)
        }
        content()
    }
}

@Composable
private fun SettingsRow(mark: Mark,label: String,action: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=60.dp).clickable(role=Role.Button, onClick=action),verticalAlignment=Alignment.CenterVertically) {
        BreathIcon(mark,modifier=Modifier.padding(end=12.dp))
        Text(label,Modifier.weight(1f))
        Box(Modifier.width(48.dp),contentAlignment=Alignment.Center) { BreathIcon(Mark.ARROW,color=Quiet) }
    }
}

@Composable
private fun SettingsToggle(label: String,checked: Boolean,mark: Mark?=null,onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=60.dp).toggleable(checked,role=Role.Switch,onValueChange=onChange),
        verticalAlignment=Alignment.CenterVertically) {
        if(mark!=null) BreathIcon(mark,modifier=Modifier.padding(end=12.dp))
        Text(label,Modifier.weight(1f))
        SettingsSwitch(checked)
    }
}

@Composable
internal fun SettingsSwitch(checked: Boolean,modifier: Modifier=Modifier,onCheckedChange: ((Boolean) -> Unit)?=null) {
    Switch(checked=checked,onCheckedChange=onCheckedChange,modifier=modifier,
        colors=SwitchDefaults.colors(uncheckedThumbColor=Quiet,uncheckedTrackColor=Line,uncheckedBorderColor=Quiet))
}

/** Large on/off for blocking: the whole card is the control, the grass greys out when off. */
@Composable
private fun BlockStatus(ready: Boolean,enabled: Boolean,count: Int,monitoring: Boolean,remaining: Long,
    onBlockAll: () -> Unit,onSetup: () -> Unit,onStatus: () -> Unit,onToggle: () -> Unit) {
    val state=BlockingPresentation(enabled,ready && monitoring && count>0)
    val on=state.active
    val stalled=ready && enabled && count>0 && !monitoring
    val title=when { !ready -> uiText("Set up blocking", "Ställ in blockering"); stalled -> uiText("Blocking stopped", "Blockeringen har stoppats"); enabled -> uiText("Blocking", "Blockering"); else -> uiText("Blocking off", "Blockering av") }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Surface(onClick=onBlockAll,shape=RoundedCornerShape(26.dp),color=if(remaining>0) Sage.copy(alpha=.08f) else Panel,
            border=BorderStroke(1.dp,if(remaining>0) Sage.copy(alpha=.28f) else Line),
            modifier=Modifier.weight(.85f).semantics(mergeDescendants=true) {
                contentDescription=uiText("Block all", "Blockera allt")
                stateDescription=if(remaining>0) (if (AppLanguage.swedish) "${blockAllTime(remaining)} kvar, ${if(monitoring) "aktiv" else "inte aktiv"}" else "${blockAllTime(remaining)} remaining, ${if(monitoring) "running" else "not running"}") else uiText("Off", "Av")
            }) {
            Column(Modifier.heightIn(min=88.dp).padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterVertically)) {
                if(remaining>0) Text(blockAllTime(remaining),fontSize=17.sp,color=if(monitoring) Sage else Quiet)
                else BreathIcon(Mark.SHIELD,modifier=Modifier.size(22.dp))
                Text(uiText("Block all", "Blockera allt"),fontSize=15.sp,textAlign=TextAlign.Center)
            }
        }
    Surface(onClick=if(!ready) onSetup else onToggle,shape=RoundedCornerShape(26.dp),color=if(on) Sage.copy(alpha=.08f) else Panel,
        border=BorderStroke(1.dp,if(on) Sage.copy(alpha=.28f) else Line),
        modifier=Modifier.weight(1.15f).semantics(mergeDescendants=true) {
            contentDescription=title
            if(ready) { role=Role.Switch; stateDescription=state.stateDescription }
        }) {
        Row(Modifier.padding(12.dp).heightIn(min=64.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end=6.dp)) {
                Text(title,fontSize=15.sp,color=if(on || !ready) Paper else Quiet)
                if(ready) Text((if (AppLanguage.swedish) "$count ${if(count==1) "app" else "appar"}" else "$count ${if(count==1) "app" else "apps"}"),fontSize=13.sp,color=Quiet,modifier=Modifier.padding(top=2.dp))
            }
            if(!ready) BreathIcon(Mark.ARROW,color=Sage)
            else if(stalled) IconAction(Mark.INFO,uiText("Blocking status", "Blockeringsstatus"),onClick=onStatus)
            else Box(Modifier.alpha(if(enabled && !on) .5f else 1f)) {GrassSwitch(enabled)}
        }
    }
    }
}

/** A custom switch: the thumb is a small seed head that moves into a sage track. */
@Composable
fun GrassSwitch(on: Boolean) {
    val position by animateFloatAsState(if(on) 1f else 0f,tween(220),label="switch")
    Canvas(Modifier.size(width=58.dp,height=34.dp)) {
        val r=size.height/2
        drawRoundRect(lerp(Line,Sage,position),cornerRadius=androidx.compose.ui.geometry.CornerRadius(r,r))
        val c=Offset(r+(size.width-2*r)*position,r)
        drawCircle(lerp(Quiet,Ink,position),r-4.dp.toPx(),c)
        val dot=lerp(Ink,Sage,position)
        for(i in 0 until 8) {
            val a=i*PI/4
            drawLine(dot,Offset(c.x+cos(a).toFloat()*2.dp.toPx(),c.y+sin(a).toFloat()*2.dp.toPx()),
                Offset(c.x+cos(a).toFloat()*7.dp.toPx(),c.y+sin(a).toFloat()*7.dp.toPx()),1.2.dp.toPx(),StrokeCap.Round)
        }
        drawCircle(dot,1.6.dp.toPx(),c)
    }
}

@Composable
internal fun AppsScreen(apps: List<InstalledApp>,selected: Set<String>,loading: Boolean,daily: DailyOpens,
    allowances: Map<String,Int>,onSelect: (String) -> Unit,onSettings: (String) -> Unit,exceptionMode: Boolean=false,showChosen: Boolean=true,
    modes: Map<String,BlockingMode> = emptyMap(),repeatUsage: Map<String,AppDailyUsage> = emptyMap(),
    dailyUsage: Map<String,AppDailyUsage> = emptyMap(),links: LinkedApps = LinkedApps()) {
    var search by rememberSaveable { mutableStateOf("") }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tileHeight=if(exceptionMode) maxOf(64.dp,46.dp+with(LocalDensity.current) {14.sp.toDp()})
            else maxOf(88.dp,56.dp+with(LocalDensity.current) {29.sp.toDp()})
        val roomForRows=((maxHeight-172.dp)/(tileHeight+4.dp)).toInt().coerceIn(1,3)
        val exceptionRowCap=((maxHeight-256.dp)/(tileHeight+4.dp)).coerceIn(1f,2.33f)
        Column(Modifier.fillMaxSize()) {
            val chosen=apps.filter { it.packageName in selected }
            if(chosen.isNotEmpty() && showChosen) {
                val totalRows=(chosen.size+3)/4
                val rows=if(exceptionMode) minOf(totalRows.toFloat(),exceptionRowCap)
                    else minOf(totalRows,roomForRows).toFloat()
                Box(Modifier.fillMaxWidth().padding(top=if(exceptionMode) 8.dp else 0.dp,bottom=if(exceptionMode) 8.dp else 16.dp)) {
                Surface(shape=RoundedCornerShape(24.dp),color=Panel,border=BorderStroke(1.dp,Line),modifier=Modifier.fillMaxWidth()) {
                    LazyVerticalGrid(columns=GridCells.Fixed(4),modifier=Modifier.fillMaxWidth().height(rows*(tileHeight+4.dp)-4.dp+16.dp)
                        .semantics {contentDescription=if(exceptionMode) uiText("Excluded apps", "Undantagna appar") else uiText("Chosen apps", "Valda appar")},contentPadding=PaddingValues(8.dp),
                        horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp),overscrollEffect=null) {
                        items(chosen,key={it.packageName}) { app ->
                            val repeat=modes[app.packageName]==BlockingMode.REPEAT_OPENS
                            val usage=if(repeat) repeatUsage[app.packageName] ?: AppDailyUsage(0,DEFAULT_REPEAT_MAX)
                                else dailyUsage[app.packageName] ?: daily.usage(app.packageName,allowances[app.packageName] ?: DEFAULT_DAILY_ALLOWANCE)
                            AppTile(app,if(exceptionMode) null else usage,Modifier.fillMaxWidth().height(tileHeight),compact=true,
                                actionDescription=if(exceptionMode) (if (AppLanguage.swedish) "Ta bort undantaget för ${app.label}" else "Remove exception ${app.label}") else null,dense=exceptionMode,repeat=repeat,
                                linked=!exceptionMode && links.members(app.packageName).size>1) { onSettings(app.packageName) }
                        }
                    }
                }
                if(exceptionMode) Text(uiText("Excluded apps", "Undantagna appar"),fontSize=11.sp,lineHeight=14.sp,color=Quiet,
                    modifier=Modifier.align(Alignment.TopStart).offset(x=16.dp,y=(-8).dp).background(Panel)
                        .padding(horizontal=6.dp).clearAndSetSemantics {})
                }
            }
            OutlinedTextField(search,{search=it},modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(22.dp),
                placeholder={Text(uiText("Search", "Sök"),color=Quiet)},leadingIcon={ BreathIcon(Mark.SEARCH,color=Quiet) },
                trailingIcon={ if(search.isNotEmpty()) IconAction(Mark.CLOSE,uiText("Clear search", "Rensa sökning")) {search=""} },
                colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=Line,focusedBorderColor=Sage,
                    unfocusedContainerColor=Panel,focusedContainerColor=Panel))
            if(loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=12.dp),color=Sage,trackColor=Line)
            val filtered=apps.filter { it.packageName !in selected &&
                (it.label.contains(search,ignoreCase=true) || it.packageName.contains(search,ignoreCase=true)) }
            if(filtered.isEmpty() && !loading) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                Text(if(search.isNotBlank()) uiText("No matches", "Inga träffar") else uiText("No more apps", "Inga fler appar"),fontSize=14.sp,color=Quiet)
            } else LazyVerticalGrid(columns=GridCells.Adaptive(if(exceptionMode) 60.dp else 72.dp),modifier=Modifier.fillMaxSize().semantics {contentDescription=uiText("Available apps", "Tillgängliga appar")},
                horizontalArrangement=Arrangement.spacedBy(if(exceptionMode) 8.dp else 10.dp),verticalArrangement=Arrangement.spacedBy(if(exceptionMode) 8.dp else 12.dp),
                contentPadding=PaddingValues(top=10.dp,bottom=24.dp),overscrollEffect=null) {
                items(filtered,key={it.packageName}) { app ->
                    AppTile(app,null,Modifier.fillMaxWidth(),compact=exceptionMode,
                        actionDescription=if(exceptionMode) (if (AppLanguage.swedish) "Undanta ${app.label}" else "Exclude ${app.label}") else null,dense=exceptionMode) { onSelect(app.packageName) }
                }
            }
        }
    }
}

@Composable
internal fun AppTile(app: InstalledApp,usage: AppDailyUsage?,modifier: Modifier,compact: Boolean=false,
    actionDescription: String?=null,dense: Boolean=false,repeat: Boolean=false,linked: Boolean=false,checked: Boolean?=null,onClick: () -> Unit) {
    val maximum=usage?.let {if(repeat) it.exceeded else it.reached} == true
    Column(modifier.then(if(dense) Modifier.heightIn(min=64.dp) else Modifier).clip(RoundedCornerShape(18.dp))
        .background(if(checked==true) Sage.copy(alpha=.10f) else Color.Transparent)
        .semantics(mergeDescendants=true) {
            contentDescription=actionDescription ?: if(usage==null) (if (AppLanguage.swedish) "Lägg till ${app.label}" else "Add ${app.label}") else (if (AppLanguage.swedish) "Inställningar för ${app.label}" else "${app.label} settings")
            if(usage!=null) stateDescription=(if(linked) uiText("Shared, ", "Gemensamt, ") else "")+(if(repeat) uiText("Repeat opens: ", "Upprepade öppningar: ") else uiText("Today: ", "I dag: "))+usage.counter + if(maximum) uiText(", maximum reached", ", gränsen är nådd") else ""
        }.then(if(checked==null) Modifier.clickable(role=Role.Button,onClick=onClick)
            else Modifier.toggleable(value=checked,role=Role.Checkbox,onValueChange={onClick()}))
        .padding(vertical=if(compact) 4.dp else 8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.size(if(dense) 36.dp else if(compact) 44.dp else 60.dp),contentAlignment=Alignment.Center) {
            Image(app.icon.asImageBitmap(),null,Modifier.size(if(dense) 36.dp else 44.dp).clip(RoundedCornerShape(if(dense) 10.dp else 12.dp)))
            if(checked==true) BreathIcon(Mark.CHECK,modifier=Modifier.align(Alignment.BottomEnd).size(16.dp).background(Panel,CircleShape),color=Sage)
        }
        Text(app.label,Modifier.fillMaxWidth().padding(top=if(compact) 2.dp else 4.dp),fontSize=if(dense) 11.sp else 12.sp,color=if(usage==null) Quiet else Paper,
            lineHeight=if(dense) 13.sp else if(compact) 14.sp else androidx.compose.ui.unit.TextUnit.Unspecified,textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(usage!=null) Row(Modifier.padding(top=if(compact) 1.dp else 4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            if(repeat) BreathIcon(Mark.REPEAT,uiText("Repeat opens", "Upprepade öppningar"),modifier=Modifier.size(12.dp),color=if(maximum) OverAllowance else Quiet)
            if(linked) BreathIcon(Mark.LINK,uiText("Linked apps", "Länkade appar"),modifier=Modifier.size(12.dp),color=Quiet)
            Text(usage.counter,fontSize=13.sp,lineHeight=15.sp,color=if(maximum) OverAllowance else Sage)
        }
    }
}

@Composable
private fun AppSettings(app: InstalledApp,usage: AppDailyUsage,initialUnlock: Int,initialTask: Boolean,
    initialMode: BlockingMode,initialRepeatMax: Int,initialRepeatMinutes: Int,repeatUsage: AppDailyUsage,
    apps: List<InstalledApp>,selected: Set<String>,linked: Set<String>,linkGroups: LinkedApps,daily: DailyOpens,onLink: (String) -> Unit,onUnlink: (String) -> Unit,
    onDismiss: () -> Unit,onChange: (BlockingMode,Int,Int,Int,Int,Boolean) -> Unit,onRemove: () -> Unit) {
    var allowed by rememberSaveable(app.packageName) { mutableIntStateOf(usage.allowed) }
    var window by rememberSaveable(app.packageName) { mutableIntStateOf(initialUnlock) }
    var mode by rememberSaveable(app.packageName) { mutableStateOf(initialMode) }
    var repeatMax by rememberSaveable(app.packageName) { mutableIntStateOf(initialRepeatMax) }
    var repeatMinutes by rememberSaveable(app.packageName) { mutableIntStateOf(initialRepeatMinutes) }
    val repeat=mode==BlockingMode.REPEAT_OPENS
    var task by rememberSaveable(app.packageName) { mutableStateOf(initialTask) }
    fun save() { onChange(mode,allowed,window,repeatMax,repeatMinutes,task) }
    var reset by remember { mutableIntStateOf(0) }
    var pickingLinks by rememberSaveable(app.packageName) { mutableStateOf(false) }
    var ruleHelp by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val ruleScroll=rememberScrollState()
    SettingsSheet(onDismissRequest=onDismiss) {
        if(ruleHelp) {
            BackHandler { ruleHelp=false }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=28.dp).padding(bottom=24.dp),
                verticalArrangement=Arrangement.spacedBy(16.dp)) {
                IconAction(Mark.BACK,uiText("Back to app rule", "Tillbaka till appregeln")) {ruleHelp=false}
                Text(if(repeat) uiText("Repeat opens", "Upprepade öppningar") else uiText("Usage limits", "Användningsgränser"),color=Sage)
                Text(if(repeat)
                    (if (AppLanguage.swedish) "$repeatMax/$repeatMinutes betyder högst $repeatMax öppningar under en fast period på $repeatMinutes min. Första besöket startar perioden. Senare besök förlänger den aldrig. Nästa öppning över gränsen pausas." else "$repeatMax/$repeatMinutes means up to $repeatMax opens in a fixed $repeatMinutes-minute window. The first visit starts the window; later visits never extend it. The next open above the maximum pauses.")
                else (if (AppLanguage.swedish) "$allowed/$window betyder $allowed godkända öppningar per dag med $window min upplåsning efter varje godkännande. Återbesök under upplåsningen ger ingen ny paus eller öppning. Ett pågående godkänt besök fortsätter när tiden går ut." else "$allowed/$window means $allowed approved opens per day, with $window minutes unlocked after each approval. Reentry during that unlock adds no pause or count. An approved continuous visit stays open after expiry."),lineHeight=24.sp)
                Text(if(repeat)
                    uiText("Open App, or completing Task unlock, marks the day over limit and ignores further pauses until that original window ends. Returns still count. Not now, Back and unfinished tasks grant nothing and preserve the streak.", "Öppna appen eller en slutförd upplåsningsuppgift markerar dagen som över gränsen och hoppar över pauser tills den ursprungliga perioden är slut. Återbesök räknas ändå. Inte nu, Tillbaka och avbrutna uppgifter låser inte upp och bevarar sviten.")
                else uiText("At the daily allowance, the pause says Maximum reached. Open App remains available; approving above the allowance marks the day over limit. Not now and Back do not count. Counters reset at local midnight.", "Vid dagsgränsen visar pausen Gränsen är nådd. Du kan fortfarande välja Öppna appen. Ett godkännande över gränsen markerar dagen som över gränsen. Inte nu och Tillbaka räknas inte. Räknarna nollställs vid lokal midnatt."),color=Quiet,lineHeight=24.sp)
                Text(uiText("Task unlock", "Uppgift för upplåsning"),color=Sage)
                Text(uiText("After Open App, answer five multiplication or exact-division questions correctly in a row. A mistake resets progress. Only completion unlocks the app. Leaving or pressing Back grants nothing; answers and progress are not saved.", "Efter Öppna appen behöver du svara rätt fem gånger i rad på multiplikationer eller divisioner som går jämnt upp. Fel svar nollställer räknaren. Bara en slutförd uppgift låser upp appen. Om du lämnar eller går tillbaka får du ingen upplåsning. Svar och framsteg sparas inte."),color=Quiet,lineHeight=24.sp)
            }
        } else if(pickingLinks) {
            BackHandler { pickingLinks=false }
            val rule=if(repeat) (if (AppLanguage.swedish) "Upprepade öppningar · $repeatMax/$repeatMinutes min" else "Repeat opens · $repeatMax/$repeatMinutes min") else (if (AppLanguage.swedish) "Användningsgränser · $allowed/dag · $window min" else "Usage limits · $allowed/day · $window min")
            LinkedAppsPicker(app,apps,selected,linked,linkGroups,rule,
                linkOutcome={target -> if(repeat) null else linkGroups.link(app.packageName,target).usage(app.packageName,daily,allowed)},
                onLink,onUnlink,onBack={pickingLinks=false})
        } else {
        Column(Modifier.fillMaxWidth().verticalScroll(ruleScroll).padding(horizontal=28.dp).padding(bottom=24.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Image(app.icon.asImageBitmap(),null,Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
                IconAction(Mark.LINK,uiText("Link apps", "Länka appar"),color=if(linked.size>1) Sage else Quiet,
                    modifier=Modifier.semantics {stateDescription=(if (AppLanguage.swedish) "${linked.size} ${if(linked.size==1) "app" else "länkade appar"}" else "${linked.size} ${if(linked.size==1) "app" else "linked apps"}")}) {pickingLinks=true}
                if(linked.size>1) Text("${linked.size}",color=Quiet,fontSize=13.sp)
                Spacer(Modifier.weight(1f))
                IconAction(Mark.INFO,uiText("About app rules", "Om appregler")) {ruleHelp=true}
                TextButton(onClick=onRemove,modifier=Modifier.heightIn(min=48.dp)) {
                    Text(uiText("Remove", "Ta bort"),color=OverAllowance)
                }
            }
            Text(app.label,fontSize=16.sp,modifier=Modifier.padding(top=8.dp))
            if(linked.size>1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top=8.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)) {
                apps.filter {it.packageName in linked && it.packageName!=app.packageName}.forEach { member ->
                    Image(member.icon.asImageBitmap(),member.label,Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top=12.dp).height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                BlockingMode.entries.forEach { choice ->
                    FilterChip(selected=mode==choice,onClick={if(mode!=choice) {mode=choice; reset++; save()}},
                        label={Text(if(choice==BlockingMode.USAGE_LIMITS) uiText("Usage limits", "Användningsgränser") else uiText("Repeat opens", "Upprepade öppningar"),Modifier.fillMaxWidth(),fontSize=13.sp,lineHeight=17.sp,maxLines=2,textAlign=TextAlign.Center)},
                        modifier=Modifier.weight(1f).fillMaxHeight().heightIn(min=48.dp))
                }
            }
            Text(if(repeat) (if (AppLanguage.swedish) "${initialRepeatMinutes} min: ${repeatUsage.counter}" else "${initialRepeatMinutes}min: ${repeatUsage.counter}") else (if (AppLanguage.swedish) "I dag: ${usage.counter}" else "Today: ${usage.counter}"),fontSize=14.sp,
                color=if(if(repeat) repeatUsage.exceeded else usage.reached) OverAllowance else Quiet,modifier=Modifier.padding(top=6.dp,bottom=20.dp))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(if(repeat) uiText("Max opens", "Max öppningar") else uiText("Opens per day", "Öppningar per dag"),fontSize=14.sp,color=Quiet,textAlign=TextAlign.Center)
                    Box(Modifier.fillMaxWidth().height(240.dp),contentAlignment=Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(Sage.copy(alpha=.08f)))
                        NumberWheel(if(repeat) repeatMax else allowed,1..MAX_DAILY_ALLOWANCE,reset,Modifier.fillMaxWidth(),
                            if(repeat) uiText("Repeat opens wheel", "Hjul för upprepade öppningar") else uiText("Daily opens wheel", "Hjul för dagliga öppningar"),if(repeat) uiText("opens", "öppningar") else uiText("opens per day", "öppningar per dag")) {if(repeat) repeatMax=it else allowed=it; save()}
                    }
                }
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(if(repeat) uiText("Minutes", "Minuter") else uiText("Minutes unlocked", "Upplåsta minuter"),fontSize=14.sp,color=Quiet,textAlign=TextAlign.Center)
                    Box(Modifier.fillMaxWidth().height(240.dp),contentAlignment=Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(Sage.copy(alpha=.08f)))
                        NumberWheel(if(repeat) repeatMinutes else window,1..180,reset,Modifier.fillMaxWidth(),
                            if(repeat) uiText("Repeat minutes wheel", "Minuthjul för upprepningar") else uiText("Unlock minutes wheel", "Minuthjul för upplåsning"),uiText("minutes", "minuter")) {if(repeat) repeatMinutes=it else window=it; save()}
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                val presets=if(repeat) listOf(2 to 10,3 to 30,4 to 60) else listOf(5 to 1,10 to 10,4 to 20)
                presets.forEach { (opens,minutes) ->
                    FilterChip(selected=(if(repeat) repeatMinutes else window)==minutes && (if(repeat) repeatMax else allowed)==opens,
                        onClick={if(repeat) {repeatMinutes=minutes; repeatMax=opens} else {window=minutes; allowed=opens}; reset++; save()},label={Text("$opens/$minutes")},
                        modifier=Modifier.weight(1f).heightIn(min=48.dp).semantics {contentDescription=if(repeat) (if (AppLanguage.swedish) "$opens öppningar på $minutes min" else "$opens opens per $minutes minutes") else (if (AppLanguage.swedish) "$opens öppningar per dag, $minutes min" else "$opens opens per day, $minutes minutes")})
                }
            }
            SettingsToggle(uiText("Task unlock", "Uppgift för upplåsning"),task) { task=it; save() }
        }
        }
    }
}

@Composable
private fun MeditationScreen(minutes: Int,interval: Int,session: TimerSession,recording: GuidedRecording?,onTime: () -> Unit,onInterval: (Int) -> Unit,onChimes: () -> Unit,
    onPreset: (Int) -> Unit,onStart: () -> Unit,onPause: () -> Unit,onStop: () -> Unit,
    failure: ServiceFailure?,onFailureDetails: () -> Unit,
    guidedPauseSeconds: Int,onGuidedPause: (Int) -> Unit) {
    val activity=LocalActivity.current
    DisposableEffect(activity, recording?.id) {
        val previous=activity?.volumeControlStream
        activity?.volumeControlStream=if(recording != null) AudioManager.STREAM_MUSIC else AudioManager.STREAM_ALARM
        onDispose { if(previous!=null) activity.volumeControlStream=previous }
    }
    val active=session.status==TimerStatus.RUNNING || session.status==TimerStatus.PAUSED
    val editable=session.configurationEditable
    val intervalDisplay=if(active) (session.intervalMs/1000).toInt() else interval
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
            val side=minOf(maxWidth,maxHeight,360.dp)
            TimerFace(session,recording?.let { GuidedPauses.durationMs(it.id,guidedPauseSeconds) } ?: minutes * 60_000L,intervalDisplay,onTime,onStart,onPause,onStop,Modifier.size(side),
                timeEditLabel=if(recording==null) uiText("Set meditation duration", "Ange meditationstid") else uiText("Set guided pauses", "Ange pauser i guidningen"))
        }
        if(recording != null) {
            val pause = pauseLabel(recording.id)
            TextButton(onClick=onTime,enabled=editable,modifier=Modifier.heightIn(min=48.dp).semantics {
                contentDescription=(if (AppLanguage.swedish) "$pause $guidedPauseSeconds s" else "$pause $guidedPauseSeconds seconds")
                if(!editable) stateDescription=uiText("Pause meditation to change pauses", "Pausa meditationen för att ändra pauserna")
            }) { Text("$pause $guidedPauseSeconds s",color=if(editable) Sage else Quiet,fontSize=16.sp) }
        }
        if(failure != null) {
            Column(Modifier.fillMaxWidth().heightIn(max=180.dp).verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(failure.explanation,color=OverAllowance,fontSize=14.sp,lineHeight=20.sp,textAlign=TextAlign.Center)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick=onStart,modifier=Modifier.heightIn(min=48.dp)) {Text(if(session.status==TimerStatus.PAUSED) uiText("Resume", "Fortsätt") else uiText("Retry", "Försök igen"))}
                    IconAction(Mark.INFO,uiText("Meditation status", "Meditationsstatus"),onClick=onFailureDetails)
                }
            }
        }
        if(recording == null) {
        Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf(5,10,20,30).forEach { value ->
                val on=minutes==value && editable
                Surface(onClick={onPreset(value)},enabled=editable,shape=RoundedCornerShape(20.dp),
                    color=if(on) Sage.copy(alpha=.12f) else Panel,modifier=Modifier.weight(1f).semantics { contentDescription=(if (AppLanguage.swedish) "$value min" else "$value minutes") }) {
                    Text("$value",modifier=Modifier.padding(vertical=13.dp),fontSize=15.sp,textAlign=TextAlign.Center,
                        color=if(on) Sage else Quiet)
                }
            }
        }
        ChimeChoice(minutes,intervalDisplay,enabled=editable,onChoose=onInterval,onChimes=onChimes)
        }
        if(recording != null) GuidedDurationShortcuts(recording.id,guidedPauseSeconds,editable,onChange=onGuidedPause)
        Spacer(Modifier.height(16.dp))
    }
}

/** Duration-aware interval slider. Only its background is shared with the quick controls. */
@Composable
private fun ChimeChoice(minutes: Int,current: Int,enabled: Boolean,onChoose: (Int) -> Unit,onChimes: () -> Unit) {
    val choices=remember(minutes) {chimeIntervals(minutes)}
    val index=choices.indexOf(snapChime(current,minutes)).coerceAtLeast(0)
    Row(Modifier.fillMaxWidth().padding(top=10.dp).clip(RoundedCornerShape(22.dp)).background(Panel).padding(horizontal=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        IconAction(if(current==0) Mark.MUTE else Mark.BELL,uiText("Chimes", "Signaler"),color=if(current==0) Quiet else Sky,onClick=onChimes)
        Column(Modifier.weight(1f).padding(start=12.dp,top=8.dp,bottom=2.dp)) {
            Text(chimeLabel(current),fontSize=14.sp,color=if(current==0) Quiet else Sky)
            Slider(value=index.toFloat(),onValueChange={onChoose(choices[it.roundToInt()])},enabled=enabled,
                valueRange=0f..choices.lastIndex.toFloat(),steps=choices.size-2,
                modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).clearAndSetSemantics {
                    contentDescription=uiText("Interval chime", "Intervallsignal")
                    stateDescription=if(current==0) uiText("Off", "Av") else (if (AppLanguage.swedish) "Intervall: ${chimeLabel(current)}" else "Every ${chimeLabel(current)}")
                    progressBarRangeInfo=ProgressBarRangeInfo(index.toFloat(),0f..choices.lastIndex.toFloat(),choices.size-2)
                    if(!enabled) disabled()
                    setProgress { value ->
                        if(!enabled) false else {onChoose(choices[value.roundToInt().coerceIn(0,choices.lastIndex)]); true}
                    }
                },colors=SliderDefaults.colors(thumbColor=Sky,activeTrackColor=Sky,inactiveTrackColor=Line))
        }
    }
}

private fun smooth(x: Float)=x.coerceIn(0f,1f).let { it*it*(3f-2f*it) }

/**
 * The timer is a dandelion head of sixty seeds. Seeds leave one after another and every seed takes the same slow
 * flight (up to nine seconds), so short sessions simply have more seeds in the air at once; the last one is gone at
 * the end. Seeds at chime boundaries are sky blue. Time and controls sit inside the head.
 * Drawing reads a per-frame clock in the draw phase only, so the drift is smooth without recomposing every frame.
 */
@Composable
private fun TimerFace(session: TimerSession,readyDurationMs: Long,interval: Int,onTime: () -> Unit,
    onStart: () -> Unit,onPause: () -> Unit,onStop: () -> Unit,modifier: Modifier,timeEditable: Boolean = true,
    timeEditLabel: String = uiText("Set meditation duration", "Ange meditationstid")) {
    val active=session.status==TimerStatus.RUNNING || session.status==TimerStatus.PAUSED
    val running=session.status==TimerStatus.RUNNING
    val duration=if(active) session.durationMs else readyDurationMs
    val totalSeconds=(duration/1000).toInt().coerceAtLeast(1)
    val animation=rememberInfiniteTransition(label="breath")
    val breath=animation.animateFloat(0.975f,1.015f,infiniteRepeatable(tween(4000,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="breath radius")
    val clock=produceState(android.os.SystemClock.elapsedRealtime(),running) {
        if(running) while(true) withFrameMillis { value=android.os.SystemClock.elapsedRealtime() }
    }
    val chimeSeeds=remember(interval,totalSeconds) {
        if(interval<=0 || interval>=totalSeconds) emptySet()
        else (1..((totalSeconds-1)/interval)).map { (it*interval*60f/totalSeconds).roundToInt() }.filter { it in 1..59 }.toSet()
    }
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center) {
        val k=(maxWidth/300.dp).coerceIn(.72f,1.2f)
        Canvas(Modifier.fillMaxSize()) {
            val now=clock.value
            val remaining=when { running && !session.waitingForAudio -> (session.deadlineMs-now).coerceIn(0L,duration); active -> session.remainingMs; else -> duration }
            val elapsed=(duration-remaining).toFloat()
            val flight=min(9_000f,duration*.5f)
            val span=duration-flight
            val radius=size.minDimension/2*.86f*(if(running) breath.value else 1f)
            val c=center
            drawCircle(Sage.copy(alpha=.03f),radius*.66f)
            drawCircle(Line.copy(alpha=.7f),radius*.66f,style=Stroke(1.dp.toPx()))
            val stroke=1.1.dp.toPx()
            for(i in 0 until 60) {
                val f=((elapsed-span*i/60f)/flight).coerceIn(0f,1f)
                if(f>=1f) continue
                val e=smooth(f)
                val major=i%5==0
                val jitter=((sin(i*12.9898f)*43758.547f)%1f+1f)%1f   // stable 0..1 per seed, so each flies a little differently
                val angle=i*6f+e*(10f+14f*jitter)+sin(f*PI.toFloat()*2f+jitter*6f)*2.5f
                val a=Math.toRadians(angle-90.0)
                val inner=radius*(.70f+e*(.48f+.26f*jitter))
                val body=Offset(c.x+cos(a).toFloat()*inner,c.y+sin(a).toFloat()*inner)
                val base=when { i in chimeSeeds -> Sky; major -> Seed; else -> Quiet }
                val alpha=(if(major || i in chimeSeeds) .9f else .5f)*(1f-smooth((f-.3f)/.7f))
                drawSeed(body,angle+e*(12f+22f*jitter),radius*(if(major) .19f else .15f)*(1f-e*.2f),radius*.085f,base.copy(alpha=alpha),stroke)
            }
        }
        // Clicks on the face open the time sheet; the inner controls take their own clicks.
        Box(Modifier.size(maxWidth*.62f).clip(CircleShape)
            .then(if(timeEditable) Modifier.clickable(enabled=session.configurationEditable,onClickLabel=timeEditLabel,onClick=onTime) else Modifier)
            .semantics { contentDescription=(if (AppLanguage.swedish) "Meditationstid ${timeLabel(if(active) session.remainingMs else duration)}" else "Meditation duration ${timeLabel(if(active) session.remainingMs else duration)}") })
        Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.offset(y=4.dp*k)) {
            Text(timeLabel(if(active) session.remainingMs else duration),fontSize=(48*k).sp,fontWeight=FontWeight.ExtraLight,
                letterSpacing=(-1.5).sp,color=Paper,modifier=Modifier.clearAndSetSemantics { })
            Spacer(Modifier.height(10.dp*k))
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp*k)) {
                Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
                    if(active) IconAction(Mark.REFRESH,uiText("Reset timer", "Nollställ timer"),onClick=onStop)
                }
                FilledIconButton(onClick=if(running) onPause else onStart,modifier=Modifier.size(60.dp*k),shape=CircleShape,
                    colors=IconButtonDefaults.filledIconButtonColors(containerColor=Sage,contentColor=Ink)) {
                    BreathIcon(if(running) Mark.PAUSE else Mark.PLAY,if(running) uiText("Pause meditation", "Pausa meditationen") else if(session.status==TimerStatus.PAUSED) uiText("Resume meditation", "Fortsätt meditationen") else uiText("Start meditation", "Starta meditationen"),
                        Modifier.size(24.dp*k),Ink)
                }
                Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
                    if(active) IconAction(Mark.STOP,uiText("Stop meditation", "Stoppa meditationen"),onClick=onStop)
                }
            }
        }
    }
}


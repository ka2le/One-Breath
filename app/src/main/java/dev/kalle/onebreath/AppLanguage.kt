package dev.kalle.onebreath

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale

/** A process-wide preference, independent of the phone language and content settings. */
internal object AppLanguage {
    private const val KEY = "language"
    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("interface", Context.MODE_PRIVATE)

    var swedish by mutableStateOf(false)
        private set
    val locale: Locale get() = if (swedish) Locale.forLanguageTag("sv-SE") else Locale.ENGLISH

    fun load(context: Context) {
        restore(preferences(context).getString(KEY, null))
    }

    internal fun restore(code: String?) {
        swedish = code == "sv"
    }

    fun select(context: Context, useSwedish: Boolean) {
        preferences(context).edit().putString(KEY, if (useSwedish) "sv" else "en").apply()
        swedish = useSwedish
    }
}

internal fun uiText(english: String, svenska: String) =
    if (AppLanguage.swedish) svenska else english

@Composable
internal fun LanguageChoice(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val swedish = AppLanguage.swedish
    Box(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clickable(role = Role.Button) { open = true },
            verticalAlignment = Alignment.CenterVertically) {
            Text(uiText("App language", "Appspråk"), Modifier.weight(1f).padding(end = 12.dp))
            Text(if (swedish) "Svenska ▾" else "English ▾", color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.selectableGroup()) {
                listOf(false, true).forEach { sv ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = swedish == sv, role = Role.RadioButton) {
                            AppLanguage.select(context, sv)
                            open = false
                        }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = swedish == sv, onClick = null)
                        Text(if (sv) "Svenska" else "English", Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }
}

// Resolve enum captions on each read so a switch also updates existing objects.
internal fun enumText(english: String): String = if (!AppLanguage.swedish) english else when (english) {
    "Off" -> "Av"
    "Start" -> "Start"
    "Interval" -> "Intervall"
    "End" -> "Slut"
    "Chime" -> "Klang"
    "Double" -> "Dubbel"
    "Gong" -> "Gong"
    "Bowl" -> "Skål"
    "Wood" -> "Trä"
    "Temple" -> "Tempel"
    "Singing bowl" -> "Klangskål"
    "Shimmer" -> "Skimmer"
    "Clear chime" -> "Klar klang"
    "Small bell" -> "Liten klocka"
    "Clear chime, twice" -> "Klar klang, två gånger"
    "Two tones, a fifth apart" -> "Två toner, en kvint isär"
    "Bossed gong" -> "Gong med upphöjd mitt"
    "Great bell" -> "Stor klocka"
    "Rin bowl" -> "Rin-skål"
    "Crystal bowl" -> "Kristallskål"
    "Rosewood bar" -> "Rosenträstav"
    "Wooden fish" -> "Träfisk"
    "Zen rin" -> "Zen-rin"
    "Temple bell" -> "Tempelklocka"
    "Tibetan bowl" -> "Tibetansk skål"
    "Crystal bowl, low" -> "Kristallskål, låg ton"
    "Open fifths" -> "Öppna kvinter"
    "Wind-chime sparkle" -> "Glittrande vindspel"
    "Single" -> "Enkel"
    "Triple" -> "Trippel"
    "Wave" -> "Våg"
    "Not tracked" -> "Ej registrerat"
    "On track · today" -> "Inom gränsen · i dag"
    "Within limits" -> "Inom gränserna"
    "Over limit" -> "Över gränsen"
    "Meditation" -> "Meditation"
    "Limits" -> "Gränser"
    "App time" -> "Apptid"
    "Chimes" -> "Signaler"
    "Guided Vision" -> "Guidad syn"
    "Guided Sound" -> "Guidat ljud"
    "Guided Together" -> "Guidad helhet"
    "Breath" -> "Andning"
    "Body Scan" -> "Kroppsskanning"
    "Vision" -> "Syn"
    "Sound" -> "Ljud"
    "Together" -> "Helhet"
    "Guided Breath" -> "Guidad andning"
    "Guided Body Scan" -> "Guidad kroppsskanning"
    else -> english
}

// Translate only the original starter captions, leaving custom names and their IDs intact.
internal val MeditationPreset.displayName: String
    get() = when {
        id == "default-timer" && name == "Default" -> uiText(name, "Standard")
        id == "guided-meditation" && name == "Breath" -> uiText(name, "Andning")
        id == "body-scan" && name == "Body Scan" -> uiText(name, "Kroppsskanning")
        GuidedMeditations.additions.any { it.id == id && it.title == name } -> enumText(name)
        name == "NEW MEDITATION" -> uiText(name, "NY MEDITATION")
        else -> name
    }

internal fun Context.interfaceContext(): Context = createConfigurationContext(
    android.content.res.Configuration(resources.configuration).apply { setLocale(AppLanguage.locale) }
)

@Composable
internal fun LocalizedInterface(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val current = androidx.compose.ui.platform.LocalConfiguration.current
    val resources = remember(current, AppLanguage.swedish) { context.interfaceContext().resources }
    CompositionLocalProvider(
        androidx.compose.ui.platform.LocalConfiguration provides resources.configuration,
        androidx.compose.ui.platform.LocalResources provides resources,
        content = content
    )
}

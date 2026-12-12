package dev.kalle.onebreath

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Presets name a setup; the type, narrator and cue controls belong to that setup. */
@Composable
fun MeditationTimeEditor(store: BreathStore, onDismiss: () -> Unit, onChimes: () -> Unit) {
    val presets by store.presets.collectAsStateWithLifecycle()
    val selected by store.editingPreset.collectAsStateWithLifecycle()
    // Working controls remain usable when every preset has been deleted.
    val minutes by store.duration.collectAsStateWithLifecycle()
    val interval by store.intervalSeconds.collectAsStateWithLifecycle()
    val audio by store.guidedAudioId.collectAsStateWithLifecycle()
    val pause by store.guidedPauseSeconds.collectAsStateWithLifecycle()
    val cues by store.chimes.collectAsStateWithLifecycle()
    val preset = presets.firstOrNull { it.id == selected }
    val configuration = MeditationConfiguration(minutes, interval, cues, audio, pause).normalized()
    val name = preset?.displayName ?: uiText("NEW MEDITATION", "NY MEDITATION")
    var editing by rememberSaveable(selected) { mutableStateOf(false) }
    var draft by rememberSaveable(selected) { mutableStateOf(name) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun keepName(value: String) {
        if (value == name) return
        if(preset != null) store.renamePreset(preset.id, value)
        else if(value.isNotBlank()) store.saveCurrentPreset(value)
    }
    fun finishName() {
        if(!editing) return
        editing = false
        keepName(draft)
        focus.clearFocus(); keyboard?.hide()
    }
    DisposableEffect(selected) {
        onDispose { if(editing) keepName(draft) }
    }
    val backgroundTap by rememberUpdatedState(::finishName)
    val recording = GuidedMeditations.find(configuration.guidedAudioId)
    val density = LocalDensity.current
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val topInset = WindowInsets.safeDrawing.getTop(density)
    val bottomInset = maxOf(WindowInsets.safeDrawing.getBottom(density), WindowInsets.ime.getBottom(density))
    // Keep the host sheet's top gap and handle above the keyboard rather than panning them offscreen.
    val contentHeight = (with(density) { (windowHeight - topInset - bottomInset).toDp() } - 72.dp).coerceAtLeast(1.dp)
    SettingsSheet(onDismissRequest = { finishName(); onDismiss() }) {
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = contentHeight)) {
            val wheelHeight = (maxHeight - 280.dp).coerceIn(144.dp, 240.dp)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .pointerInput(Unit) { detectTapGestures(onTap = { backgroundTap() }) }
                .padding(horizontal = 24.dp).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        if(editing) PresetNameEditor(selected ?: "working", name, 0, draft,
                            onChange = { draft = it },
                            onBlur = { value -> if(editing) { editing = false; keepName(value) } },
                            onDone = ::finishName)
                        else Text(name, Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable { draft = name; editing = true }
                            .semantics { contentDescription = (if (AppLanguage.swedish) "Byt namn på förvalet $name" else "Rename preset $name") }
                            .wrapContentHeight(Alignment.CenterVertically),
                            color = Paper, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    EditorDropdown(uiText("Meditation type", "Meditationstyp"), MeditationType.of(configuration).label,
                        MeditationType.entries, { it.label }, beforeExpand = ::finishName,
                        onChoose = { type -> finishName(); store.meditationType(type) })
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if(recording == null) PresetAction(Mark.BELL, uiText("Chime settings", "Signalinställningar")) { finishName(); onChimes() }
                    }
                    Text(timeLabel(configuration.durationMs), fontSize = 32.sp, fontWeight = FontWeight.Light, color = Paper,
                        modifier = Modifier.semantics {
                            contentDescription = (if (AppLanguage.swedish) "${if(recording != null) "Guidad meditation" else "Meditation"}, totalt ${timeLabel(configuration.durationMs)}" else "${if(recording != null) "Guided" else "Meditation"} total ${timeLabel(configuration.durationMs)}")
                        })
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        if(recording != null && GuidedVoice.options(recording.id).size > 1) EditorDropdown((if (AppLanguage.swedish) "Röst för $name" else "Voice for $name"), GuidedVoice.selected(configuration).label,
                            GuidedVoice.options(recording.id), { it.label }, beforeExpand = ::finishName,
                            onChoose = { voice -> finishName(); store.guidedVoice(voice) })
                    }
                }
                if(recording != null) GuidedPausePicker(recording, configuration.guidedPauseSeconds!!,
                    onChange = { seconds ->
                        finishName()
                        if(store.guidedAudioId.value == recording.id) store.guidedPauseSeconds(seconds)
                    }, wheelHeight = wheelHeight)
                else key(MeditationType.CHIMES) {
                    TimePicker(configuration.minutes, configuration.intervalSeconds) { newMinutes, newInterval ->
                        finishName(); store.duration(newMinutes); store.intervalSeconds(newInterval)
                    }
                }
            }
        }
    }
}

/** The same anchored choice pattern serves type and its contextual voice. */
@Composable
private fun <T> EditorDropdown(description: String, currentLabel: String, options: List<T>, label: (T) -> String,
    beforeExpand: () -> Unit, onChoose: (T) -> Unit) {
    var expanded by rememberSaveable(description) { mutableStateOf(false) }
    Box {
        TextButton(onClick = { beforeExpand(); expanded = true }, modifier = Modifier.widthIn(max = 160.dp).heightIn(min = 48.dp)
            .semantics {
                contentDescription = "$description, $currentLabel"
                stateDescription = if(expanded) uiText("Expanded", "Utfälld") else uiText("Collapsed", "Hopfälld")
            }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(currentLabel, Modifier.weight(1f, fill = false), color = Sage, fontSize = 14.sp, maxLines = 2)
            Spacer(Modifier.width(6.dp))
            BreathIcon(Mark.DOWN, modifier = Modifier.size(16.dp), color = Quiet)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = Panel) {
            options.forEach { option ->
                val chosen = label(option) == currentLabel
                DropdownMenuItem(text = { Text(label(option), color = if(chosen) Sage else Paper) },
                    onClick = { expanded = false; onChoose(option) },
                    trailingIcon = { if(chosen) BreathIcon(Mark.CHECK, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp).semantics {
                        contentDescription = (if (AppLanguage.swedish) "Välj ${if(description.startsWith("Röst")) "röst" else "typ"}: ${label(option)}" else "Choose ${if(description.startsWith("Voice")) "voice" else "type"} ${label(option)}")
                        selected = chosen
                        role = Role.RadioButton
                    })
            }
        }
    }
}

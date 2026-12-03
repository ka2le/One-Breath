package dev.kalle.onebreath

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PresetPicker(store: BreathStore, onDismiss: () -> Unit) {
    val presets by store.presets.collectAsStateWithLifecycle()
    val deletion by store.presetDeletion.collectAsStateWithLifecycle()
    val editing by store.editingPreset.collectAsStateWithLifecycle()
    val minutes by store.duration.collectAsStateWithLifecycle()
    val interval by store.intervalSeconds.collectAsStateWithLifecycle()
    val cues by store.chimes.collectAsStateWithLifecycle()
    val timer by store.timer.collectAsStateWithLifecycle()
    val guided by store.guidedAudioId.collectAsStateWithLifecycle()
    val mixItUp by store.mixItUp.collectAsStateWithLifecycle()
    val current = MeditationConfiguration(minutes, interval, cues, guided, mixItUp).normalized()
    val active = timer.status in setOf(TimerStatus.RUNNING, TimerStatus.PAUSED)
    var naming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var info by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    fun load(id: String) {
        if(store.loadPreset(id)) {
            focusManager.clearFocus()
            keyboardController?.hide()
            onDismiss()
        }
    }
    BackHandler(naming || info) { naming = false; info = false }
    SettingsSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconAction(if(naming || info) Mark.BACK else Mark.CLOSE, if(naming || info) "Back to presets" else "Close presets") {
                    if(naming || info) { naming = false; info = false } else onDismiss()
                }
                Spacer(Modifier.weight(1f))
                if(!info) IconAction(Mark.INFO, "About meditation presets") { info = true }
            }
            when {
                info -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Presets are optional snapshots of duration, interval and all Start, Interval and End sounds and vibrations. Your normal settings and Play work without a preset.", lineHeight = 24.sp)
                    Text("Tap a preset name to rename it in place. Names save as you type. Tap its duration or arrow to load it into your usual controls. Edit there, then return here and use Save changes beside that preset to replace its settings. Save current as preset makes another copy.", color = Quiet, lineHeight = 24.sp)
                    Text("Breath and Body Scan are ten-minute local recordings with a double chime before and after and no interval chimes. Breath's Mix it up changes openings and middle order for the next new session; Pause and Resume keep its choices. Body Scan follows your body from feet to head. Default keeps your timer setup.", color = Quiet, lineHeight = 24.sp)
                    Text("Loading never starts meditation and is unavailable while a session is running or paused. Cue rotation restarts from the first entry when loaded. Deleting a preset leaves your current settings unchanged.", color = Quiet, lineHeight = 24.sp)
                    Text("Undo restores the most recently deleted snapshot without loading it. It stays available until used, dismissed, replaced by another deletion or the app process ends.", color = Quiet, lineHeight = 24.sp)
                }
                naming -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Name") }, shape = RoundedCornerShape(18.dp))
                    Button(onClick = { if(store.saveCurrentPreset(name)) { naming = false; name = "" } }, enabled = name.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Save current as preset") }
                }
                else -> {
                    deletion?.let { deleted ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Deleted ${deleted.preset.name}", Modifier.weight(1f), color = Quiet, fontSize = 14.sp)
                            TextButton(onClick = { store.undoPresetDeletion() }, modifier = Modifier.heightIn(min = 48.dp)
                                .semantics { contentDescription = "Undo deletion of ${deleted.preset.name}" }) { Text("Undo") }
                            IconAction(Mark.CLOSE, "Dismiss preset undo") { store.dismissPresetUndo() }
                        }
                    }
                    if(presets.isEmpty()) Text("No presets", color = Quiet, modifier = Modifier.padding(16.dp))
                    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().semantics { contentDescription = "Saved meditation presets" }, verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)) {
                        items(presets, key = { it.id }) { preset ->
                            Surface(shape = RoundedCornerShape(18.dp), color = Ink.copy(alpha = .5f)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                        PresetName(preset, store)
                                        Row(Modifier.heightIn(min = 48.dp).fillMaxWidth().clickable(enabled = !active) {
                                            load(preset.id)
                                        }.semantics { contentDescription = "Load ${preset.name} to edit" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(if(preset.configuration.guidedAudioId != null) timeLabel(preset.configuration.durationMs) else "${preset.configuration.minutes} min", color = Quiet, fontSize = 12.sp)
                                            BreathIcon(if(preset.configuration.intervalSeconds==0) Mark.MUTE else Mark.BELL, modifier=Modifier.size(14.dp), color=Quiet)
                                            Text(chimeLabel(preset.configuration.intervalSeconds), color = Quiet, fontSize = 12.sp)
                                        }
                                    }
                                    IconButton(onClick = { load(preset.id) }, enabled = !active,
                                        modifier = Modifier.size(48.dp)) { BreathIcon(Mark.ARROW, "Load preset ${preset.name}", color = if(active) Quiet else Sage) }
                                    if(editing == preset.id) {
                                        val changed = current != preset.configuration
                                        IconButton(onClick = { store.saveCurrentPreset(preset.name, preset.id) }, enabled = changed,
                                            modifier = Modifier.size(48.dp).semantics { contentDescription = if(changed) "Save changes to ${preset.name}" else "${preset.name} is saved" }) {
                                            BreathIcon(if(changed) Mark.SAVE else Mark.CHECK, color = if(changed) Sage else Quiet)
                                        }
                                    }
                                    IconAction(Mark.CLOSE, "Delete preset ${preset.name}") { store.removePreset(preset.id) }
                                }
                            }
                        }
                    }
                    if(guided != null && presets.none { it.configuration.guidedAudioId == null }) {
                        TextButton(onClick = {
                            if(store.useTimer()) { focusManager.clearFocus(); keyboardController?.hide(); onDismiss() }
                        }, enabled = !active, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Use timer") }
                    }
                    TextButton(onClick = { naming = true; name = "" }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        BreathIcon(Mark.ADD); Spacer(Modifier.width(8.dp)); Text("Save current as preset")
                    }
                }
            }
        }
    }
}

/** Routine names edit on the actual row; blank drafts never erase a saved name. */
@Composable
private fun PresetName(preset: MeditationPreset, store: BreathStore) {
    var draft by rememberSaveable(preset.id) { mutableStateOf(preset.name) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(preset.name) {
        if(!focused) {
            draft = preset.name
        }
    }
    BasicTextField(draft, { value ->
        draft = value.replace("\n", "").take(80)
        if(draft.isNotBlank()) store.renamePreset(preset.id, draft)
    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).onFocusChanged { focused = it.isFocused }
        .semantics { contentDescription = "Preset name ${preset.name}" },
        textStyle = TextStyle(color = Paper, fontSize = 15.sp, lineHeight = 21.sp),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Sage),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if(draft.isNotBlank()) { focus.clearFocus(); keyboard?.hide() } }),
        decorationBox = { field -> Column(Modifier.padding(top = 12.dp)) {
            field()
            if(draft.isBlank()) Text("Name required", color = OverAllowance, fontSize = 12.sp)
        } })
}

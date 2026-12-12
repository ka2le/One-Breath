@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** A single anchored selector: row taps select; only the pen enters name editing. */
@Composable
fun PresetMenu(store: BreathStore, modifier: Modifier = Modifier) {
    val presets by store.presets.collectAsStateWithLifecycle()
    val selected by store.editingPreset.collectAsStateWithLifecycle()
    val deletion by store.presetDeletion.collectAsStateWithLifecycle()
    val current = presets.firstOrNull { it.id == selected }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var draft by rememberSaveable { mutableStateOf("") }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var nameFocusRequest by remember { mutableIntStateOf(0) }
    val windowSize = LocalWindowInfo.current.containerSize
    val menuHeight = with(LocalDensity.current) { minOf(480.dp, windowSize.height.toDp() * .65f) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun commitName() {
        editing?.let { id -> if (presets.find { it.id == id }?.displayName != draft) store.renamePreset(id, draft) }
        editing = null
        focus.clearFocus(); keyboard?.hide()
    }
    fun dismiss() { commitName(); deleting = null; expanded = false }
    Box(modifier) {
        TextButton(onClick = { if(expanded) dismiss() else expanded = true }, modifier = Modifier.heightIn(min = 48.dp)
            .semantics {
                contentDescription = (if (AppLanguage.swedish) "Meditationsförval, ${current?.displayName ?: "NY MEDITATION"}" else "Meditation presets, ${current?.displayName ?: "NEW MEDITATION"}")
                stateDescription = if(expanded) uiText("Expanded", "Utfälld") else uiText("Collapsed", "Hopfälld")
            }) {
            Text(current?.displayName ?: uiText("NEW MEDITATION", "NY MEDITATION"), Modifier.weight(1f, fill = false), color = Sage, fontSize = 16.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            BreathIcon(Mark.DOWN, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = ::dismiss,
            modifier = Modifier.widthIn(min = 280.dp, max = 360.dp).heightIn(max = menuHeight),
            containerColor = Panel, shape = RoundedCornerShape(20.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                PresetAction(Mark.LOAD, (if (AppLanguage.swedish) "Återställ ${current?.displayName.orEmpty()} till sparade inställningar" else "Reset ${current?.displayName.orEmpty()} to saved setup"), enabled = current != null) { commitName(); store.resetPreset() }
                PresetAction(Mark.SAVE, (if (AppLanguage.swedish) "Spara inställningarna för ${current?.displayName ?: "NY MEDITATION"}" else "Save current setup for ${current?.displayName ?: "NEW MEDITATION"}")) { commitName(); store.savePreset() }
                PresetAction(Mark.ADD, uiText("New meditation from current setup", "Ny meditation med nuvarande inställningar")) { commitName(); store.newPreset(); expanded = false }
            }
            presets.forEach { preset ->
                key(preset.id) {
                    Column(Modifier.fillMaxWidth().background(if(preset.id == selected) Sage.copy(alpha = .09f) else Color.Transparent)) {
                        Row(Modifier.fillMaxWidth().clickable {
                            commitName()
                            if(store.loadPreset(preset.id)) dismiss()
                        }.semantics {
                            contentDescription = (if (AppLanguage.swedish) "Ladda förvalet ${preset.displayName}" else "Load preset ${preset.displayName}")
                            this.selected = preset.id == selected
                        }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                if(editing == preset.id) {
                                    PresetNameEditor(preset.id, preset.displayName, nameFocusRequest, draft, onChange = { draft = it },
                                        onBlur = { value -> if (value != preset.displayName) store.renamePreset(preset.id, value) }, onDone = ::commitName)
                                } else Text(preset.displayName, color = if(preset.id == selected) Sage else Paper, fontSize = 16.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(if(preset.current.guidedAudioId == null)
                                    "${preset.current.minutes} min · ${chimeLabel(preset.current.intervalSeconds)}"
                                    else "${MeditationType.of(preset.current).label} · ${timeLabel(preset.current.durationMs)}", color = Quiet, fontSize = 12.sp)
                            }
                            if(editing == preset.id) {
                                PresetAction(Mark.DELETE, (if (AppLanguage.swedish) "Ta bort förvalet ${preset.displayName}" else "Delete preset ${preset.displayName}"), color = OverAllowance) { deleting = preset.id }
                            }
                            PresetAction(Mark.EDIT, (if (AppLanguage.swedish) "Byt namn på förvalet ${preset.displayName}" else "Rename preset ${preset.displayName}"), color = Quiet) {
                                if(editing != preset.id) {
                                    commitName(); draft = preset.displayName; editing = preset.id; deleting = null
                                }
                                nameFocusRequest++
                            }
                        }
                        if(deleting == preset.id) {
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text((if (AppLanguage.swedish) "Ta bort ${preset.displayName}?" else "Delete ${preset.displayName}?"), Modifier.weight(1f), color = Paper, fontSize = 14.sp)
                                TextButton(onClick = { deleting = null }) { Text(uiText("Keep", "Behåll")) }
                                TextButton(onClick = { commitName(); store.removePreset(preset.id); deleting = null }) { Text(uiText("Delete", "Ta bort"), color = OverAllowance) }
                            }
                        }
                    }
                }
            }
            deletion?.let { removed ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (AppLanguage.swedish) "Tog bort ${removed.preset.displayName}" else "Deleted ${removed.preset.displayName}"), Modifier.weight(1f), fontSize = 12.sp, color = Quiet)
                    TextButton(onClick = { store.undoPresetDeletion() }, modifier = Modifier.semantics {
                        contentDescription = (if (AppLanguage.swedish) "Ångra borttagningen av ${removed.preset.displayName}" else "Undo deletion of ${removed.preset.displayName}")
                    }) { Text(uiText("Undo", "Ångra")) }
                    IconAction(Mark.CLOSE, uiText("Dismiss preset undo", "Stäng alternativet att ångra")) { store.dismissPresetUndo() }
                }
            }
        }
    }
}

@Composable
internal fun PresetAction(mark: Mark, description: String, color: Color = Sage, enabled: Boolean = true, onClick: () -> Unit) {
    TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(description) } }, state = rememberTooltipState()) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp).semantics {
            contentDescription = description
            if(!enabled) stateDescription = uiText("No saved preset selected", "Inget sparat förval valt")
        }) { BreathIcon(mark, color = if(enabled) color else Quiet.copy(alpha = .4f)) }
    }
}

@Composable
internal fun PresetNameEditor(id: String, name: String, focusRequest: Int, draft: String, onChange: (String) -> Unit, onBlur: (String) -> Unit, onDone: () -> Unit) {
    val requester = remember(id) { FocusRequester() }
    var hadFocus by remember(id) { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(id, focusRequest) { requester.requestFocus(); keyboard?.show() }
    BasicTextField(draft, { onChange(it.replace("\n", "").take(80)) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(requester)
            .onFocusChanged { state ->
                if(hadFocus && !state.isFocused) onBlur(draft)
                hadFocus = state.isFocused
            }.semantics { contentDescription = uiText("Meditation name", "Meditationens namn") },
        singleLine = true, textStyle = TextStyle(color = Paper, fontSize = 16.sp), cursorBrush = SolidColor(Sage),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) {
            if(draft.isEmpty()) Text(name, color = Quiet, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            field()
        } })
}

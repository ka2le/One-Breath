@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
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
    val preview by store.guidedPreview.collectAsStateWithLifecycle()
    val selected by store.editingPreset.collectAsStateWithLifecycle()
    val deletion by store.presetDeletion.collectAsStateWithLifecycle()
    val current = presets.firstOrNull { it.id == selected }
    val audio by store.guidedAudioId.collectAsStateWithLifecycle()
    val guide = GuidedMeditations.find(audio)?.takeIf { current == null }
    val custom = uiText("Custom", "Egen")
    val title = when {
        current != null -> current.displayName
        guide != null -> {
            val voice = GuidedVoice.selected(guidedConfiguration(guide)).label
            "${enumText(guide.title)} · $voice"
        }
        else -> custom
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var draft by rememberSaveable { mutableStateOf("") }
    var revealUndo by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var nameFocusRequest by remember { mutableIntStateOf(0) }
    // After an edit, reopen at the save action even if the last loaded row was far down.
    val menuScroll = rememberScrollState()
    LaunchedEffect(selected) {
        if(selected == null && !expanded) menuScroll.scrollTo(0)
    }
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val ime = WindowInsets.ime.getBottom(density)
    val menuHeight = with(density) {
        minOf(480.dp, windowSize.height.toDp() * .65f,
            (windowSize.height - ime).toDp() - 52.dp).coerceAtLeast(160.dp)
    }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun commitName() {
        editing?.let { id -> if (presets.find { it.id == id }?.displayName != draft) store.renamePreset(id, draft) }
        editing = null
        focus.clearFocus(); keyboard?.hide()
    }
    fun dismiss() { commitName(); deleting = null; expanded = false }
    if(saving) {
        var name by rememberSaveable { mutableStateOf("") }
        fun save() {
            if(saving && store.saveCurrentPreset(name)) saving = false
        }
        AlertDialog(onDismissRequest = { saving = false }, containerColor = Panel,
            text = {
                PresetNameEditor("new", uiText("Preset name", "Namn på förval"), 0, name,
                    onChange = { name = it }, onBlur = {}, onDone = ::save)
            },
            dismissButton = { TextButton(onClick = { saving = false }) { Text(uiText("Cancel", "Avbryt")) } },
            confirmButton = { TextButton(onClick = ::save, enabled = name.isNotBlank()) { Text(uiText("Save", "Spara")) } })
    }
    Box(modifier) {
        // The name starts on the same edge as the cards below; its padding hangs outside.
        TextButton(onClick = { if(expanded) dismiss() else expanded = true }, modifier = Modifier.offset(x = (-12).dp).heightIn(min = 48.dp)
            .semantics {
                contentDescription = uiText("Meditation presets, $title", "Meditationsförval, $title") +
                    if (guide != null) ", $custom" else ""
                stateDescription = if(expanded) uiText("Expanded", "Utfälld") else uiText("Collapsed", "Hopfälld")
            }) {
            Text(if (guide != null) "$title *" else title, Modifier.weight(1f, fill = false), color = Sage,
                fontSize = if (guide == null) 16.sp else 15.sp, lineHeight=19.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            BreathIcon(Mark.DOWN, modifier = Modifier.size(18.dp), color = Quiet)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = ::dismiss,
            modifier = Modifier.widthIn(min = 280.dp, max = 360.dp).heightIn(max = menuHeight),
            containerColor = Panel, shape = RoundedCornerShape(20.dp)) {
            DropdownMenuItem(
                text = { Text(uiText("Save as new preset", "Spara som nytt förval"), color = Sage) },
                leadingIcon = { BreathIcon(Mark.PRESET) },
                onClick = { dismiss(); saving = true }
            )
            // Keep Save reachable when the list opens on the newly appended snapshot.
            Column(Modifier.heightIn(max = menuHeight - 72.dp).verticalScroll(menuScroll)) {
                presets.forEach { preset ->
                    key(preset.id) {
                        val row = remember { BringIntoViewRequester() }
                        val naming = editing == preset.id
                        if (naming || (expanded && store.presetToReveal == preset.id)) {
                            LaunchedEffect(naming, deleting == preset.id, ime, menuScroll.viewportSize, nameFocusRequest) {
                                if (menuScroll.viewportSize > 0) {
                                    withFrameNanos { }
                                    row.bringIntoView()
                                    store.revealedPreset(preset.id)
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth().bringIntoViewRequester(row).background(if(preset.id == selected) Sage.copy(alpha = .09f) else Color.Transparent)) {
                            if(deleting != preset.id) Row(Modifier.fillMaxWidth().clickable {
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
                                    val setup = preset.configuration
                                    val type = MeditationType.of(setup).label
                                    val detail = when {
                                        setup.guidedAudioId == null -> "${setup.minutes} min · ${chimeLabel(setup.intervalSeconds)}"
                                        preset.displayName == type -> timeLabel(preview.durationMs(setup))
                                        else -> "$type · ${timeLabel(preview.durationMs(setup))}"
                                    }
                                    Text(detail, color = Quiet, fontSize = 12.sp)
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
                            } else {
                                val label = draft.trim().ifEmpty { preset.displayName }
                                val target = preview.deletionLabel(preset, presets, label)
                                ConfirmPresetDeletion(target, onKeep = { deleting = null }, onDelete = {
                                    commitName()
                                    revealUndo = true
                                    store.removePreset(preset.id)
                                    deleting = null
                                })
                            }
                        }
                    }
                }
                deletion?.let { removed ->
                    val target = preview.deletionLabel(removed.preset, presets, targetMs = removed.durationMs)
                    val reveal = remember { BringIntoViewRequester() }
                    LaunchedEffect(removed) { if(revealUndo) { reveal.bringIntoView(); revealUndo = false } }
                    Row(Modifier.fillMaxWidth().bringIntoViewRequester(reveal).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(uiText("Deleted $target", "Tog bort $target"), Modifier.weight(1f), fontSize = 12.sp, color = Quiet)
                        TextButton(onClick = { store.undoPresetDeletion() }, modifier = Modifier.semantics {
                            contentDescription = uiText("Undo deletion of $target", "Ångra borttagningen av $target")
                        }) { Text(uiText("Undo", "Ångra")) }
                        IconAction(Mark.CLOSE, uiText("Dismiss preset undo", "Stäng alternativet att ångra")) { store.dismissPresetUndo() }
                    }
                }
            }
        }
    }
}

internal fun GuidedPreview.deletionLabel(
    preset: MeditationPreset,
    presets: List<MeditationPreset>,
    label: String = preset.displayName,
    targetMs: Long = durationMs(preset.configuration)
): String {
    val ambiguous = presets.any { other ->
        other.id != preset.id && other.displayName == label && durationMs(other.configuration) != targetMs
    }
    return if (ambiguous) "$label (${timeLabel(targetMs)})" else label
}

/** Measure the real actions first, including their localized labels and touch targets. */
@Composable
private fun ConfirmPresetDeletion(target: String, onKeep: () -> Unit, onDelete: () -> Unit) {
    Layout(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp),
        content = {
            Text(uiText("Delete $target?", "Ta bort $target?"), color = Paper, fontSize = 14.sp)
            Row {
                TextButton(onClick = onKeep) { Text(uiText("Keep", "Behåll")) }
                TextButton(onClick = onDelete) { Text(uiText("Delete", "Ta bort"), color = OverAllowance) }
            }
        }
    ) { (question, buttons), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val actions = buttons.measure(loose)
        val beside = if (constraints.hasBoundedWidth) constraints.maxWidth - actions.width else Constraints.Infinity
        val stacked = constraints.hasBoundedWidth && (beside <= 0 ||
            question.maxIntrinsicHeight(beside) > 3 * question.maxIntrinsicHeight(Constraints.Infinity))
        val title = question.measure(loose.copy(maxWidth = if (stacked) constraints.maxWidth else beside))
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else title.width + actions.width
        val height = maxOf(constraints.minHeight,
            if (stacked) title.height + actions.height else maxOf(title.height, actions.height))
        layout(width, height) {
            title.placeRelative(0, if (stacked) 0 else (height - title.height) / 2)
            actions.placeRelative(width - actions.width,
                if (stacked) height - actions.height else (height - actions.height) / 2)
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

package dev.kalle.onebreath

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
    val sections by store.guidanceSections.collectAsStateWithLifecycle()
    val preview by store.guidedPreview.collectAsStateWithLifecycle()
    val cues by store.chimes.collectAsStateWithLifecycle()
    val preset = presets.firstOrNull { it.id == selected }
    val original = remember(store) { store.pausedEdit() }
    var previewPause by remember(audio) { mutableStateOf<Int?>(null) }
    var previewCount by remember(audio) { mutableStateOf<Int?>(null) }
    val configuration = MeditationConfiguration(minutes, interval, cues, audio, previewPause ?: pause,
        previewCount ?: sections).normalized()
    val total = if (original != null && original.configuration == configuration) original.session.durationMs
        else preview.durationMs(configuration)
    val name = preset?.displayName ?: MeditationType.of(configuration).label
    var editing by rememberSaveable(selected) { mutableStateOf(false) }
    var draft by rememberSaveable(selected) { mutableStateOf(name) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun keepName(value: String) {
        if (value == name) return
        if(preset != null) store.renamePreset(preset.id, value)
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
    fun edit(change: BreathStore.() -> Unit) {
        finishName()
        store.change()
        store.restoreIfUnchanged(original)
    }
    fun openChimes() { finishName(); onChimes() }
    val backgroundTap by rememberUpdatedState(::finishName)
    val recording = GuidedMeditations.find(configuration.guidedAudioId)
    val density = LocalDensity.current
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val topInset = WindowInsets.safeDrawing.getTop(density)
    val bottomInset = maxOf(WindowInsets.safeDrawing.getBottom(density), WindowInsets.ime.getBottom(density))
    // Keep the host sheet's top gap and handle above the keyboard rather than panning them offscreen.
    val contentHeight = (with(density) { (windowHeight - topInset - bottomInset).toDp() } - 72.dp).coerceAtLeast(1.dp)
    val download = rememberMeditationDownload(store, if(editing && draft.isNotBlank()) draft.trim() else name)
    SettingsSheet(
        onDismissRequest = { finishName(); onDismiss() },
        leadingAction = {
            EditorDropdown(uiText("Meditation type", "Meditationstyp"), MeditationType.of(configuration).label,
                MeditationType.entries, { it.label }, beforeExpand = ::finishName,
                onChoose = { type -> edit { meditationType(type) } })
        },
        handleAction = { DownloadAction(download, beforeSave = ::finishName) }
    ) {
        DownloadError(download)

        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = contentHeight)) {
            val wheelHeight = (maxHeight - 280.dp).coerceIn(144.dp, 240.dp)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .pointerInput(Unit) { detectTapGestures(onTap = { backgroundTap() }) }
                .padding(horizontal = 24.dp).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (preset != null) {
                    if(editing) PresetNameEditor(preset.id, name, 0, draft,
                        onChange = { draft = it },
                        onBlur = { value -> if(editing) { editing = false; keepName(value) } },
                        onDone = ::finishName)
                    else Text(name, Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable { draft = name; editing = true }
                        .semantics { contentDescription = (if (AppLanguage.swedish) "Byt namn på förvalet $name" else "Rename preset $name") }
                        .wrapContentHeight(Alignment.CenterVertically),
                        color = Paper, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.fillMaxWidth().heightIn(min = if (original == null) 64.dp else 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        // Align the glyph with the left text inset.
                        if(recording == null) Box(Modifier.offset(x = (-14).dp)) {
                            PresetAction(Mark.BELL, uiText("Chime settings", "Signalinställningar"), onClick = ::openChimes)
                        }
                    }
                    Text(timeLabel(total), fontSize = 32.sp, fontWeight = FontWeight.Light, color = Paper,
                        modifier = Modifier.semantics {
                            contentDescription = (if (AppLanguage.swedish) "${if(recording != null) "Guidad meditation" else "Meditation"}, totalt ${timeLabel(total)}" else "${if(recording != null) "Guided" else "Meditation"} total ${timeLabel(total)}")
                        })
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        if(recording != null && GuidedVoice.options(recording.id).size > 1) EditorDropdown((if (AppLanguage.swedish) "Röst för $name" else "Voice for $name"), GuidedVoice.selected(configuration).label,
                            GuidedVoice.options(recording.id), { it.label }, beforeExpand = ::finishName,
                            onChoose = { voice -> edit { guidedVoice(voice) } }, modifier = Modifier.offset(x = 10.dp))
                    }
                }
                if (original != null) {
                    val session by store.timer.collectAsStateWithLifecycle()
                    val sameGuide = recording != null && recording.id == original.configuration.guidedAudioId
                    val canRestore = previewPause == null && previewCount == null &&
                        original.canRestoreTiming(configuration, session)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TimingSlot(original.configuration != configuration, Modifier.align(Alignment.CenterVertically)) {
                            Text(uiText("Closing ends this session", "Passet avslutas när du stänger"),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                fontSize = 12.sp, lineHeight = 16.sp, color = OverAllowance, textAlign = TextAlign.Center)
                        }
                        if (sameGuide) TimingSlot(canRestore) {
                            TextButton(onClick = { finishName(); store.restoreTiming(original) },
                                modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(uiText("Restore timing", "Återställ tider"), color = Sage)
                            }
                        }
                    }
                }
                if(recording != null) key(recording.id) {
                    fun editGuide(change: BreathStore.() -> Unit) {
                        if (store.guidedAudioId.value == recording.id) edit(change)
                    }
                    val onPause: (Int) -> Unit = { seconds -> editGuide { guidedPauseSeconds(seconds) } }
                    if (Guidance.optional(recording.id).isNotEmpty()) {
                        GuidedSectionPicker(recording.id, configuration.guidedPauseSeconds!!, configuration.guidanceSections, preview,
                            previewPause = { previewPause = it }, previewCount = { previewCount = it }, onPause = onPause,
                            onShortcut = { seconds -> editGuide { guidedShortcut(seconds) } },
                            onSections = { count -> editGuide { guidanceSections(count) } })
                    } else GuidedPausePicker(recording, configuration.guidedPauseSeconds!!, onPause, wheelHeight)
                }
                else key(MeditationType.CHIMES) {
                    TimePicker(configuration.minutes, configuration.intervalSeconds, onChimes = ::openChimes) { newMinutes, newInterval ->
                        edit { duration(newMinutes); intervalSeconds(newInterval) }
                    }
                }
            }
        }
    }
}

// Measure the localized row even during a drag so the sliders stay still as the warning changes.
@Composable
private fun TimingSlot(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { (item), constraints ->
        val measured = item.measure(constraints)
        layout(measured.width, measured.height) {
            if (visible) measured.placeRelative(0, 0)
        }
    }
}

/** The same anchored choice pattern serves type and its contextual voice. */
@Composable
private fun <T> EditorDropdown(description: String, currentLabel: String, options: List<T>, label: (T) -> String,
    beforeExpand: () -> Unit, onChoose: (T) -> Unit, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(description) { mutableStateOf(false) }
    Box {
        TextButton(onClick = { beforeExpand(); expanded = true }, modifier = modifier.widthIn(max = 160.dp).heightIn(min = 48.dp)
            .semantics {
                contentDescription = "$description, $currentLabel"
                stateDescription = if(expanded) uiText("Expanded", "Utfälld") else uiText("Collapsed", "Hopfälld")
            }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(currentLabel, Modifier.weight(1f, fill = false), color = Sage, fontSize = 14.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            BreathIcon(Mark.DOWN, modifier = Modifier.size(16.dp), color = Quiet)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = Panel,
            shape = RoundedCornerShape(20.dp)) {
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

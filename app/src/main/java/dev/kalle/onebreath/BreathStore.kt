package dev.kalle.onebreath

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.os.SystemClock
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject
import org.json.JSONArray

class BreathApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLanguage.load(this)
    }
    internal val export by lazy { MeditationExport(this) }
    val store by lazy { BreathStore(this) }
}
val Context.breathStore: BreathStore get() = (applicationContext as BreathApplication).store

class BreathStore(private val context: Context) {
    // Transient coordination between real usage transitions and local background playback IPC.
    var budsVisible = false
    var listeningVisitCounted = false
    val preferences: SharedPreferences = context.getSharedPreferences("one_breath", Context.MODE_PRIVATE)
    var lastTabMeditate: Boolean
        get() = preferences.getBoolean("last_tab_meditate", false)
        set(value) { preferences.edit { putBoolean("last_tab_meditate", value) } }

    private val _reminders = MutableStateFlow(runCatching {
        val array = JSONArray(preferences.getString("reminders", "[]"))
        (0 until array.length()).mapNotNull { index -> runCatching {
            val item = array.getJSONObject(index)
            MeditationReminder(item.getString("id"), item.getInt("days").coerceIn(0, 999),
                item.getInt("hour").coerceIn(0, 23), item.getInt("minute").coerceIn(0, 59), item.optBoolean("enabled", true),
                normalizedReminderWeekdays(item.optJSONArray("weekdays")?.let { days ->
                    (0 until days.length()).map { days.optInt(it) }.toSet()
                } ?: (1..7).toSet()))
        }.getOrNull() }.distinctBy { it.id }
    }.getOrDefault(emptyList()))
    val reminders = _reminders.asStateFlow()
    val reminderSince: LocalDate get() = runCatching {
        LocalDate.parse(preferences.getString("reminder_since", null))
    }.getOrDefault(LocalDate.now())

    private val _reminderDeletion = MutableStateFlow<ReminderDeletion?>(null)
    internal val reminderDeletion = _reminderDeletion.asStateFlow()
    internal fun dismissReminderUndo() { _reminderDeletion.value = null }

    internal fun undoReminderDeletion() {
        val deletion = _reminderDeletion.value ?: return
        dismissReminderUndo()
        val rules = deletion.restoreInto(_reminders.value)
        if (rules == _reminders.value) return
        preferences.edit { putString("reminder_considered:${deletion.rule.id}", deletion.considered) }
        writeReminders(rules)
        ReminderNotifications.reconcile(context)
    }

    fun saveReminder(value: MeditationReminder) {
        val next = value.copy(days = value.days.coerceIn(0, 999), hour = value.hour.coerceIn(0, 23), minute = value.minute.coerceIn(0, 59),
            weekdays = normalizedReminderWeekdays(value.weekdays))
        val old = _reminders.value.firstOrNull { it.id == value.id }
        if (old == next) return
        ReminderNotifications.clear(context, value.id)
        writeReminders(if (old == null) _reminders.value + next else _reminders.value.map { if (it.id == value.id) next else it })
        ReminderNotifications.createChannel(context)
        ReminderNotifications.reconcile(context)
    }

    fun removeReminder(id: String, offerUndo: Boolean = true) {
        val index = _reminders.value.indexOfFirst { it.id == id }
        if (index < 0) return
        if (offerUndo) _reminderDeletion.value = ReminderDeletion(_reminders.value[index], index,
            preferences.getString("reminder_considered:$id", null))
        ReminderNotifications.clear(context, id)
        preferences.edit { remove("reminder_considered:$id") }
        writeReminders(_reminders.value.filterNot { it.id == id })
        ReminderNotifications.reconcile(context)
    }

    private fun writeReminders(values: List<MeditationReminder>) {
        val array = JSONArray()
        values.forEach { rule -> array.put(JSONObject().put("id", rule.id).put("days", rule.days)
            .put("hour", rule.hour).put("minute", rule.minute).put("enabled", rule.enabled)
            .put("weekdays", JSONArray().also { days -> rule.weekdays.sorted().forEach(days::put) })) }
        preferences.edit {
            putString("reminders", array.toString())
            if (!preferences.contains("reminder_since") && values.any { it.enabled }) putString("reminder_since", LocalDate.now().toString())
        }
        _reminders.value = values
    }
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    private val _selected = MutableStateFlow(preferences.getStringSet("selected", emptySet())!!.toSet())
    val selected = _selected.asStateFlow()
    private val _links = MutableStateFlow(runCatching {
        val saved = JSONArray(preferences.getString("linked_apps", "[]"))
        var result = LinkedApps()
        for (i in 0 until saved.length()) {
            val group = saved.getJSONArray(i)
            val members = (0 until group.length()).map { group.getString(it) }.filter { it in _selected.value }
            members.drop(1).forEach { result = result.link(members.first(), it) }
        }
        result
    }.getOrDefault(LinkedApps()))
    val links = _links.asStateFlow()
    fun linkedMembers(pkg: String) = _links.value.members(pkg)
    private fun ruleKey(pkg: String) = _links.value.key(pkg)
    private val _enabled = MutableStateFlow(preferences.getBoolean("enabled", true))
    val enabled = _enabled.asStateFlow()
    private val _blockAll = MutableStateFlow(BlockAllSession(preferences.getLong("block_all_deadline", 0),
        preferences.getInt("block_all_boot", -1)))
    val blockAll = _blockAll.asStateFlow()
    private val _exceptions = MutableStateFlow(preferences.getStringSet("block_all_exceptions", emptySet())!!.toSet())
    val exceptions = _exceptions.asStateFlow()
    val blockAllMinutes get() = preferences.getInt("block_all_minutes", 30).coerceIn(1, 180)
    fun blockAllMinutes(value: Int) { preferences.edit { putInt("block_all_minutes", value.coerceIn(1, 180)) } }
    fun blockAllRemaining(now: Long = SystemClock.elapsedRealtime()) = _blockAll.value.remaining(now, boot)
    fun monitoringNeeded() = blockAllRemaining() > 0 || (_enabled.value && _selected.value.isNotEmpty())
    fun seedExceptions(apps: List<InstalledApp>) {
        if (preferences.contains("block_all_exceptions")) return
        saveExceptions(apps.filter { suggestBlockAllException(it.packageName, it.label) }.map { it.packageName }.toSet())
    }
    fun saveExceptions(value: Set<String>) {
        preferences.edit { putStringSet("block_all_exceptions", value.toSet()) }
        _exceptions.value = value.toSet()
    }
    fun toggleException(pkg: String) {
        saveExceptions(_exceptions.value.toMutableSet().apply { if (!add(pkg)) remove(pkg) }.toSet())
    }
    fun startBlockAll(minutes: Int, exceptions: Set<String>) {
        val next = BlockAllSession.start(minutes, SystemClock.elapsedRealtime(), boot)
        preferences.edit {
            putInt("block_all_minutes", minutes.coerceIn(1, 180))
            putStringSet("block_all_exceptions", exceptions.toSet())
            putLong("block_all_deadline", next.deadline); putInt("block_all_boot", boot)
        }
        _exceptions.value = exceptions.toSet()
        _blockAll.value = next
    }
    fun stopBlockAll() {
        preferences.edit { remove("block_all_deadline"); remove("block_all_boot") }
        _blockAll.value = BlockAllSession()
    }
    fun expireBlockAll() { if (_blockAll.value.deadline != 0L && blockAllRemaining() == 0L) stopBlockAll() }
    private val freshTimer = !preferences.contains("minutes") && !preferences.contains("queue:start") && !preferences.contains("sound:start")
    private val _guidedAudioId = MutableStateFlow(GuidedMeditations.find(preferences.getString("guided_audio", null))?.id)
    val guidedAudioId = _guidedAudioId.asStateFlow()
    private val upgradeDeepBreath = !preferences.getBoolean("deep_breath_timing_v2", false)
    private val _guidedPauseSeconds = MutableStateFlow(if(preferences.contains("guided_pause_seconds"))
        preferences.getInt("guided_pause_seconds",0).let { seconds ->
            val pause = if(preferences.getBoolean("body_scan_pacing_v2",false)) GuidedPauses.normalize(_guidedAudioId.value,seconds)
            else GuidedPauses.migrateSeconds(_guidedAudioId.value,seconds)
            if (upgradeDeepBreath) GuidedPauses.revisedDeepBreathPause(_guidedAudioId.value, pause,
                preferences.getInt("guided_section_count", 0)) else pause
        }
        else GuidedPauses.legacySeconds(_guidedAudioId.value,preferences.getLong("guided_extra_ms",0)))
    val guidedPauseSeconds = _guidedPauseSeconds.asStateFlow()
    private val _guidanceSections = MutableStateFlow(Guidance.normalize(_guidedAudioId.value,
        preferences.getInt("guided_section_count", if (GuidedMeditations.isBreath(_guidedAudioId.value))
            preferences.getInt("guidance_sections", 0) else 0)))
    val guidanceSections = _guidanceSections.asStateFlow()
    private val _guidedPreview = MutableStateFlow(GuidedPreview())
    internal val guidedPreview = _guidedPreview.asStateFlow()
    internal fun startPlan(configuration: MeditationConfiguration): String? {
        val plan = _guidedPreview.value.plan(configuration)
        if (plan != null) _guidedPreview.value = GuidedPreview()
        return plan
    }
    private val _duration = MutableStateFlow(preferences.getInt("minutes", initialTimerConfiguration().minutes))
    val duration = _duration.asStateFlow()
    private val _intervalSeconds = MutableStateFlow(snapChime(when {
        preferences.contains("interval_seconds") -> preferences.getInt("interval_seconds",0)
        preferences.contains("interval") -> preferences.getInt("interval",0).coerceIn(0,60)*60
        else -> if(freshTimer) initialTimerConfiguration().intervalSeconds else defaultChime(_duration.value)
    },_duration.value))
    val intervalSeconds = _intervalSeconds.asStateFlow()
    private val _chimes = MutableStateFlow(ChimeEvent.entries.associateWith { event ->
        if(freshTimer) initialTimerConfiguration().cues.getValue(event)
        else decodeChimeQueue(event, preferences.getString("queue:${event.key}", null), preferences.getString("sound:${event.key}", null), preferences.getString("vibration:${event.key}", null))
    })
    val chimes = _chimes.asStateFlow()
    private val _presets = MutableStateFlow(run {
        val decoded = decodePresets(preferences.getString("meditation_presets", null))
        val saved = if (upgradeDeepBreath) decoded.map { preset ->
            val config = preset.configuration
            val seconds = config.guidedPauseSeconds ?: return@map preset
            val pause = GuidedPauses.revisedDeepBreathPause(config.guidedAudioId, seconds, config.guidanceSections)
            if (pause == seconds) preset else MeditationPreset(preset.id, preset.name,
                config.copy(guidedPauseSeconds = pause).normalized())
        } else decoded
        val seeded = if(preferences.getBoolean("guided_presets_seeded", false)) saved else
            saved.savePreset("default-timer", "Default", currentConfiguration())
                .savePreset("guided-meditation", "Breath", guidedConfiguration(GuidedMeditations.defaultBreath))
        val upgraded = if(preferences.getBoolean("guided_catalog_v3", false)) seeded else
            seeded.map { if(it.id == "guided-meditation" && it.name == "Guided Meditation") it.copy(name = "Breath") else it }
                .savePreset("body-scan", "Body Scan", guidedConfiguration(GuidedMeditations.defaultBodyScan))
        if(upgraded != saved || !preferences.getBoolean("guided_catalog_v3", false) || !preferences.getBoolean("body_scan_pacing_v2",false)) preferences.edit {
            putBoolean("guided_presets_seeded", true); putBoolean("guided_catalog_v3", true)
            putInt("guided_pause_seconds",_guidedPauseSeconds.value); putBoolean("body_scan_pacing_v2",true)
        }
        val existing = if(preferences.getBoolean("preset_working_v7", false)) upgraded else upgraded.withBasePresets()
        val additions = if (!preferences.getBoolean("studio_presets_v1", false)) GuidedMeditations.additions
            else buildList {
                if (!preferences.getBoolean("one_at_a_time_preset_v1", false)) add(GuidedMeditations.oneAtATime)
                if (!preferences.getBoolean("deep_breath_preset_v1", false)) add(GuidedMeditations.deepBreath)
            }
        val bases = existing.withStudioPresets(additions)
        val selected = preferences.getString("editing_preset", null)?.takeIf { id -> bases.any { it.id == id } }
            ?: if(!preferences.getBoolean("preset_working_v7", false)) GuidedMeditations.basePresetId(_guidedAudioId.value) else null
        val working = if(preferences.getBoolean("preset_working_v7", false)) bases else
            bases.map { if(it.id == selected) it.edited(currentConfiguration()) else it }
        val firstGlenUpgrade = !preferences.getBoolean("glen_breath_default_v1", false)
        val keepHenrySession = selected == "guided-meditation" &&
            preferences.getInt("boot", -1) == boot &&
            preferences.getString("status", null) in setOf("RUNNING", "PAUSED") &&
            preferences.getString("session_audio", null) == GuidedMeditations.first.id
        val breathValues = if(firstGlenUpgrade) working.withGlenDefault(keepHenrySession) else working
        val firstBodyGlenUpgrade = !preferences.getBoolean("glen_body_default_v1", false)
        val keepHenryBodySession = selected == "body-scan" && preferences.getInt("boot", -1) == boot &&
            preferences.getString("status", null) in setOf("RUNNING", "PAUSED") &&
            preferences.getString("session_audio", null) == GuidedMeditations.bodyScan.id
        val values = if(firstBodyGlenUpgrade) breathValues.withGlenBodyDefault(keepHenryBodySession) else breathValues
        val selectedUpgrade = (firstGlenUpgrade && selected == "guided-meditation") ||
            (firstBodyGlenUpgrade && selected == "body-scan")
        // The working editor may move to Glen; an existing session keeps its immutable Henry plan.
        if(selectedUpgrade) {
            val current = values.first { it.id == selected }.current
            _guidedAudioId.value = current.guidedAudioId
            _guidedPauseSeconds.value = current.guidedPauseSeconds ?: 0
            _guidanceSections.value = current.guidanceSections
            _duration.value = current.minutes
            _intervalSeconds.value = current.intervalSeconds
            _chimes.value = current.cues
        }
        val snapshots = if(preferences.getBoolean("preset_snapshots_v8", false)) values
            else values.asSnapshots(uiText(" (edited)", " (ändrad)"))
        val selectedSnapshot = selected?.takeIf { id ->
            snapshots.any { it.id == id && it.configuration == currentConfiguration() }
        }
        preferences.edit {
            putBoolean("preset_snapshots_v8", true)
            if(selectedUpgrade) {
                putString("guided_audio",_guidedAudioId.value); putInt("guided_pause_seconds",_guidedPauseSeconds.value)
                putInt("minutes",_duration.value); putInt("interval_seconds",_intervalSeconds.value)
            }
            putBoolean("glen_breath_default_v1", true); putBoolean("glen_body_default_v1", true)
            putString("meditation_presets", encodePresets(snapshots)); putString("editing_preset", selectedSnapshot)
            remove("guided_mix")
            putBoolean("studio_presets_v1", true)
            putBoolean("one_at_a_time_preset_v1", true)
            putBoolean("deep_breath_preset_v1", true)
            if (upgradeDeepBreath) {
                if (_guidedAudioId.value == GuidedMeditations.deepBreath.id)
                    putInt("guided_pause_seconds", _guidedPauseSeconds.value)
                putBoolean("deep_breath_timing_v2", true)
            }
            putBoolean("preset_working_v7", true)
        }
        snapshots
    })
    val presets = _presets.asStateFlow()
    private val _presetDeletion = MutableStateFlow<PresetDeletion?>(null)
    val presetDeletion = _presetDeletion.asStateFlow()
    fun dismissPresetUndo() { _presetDeletion.value = null }
    fun undoPresetDeletion(): Boolean {
        val deletion = _presetDeletion.value ?: return false
        val next = deletion.restoreInto(_presets.value)
        _presetDeletion.value = null
        if(next == _presets.value) return false
        preferences.edit { putString("meditation_presets", encodePresets(next)) }
        _presets.value = next
        return true
    }
    private val _editingPreset = MutableStateFlow(preferences.getString("editing_preset", null)?.takeIf { id -> _presets.value.any { it.id == id } })
    val editingPreset = _editingPreset.asStateFlow()
    var presetRevision = preferences.getLong("preset_revision", 0)
        private set
    fun currentConfiguration() = MeditationConfiguration(_duration.value, _intervalSeconds.value, _chimes.value,
        _guidedAudioId.value, _guidedPauseSeconds.value, _guidanceSections.value).normalized()
    internal fun pausedEdit(): PausedEdit? = _timer.value.takeIf { it.status == TimerStatus.PAUSED }?.let {
        PausedEdit(currentConfiguration(), it, _editingPreset.value)
    }

    /** Called only by the originating sheet, synchronously after an ordinary setting change. */
    internal fun restoreIfUnchanged(original: PausedEdit?) {
        if (original == null || !original.matches(currentConfiguration(), _timer.value)) return
        val id = original.presetId?.takeIf { id -> _presets.value.any { it.id == id } }
        preferences.edit {
            putString("editing_preset", id)
            writeSession(original.session, this)
        }
        _editingPreset.value = id
        _timer.value = original.session
    }

    internal fun restoreTiming(original: PausedEdit) {
        if (!original.canRestoreTiming(currentConfiguration(), _timer.value)) return
        val initial = original.configuration
        editGuidance(initial.guidedPauseSeconds ?: return, initial.guidanceSections)
        restoreIfUnchanged(original)
    }

    fun guidedPauseSeconds(value: Int) = editGuidance(value, _guidanceSections.value)
    fun guidedShortcut(pauseSeconds: Int) = editGuidance(pauseSeconds, Guidance.full(_guidedAudioId.value))
    fun guidanceSections(value: Int): Boolean {
        if (value !in Guidance.range(_guidedAudioId.value)) return false
        return editGuidance(_guidedPauseSeconds.value, value)
    }
    private fun editGuidance(value: Int, sections: Int): Boolean {
        val id = _guidedAudioId.value ?: return false
        if(!_timer.value.configurationEditable) return false
        val extra = GuidedPauses.normalize(id,value)
        if(extra==_guidedPauseSeconds.value && sections == _guidanceSections.value) return true
        _guidedPauseSeconds.value = extra
        _guidanceSections.value = sections
        val ready = readySession()
        preferences.edit {
            putInt("guided_pause_seconds",extra); putInt("guided_section_count", sections)
            remove("guided_extra_ms"); detachPreset(this); writeSession(ready,this)
        }
        _timer.value = ready
        return true
    }
    fun guidedVoice(voice: GuidedVoice): Boolean {
        val current = currentConfiguration()
        if(voice !in GuidedVoice.options(current.guidedAudioId)) return false
        val target = voice.recordingFor(current.guidedAudioId)
        val next = if (target != null && target != current.guidedAudioId) {
            val ms = if (_timer.value.status == TimerStatus.PAUSED) _timer.value.durationMs else _guidedPreview.value.durationMs(current)
            current.copy(guidedAudioId = target,
                guidedPauseSeconds = _guidedPreview.value.nearest(target, current.guidanceSections, ms)).normalized()
        } else current.withVoice(voice)
        val oldVoiceSession = _timer.value.status in setOf(TimerStatus.RUNNING, TimerStatus.PAUSED) &&
            _timer.value.guidedAudioId != next.guidedAudioId
        if(next == current && !oldVoiceSession) return true
        return applyConfiguration(next, null)
    }
    fun meditationType(type: MeditationType): Boolean {
        if(!_timer.value.configurationEditable) return false
        val current = currentConfiguration()
        val next = current.withType(type)
        return if(next == current) true else applyConfiguration(next, null)
    }
    fun readySession() = readySession(currentConfiguration())
    private fun readySession(value: MeditationConfiguration) =
        TimerSession(durationMs = _guidedPreview.value.durationMs(value), guidedAudioId = value.guidedAudioId)
    fun renamePreset(id: String, name: String): Boolean {
        if(name.isBlank() || _presets.value.none { it.id == id }) return false
        val next = _presets.value.renamePreset(id, name)
        preferences.edit { putString("meditation_presets", encodePresets(next)) }
        _presets.value = next
        return true
    }
    internal var presetToReveal: String? = null
        private set
    internal fun revealedPreset(id: String) {
        if (presetToReveal == id) presetToReveal = null
    }

    /** Saving a named snapshot never reloads the controls or interrupts playback. */
    fun saveCurrentPreset(name: String): Boolean {
        if(name.isBlank()) return false
        val identity = java.util.UUID.randomUUID().toString()
        val next = _presets.value.savePreset(identity, name, currentConfiguration())
        preferences.edit { putString("meditation_presets", encodePresets(next)); putString("editing_preset", identity) }
        presetToReveal = identity
        _presets.value = next; _editingPreset.value = identity
        return true
    }
    fun removePreset(id: String) {
        val index = _presets.value.indexOfFirst { it.id == id }
        if(index < 0) return
        val removed = _presets.value[index]
        // A later Play can roll a new guided preview. Undo identifies the duration we confirmed.
        _presetDeletion.value = PresetDeletion(removed, index, _guidedPreview.value.durationMs(removed.configuration))
        val next = _presets.value.filterNot { it.id == id }
        revealedPreset(id)
        val deletingSelected = _editingPreset.value == id
        preferences.edit {
            putString("meditation_presets", encodePresets(next))
            if(deletingSelected) remove("editing_preset")
        }
        _presets.value = next
        // Deleting a snapshot leaves the working controls/session alone, even for the last preset.
        if(deletingSelected) _editingPreset.value = null
    }
    /** Every row is a deliberate replacement, even when the previous session is running. */
    fun loadPreset(id: String): Boolean {
        val value = _presets.value.firstOrNull { it.id == id }?.configuration?.normalized() ?: return false
        return applyConfiguration(value, id)
    }
    fun useTimer(): Boolean = meditationType(MeditationType.CHIMES)
    /** Called inside the same preferences transaction as each ordinary setting edit. */
    private fun detachPreset(editor: SharedPreferences.Editor) {
        presetToReveal = null
        if(_editingPreset.value == null) return
        editor.remove("editing_preset")
        _editingPreset.value = null
    }
    private fun applyConfiguration(value: MeditationConfiguration, id: String?): Boolean {
        presetToReveal = null
        presetRevision++
        // Synchronous cancellation prevents an old player/cue callback touching the new setup.
        MeditationService.stopForPresetSwitch()
        val old = _timer.value
        if(old.status == TimerStatus.RUNNING) session(old.interrupted(SystemClock.elapsedRealtime()))
        val ready = readySession(value)
        preferences.edit {
            putInt("minutes", value.minutes); putInt("interval_seconds", value.intervalSeconds)
            putString("guided_audio", value.guidedAudioId)
            putInt("guided_section_count", value.guidanceSections)
            value.guidedPauseSeconds?.let { putInt("guided_pause_seconds",it) } ?: remove("guided_pause_seconds")
            remove("guided_extra_ms")
            value.cues.forEach { (event, cue) ->
                putString("queue:${event.key}", cue.entryKeys); putString("sound:${event.key}", cue.soundKeys)
                putString("vibration:${event.key}", cue.vibration.key)
                remove("last_sound:${event.key}"); remove("last_index:${event.key}")
            }
            putString("editing_preset", id)
            putLong("preset_revision", presetRevision)
            writeSession(ready, this)
        }
        _duration.value = value.minutes; _intervalSeconds.value = value.intervalSeconds; _chimes.value = value.cues
        _guidedAudioId.value = value.guidedAudioId
        _guidedPauseSeconds.value = value.guidedPauseSeconds ?: 0
        _guidanceSections.value = value.guidanceSections
        _editingPreset.value = id; _timer.value = ready
        return true
    }
    private val _chimeEvent = MutableStateFlow(ChimeEvent.entries.firstOrNull {
        it.key == preferences.getString("chime_event", null)
    } ?: ChimeEvent.START)
    val chimeEvent = _chimeEvent.asStateFlow()
    fun chimeEvent(value: ChimeEvent) {
        preferences.edit { putString("chime_event", value.key) }
        _chimeEvent.value = value
    }
    fun chimes(value: Map<ChimeEvent, ChimeCue>) {
        val next = ChimeEvent.entries.associateWith { value[it] ?: _chimes.value.getValue(it) }
        val previous = _chimes.value
        if(next == previous) return
        _chimes.value = next
        preferences.edit {
            detachPreset(this)
            next.forEach { (event, cue) ->
                putString("queue:${event.key}", cue.entryKeys)
                putString("sound:${event.key}", cue.soundKeys)
                putString("vibration:${event.key}", cue.vibration.key)
                if (cue.entries != previous.getValue(event).entries) {
                    remove("last_sound:${event.key}"); remove("last_index:${event.key}")
                }
            }
        }
    }
    internal fun peekChime(event: ChimeEvent) = _chimes.value.getValue(event).nextAfter(preferences.getString("last_sound:${event.key}", null),
            if (preferences.contains("last_index:${event.key}")) preferences.getInt("last_index:${event.key}", 0) else null)
    fun nextChime(event: ChimeEvent): ChimeCue {
        val next = peekChime(event)
        preferences.edit { putString("last_sound:${event.key}", next.lastSound); putInt("last_index:${event.key}", next.lastIndex) }
        return next.cue
    }
    private val _timer = MutableStateFlow(restore())
    val timer = _timer.asStateFlow()
    private val _allowances = MutableStateFlow(preferences.all.filterKeys { it.startsWith("allowance:") }
        .mapNotNull { (key, value) -> (value as? Int)?.let { key.removePrefix("allowance:") to it.coerceIn(1, MAX_DAILY_ALLOWANCE) } }.toMap())
    val allowances = _allowances.asStateFlow()
    private val _dailyOpens = MutableStateFlow(DailyOpens(preferences.getString("open_day", "")!!,
        preferences.all.filterKeys { it.startsWith("opens:") }
            .mapNotNull { (key, value) -> (value as? Int)?.let { key.removePrefix("opens:") to it.coerceAtLeast(0) } }.toMap()))
    val dailyOpens = _dailyOpens.asStateFlow()
    private val _unlockMinutes = MutableStateFlow(preferences.all.filterKeys { it.startsWith("unlock_minutes:") }
        .mapNotNull { (key, value) -> (value as? Int)?.let { key.removePrefix("unlock_minutes:") to it.coerceIn(1,180) } }.toMap())
    val unlockMinutes = _unlockMinutes.asStateFlow()
    private val _taskUnlock = MutableStateFlow(preferences.all.filterKeys { it.startsWith("task_unlock:") }
        .mapNotNull { (key, value) -> (value as? Boolean)?.let { key.removePrefix("task_unlock:") to it } }.toMap())
    val taskUnlock = _taskUnlock.asStateFlow()
    private val _modes = MutableStateFlow(preferences.all.filterKeys { it.startsWith("blocking_mode:") }
        .mapValues { (_, value) -> runCatching { BlockingMode.valueOf(value as String) }.getOrDefault(BlockingMode.USAGE_LIMITS) }
        .mapKeys { it.key.removePrefix("blocking_mode:") })
    val modes = _modes.asStateFlow()
    private val _repeatWindows = MutableStateFlow(preferences.all.filterKeys { it.startsWith("repeat_window:") }.mapNotNull { (key, value) ->
        runCatching {
            val json = JSONObject(value as String)
            key.removePrefix("repeat_window:") to RepeatOpenWindow(json.getLong("start"), json.getInt("count"), json.getInt("boot"), json.optBoolean("ignored", false))
        }.getOrNull()
    }.toMap())
    val repeatWindows = _repeatWindows.asStateFlow()
    private val _rulesRevision = MutableStateFlow(0)
    val rulesRevision = _rulesRevision.asStateFlow()
    fun mode(pkg: String) = _modes.value[pkg] ?: BlockingMode.USAGE_LIMITS
    fun repeatMax(pkg: String) = preferences.getInt("repeat_max:$pkg", DEFAULT_REPEAT_MAX).coerceIn(1, MAX_DAILY_ALLOWANCE)
    fun repeatMinutes(pkg: String) = preferences.getInt("repeat_minutes:$pkg", DEFAULT_REPEAT_MINUTES).coerceIn(1, 180)
    fun repeatUsage(pkg: String, now: Long = SystemClock.elapsedRealtime()) =
        (_repeatWindows.value[ruleKey(pkg)] ?: RepeatOpenWindow()).usage(now, repeatMax(pkg), repeatMinutes(pkg), boot)
    fun repeatRemaining(pkg: String, now: Long = SystemClock.elapsedRealtime()) =
        (_repeatWindows.value[ruleKey(pkg)] ?: RepeatOpenWindow()).remaining(now, repeatMinutes(pkg), boot)
    fun repeatShouldPause(pkg: String, now: Long = SystemClock.elapsedRealtime()) =
        (_repeatWindows.value[ruleKey(pkg)] ?: RepeatOpenWindow()).shouldPause(now, repeatMax(pkg), repeatMinutes(pkg), boot)
    fun approveRepeatOpen(pkg: String, now: Long = SystemClock.elapsedRealtime()) {
        if (pkg !in _selected.value || mode(pkg) != BlockingMode.REPEAT_OPENS) return
        val current = _repeatWindows.value[ruleKey(pkg)] ?: return
        val minutes = repeatMinutes(pkg)
        if (!current.shouldPause(now, repeatMax(pkg), minutes, boot)) return
        editDay(LocalDate.now(), persist = false) { it.copy(blockingTracked = true, limitExceeded = true) }
        saveRepeatWindow(ruleKey(pkg), current.ignore(now, minutes, boot))
    }

    fun saveAppSettings(pkg: String, mode: BlockingMode, allowed: Int, unlockMinutes: Int, repeatMax: Int, repeatMinutes: Int, task: Boolean) {
        val repeatChanged = mode(pkg) != mode || repeatMax(pkg) != repeatMax || repeatMinutes(pkg) != repeatMinutes
        if (repeatChanged) {
            clearRepeatWindow(ruleKey(pkg))
            windows = windows.copy(deadlines = windows.deadlines - ruleKey(pkg))
            preferences.edit { remove("unlock_until:${ruleKey(pkg)}") }
        }
        val members = linkedMembers(pkg)
        preferences.edit {
            members.forEach { member ->
                putString("blocking_mode:$member", mode.name)
                putInt("repeat_max:$member", repeatMax.coerceIn(1, MAX_DAILY_ALLOWANCE))
                putInt("repeat_minutes:$member", repeatMinutes.coerceIn(1, 180))
            }
        }
        _modes.value = _modes.value + members.associateWith { mode }
        allowance(pkg, allowed); unlockMinutes(pkg, unlockMinutes); taskUnlock(pkg, task)
        _rulesRevision.value++
    }
    private fun clearRepeatWindow(pkg: String) {
        preferences.edit { remove("repeat_window:$pkg") }
        _repeatWindows.value = _repeatWindows.value - pkg
    }
    fun expireRepeatWindows(now: Long = SystemClock.elapsedRealtime()) {
        _repeatWindows.value.filter { (pkg, window) -> !window.active(now, repeatMinutes(pkg), boot) }.keys.forEach(::clearRepeatWindow)
    }
    fun recordRepeatOpen(pkg: String, now: Long = SystemClock.elapsedRealtime()) {
        if (pkg !in _selected.value || mode(pkg) != BlockingMode.REPEAT_OPENS) return
        val next = (_repeatWindows.value[ruleKey(pkg)] ?: RepeatOpenWindow()).record(now, repeatMinutes(pkg), boot)
        editDay(LocalDate.now(), persist = false) { it.copy(blockingTracked = true, opens = it.opens + 1) }
        saveRepeatWindow(ruleKey(pkg), next)
    }
    private fun saveRepeatWindow(pkg: String, window: RepeatOpenWindow) {
        preferences.edit {
            putString("repeat_window:$pkg", JSONObject().put("start", window.start).put("count", window.count)
                .put("boot", window.boot).put("ignored", window.ignored).toString())
            // Keep the active window, daily outcome and timer checkpoint in one edit.
            if (dirtyDays.isNotEmpty()) writeSession(_timer.value, this)
        }
        _repeatWindows.value = _repeatWindows.value + (pkg to window)
    }
    private var windows = UnlockWindows(preferences.getInt("unlock_boot", -1), preferences.all.filterKeys { it.startsWith("unlock_until:") }
        .mapNotNull { (key,value) -> (value as? Long)?.let { key.removePrefix("unlock_until:") to it } }.toMap())

    /** The editor's complete rule wins when joining existing groups. Daily contributions stay per app. */
    fun linkApp(source: String, target: String, now: Long = SystemClock.elapsedRealtime()) {
        if (source !in _selected.value || target in linkedMembers(source) || target in protectedAppPackages(context)) return
        val oldKeys = setOf(ruleKey(source), ruleKey(target))
        val nextLinks = _links.value.link(source, target)
        val key = nextLinks.key(source)
        val mode = mode(source)
        val allowed = _allowances.value[source] ?: DEFAULT_DAILY_ALLOWANCE
        val unlock = _unlockMinutes.value[source] ?: DEFAULT_UNLOCK_MINUTES
        val task = _taskUnlock.value[source] == true
        val maximum = repeatMax(source)
        val minutes = repeatMinutes(source)
        val active = oldKeys.mapNotNull { old -> _repeatWindows.value[old]?.takeIf { it.active(now, repeatMinutes(old), boot) } }
        val merged = if (mode == BlockingMode.REPEAT_OPENS) mergeRepeatWindows(active, now, minutes, boot) else null
        val repeats = (_repeatWindows.value - oldKeys).let { if (merged == null) it else it + (key to merged) }
        val deadline = if (mode == BlockingMode.USAGE_LIMITS && windows.boot == boot)
            oldKeys.mapNotNull { windows.deadlines[it]?.takeIf { end -> end > now } }.minOrNull() else null
        val deadlines = (windows.deadlines - oldKeys).let { if (deadline == null) it else it + (key to deadline) }
        val members = nextLinks.members(source)
        changeLinks(nextLinks, _selected.value + members, repeats, deadlines) {
            members.forEach { member ->
                putString("blocking_mode:$member", mode.name)
                putInt("allowance:$member", allowed); putInt("unlock_minutes:$member", unlock)
                putInt("repeat_max:$member", maximum); putInt("repeat_minutes:$member", minutes)
                putBoolean("task_unlock:$member", task)
            }
        }
        _modes.value = _modes.value + members.associateWith { mode }
        _allowances.value = _allowances.value + members.associateWith { allowed }
        _unlockMinutes.value = _unlockMinutes.value + members.associateWith { unlock }
        _taskUnlock.value = _taskUnlock.value + members.associateWith { task }
        if (mode == BlockingMode.USAGE_LIMITS && usage(source).exceeded)
            editDay(LocalDate.now()) { it.copy(limitExceeded = true) }
        _rulesRevision.value++
    }

    /** Detaching retains each app's daily contribution; the live repeat bucket stays with the others. */
    fun unlinkApp(pkg: String) {
        val remaining = linkedMembers(pkg) - pkg
        if (remaining.isEmpty()) return
        val oldKey = ruleKey(pkg)
        val nextLinks = _links.value.unlink(pkg)
        val nextKey = nextLinks.key(remaining.first())
        val bucket = _repeatWindows.value[oldKey]
        val repeats = (_repeatWindows.value - oldKey).let { if (bucket == null) it else it + (nextKey to bucket) }
        val deadline = windows.deadlines[oldKey]
        // An existing approved window remains valid for both sides, without extending it.
        val deadlines = (windows.deadlines - oldKey).let {
            if (deadline == null) it else it + (nextKey to deadline) + (pkg to deadline)
        }
        changeLinks(nextLinks, _selected.value, repeats, deadlines)
        _rulesRevision.value++
    }

    private fun changeLinks(next: LinkedApps, selected: Set<String>, repeats: Map<String, RepeatOpenWindow>,
        deadlines: Map<String, Long>, settings: SharedPreferences.Editor.() -> Unit = {}) {
        val encoded = JSONArray().also { array -> next.groups.forEach { group -> array.put(JSONArray(group.sorted())) } }
        val validDeadlines = if (windows.boot == boot) deadlines else emptyMap()
        preferences.edit {
            putString("linked_apps", encoded.toString()); putStringSet("selected", selected)
            preferences.all.keys.filter { it.startsWith("repeat_window:") || it.startsWith("unlock_until:") }.forEach { remove(it) }
            repeats.forEach { (pkg, window) -> putString("repeat_window:$pkg", JSONObject().put("start", window.start)
                .put("count", window.count).put("boot", window.boot).put("ignored", window.ignored).toString()) }
            putInt("unlock_boot", boot)
            validDeadlines.forEach { (pkg, deadline) -> putLong("unlock_until:$pkg", deadline) }
            settings()
        }
        windows = UnlockWindows(boot, validDeadlines)
        _repeatWindows.value = repeats
        _links.value = next
        _selected.value = selected
    }
    val historySince: LocalDate = runCatching { LocalDate.parse(preferences.getString("history_since", null)) }.getOrDefault(LocalDate.now())
    private val _history = MutableStateFlow(preferences.all.filterKeys { it.startsWith("history:") }.mapNotNull { (key,value) ->
        runCatching { LocalDate.parse(key.removePrefix("history:")) to decodeDay(value as String) }.getOrNull()
    }.toMap())
    val history = _history.asStateFlow()
    private val _calendarSharing = MutableStateFlow(preferences.getBoolean(CALENDAR_SHARING, true))
    val calendarSharing = _calendarSharing.asStateFlow()
    fun shareMeditations(enabled: Boolean) {
        if (enabled == _calendarSharing.value) return
        preferences.edit { putBoolean(CALENDAR_SHARING, enabled) }
        _calendarSharing.value = enabled
        context.notifyCalendarChanged()
    }

    private val _meditationStreakGap = MutableStateFlow(preferences.getInt("meditation_streak_gap", DEFAULT_MEDITATION_STREAK_GAP)
        .coerceIn(1, MAX_MEDITATION_STREAK_GAP))
    val meditationStreakGap = _meditationStreakGap.asStateFlow()

    fun meditationStreakGap(days: Int) {
        val next = days.coerceIn(1, MAX_MEDITATION_STREAK_GAP)
        preferences.edit { putInt("meditation_streak_gap", next) }
        _meditationStreakGap.value = next
    }

    fun changeRegistration(change: RegistrationChange): Boolean {
        val day = change.day
        if (day > LocalDate.now()) return false
        val updated = change.applyTo(_history.value[day] ?: DayRecord()) ?: return false
        editDay(day) { updated }
        if (!change.removed && day == LocalDate.now()) ReminderNotifications.clearDelivered(context)
        return true
    }
    private val dirtyDays = mutableSetOf<LocalDate>()
    private var lastCheckpoint = SystemClock.elapsedRealtime()
    init {
        preferences.edit { putInt("interval_seconds",_intervalSeconds.value) }
        preferences.edit {
            putString("history_since", historySince.toString())
            // Older versions saved the Undo offer separately from the daily counts.
            remove("meditation_registration_undo")
            remove("registration_removed")
        }
        refreshDay()
        val day = LocalDate.now()
        if (day !in _history.value && _dailyOpens.value.counts.isNotEmpty()) editDay(day) {
            it.copy(opens = _dailyOpens.value.counts.values.sum(), limitExceeded =
                _dailyOpens.value.counts.any { (pkg,count) -> count > (_allowances.value[pkg] ?: DEFAULT_DAILY_ALLOWANCE) })
        }
    }

    fun taskUnlock(pkg: String, enabled: Boolean) {
        val members = linkedMembers(pkg)
        preferences.edit { members.forEach { putBoolean("task_unlock:$it", enabled) } }
        _taskUnlock.value = _taskUnlock.value + members.associateWith { enabled }
    }
    fun unlockMinutes(pkg: String, minutes: Int) {
        val value = minutes.coerceIn(1,180)
        val members = linkedMembers(pkg)
        preferences.edit { members.forEach { putInt("unlock_minutes:$it",value) } }
        _unlockMinutes.value = _unlockMinutes.value + members.associateWith { value }
    }
    fun unlockedPackages(now: Long) = windows.active(now,boot).flatMap { linkedMembers(it) }.toSet()
    /** Display only. The monitor continues to use the two independent approval policies. */
    internal fun liveUnlocks(now: Long) = unlockedPackages(now) + _repeatWindows.value.flatMap { (pkg, window) ->
        if (window.ignored && window.active(now, repeatMinutes(pkg), boot)) linkedMembers(pkg) else emptySet()
    }
    fun unlock(pkg: String, now: Long) {
        if (pkg !in _selected.value) return
        windows = windows.grant(ruleKey(pkg),now,_unlockMinutes.value[pkg] ?: DEFAULT_UNLOCK_MINUTES,boot)
        preferences.edit {
            preferences.all.keys.filter { it.startsWith("unlock_until:") }.forEach { remove(it) }
            putInt("unlock_boot",boot)
            windows.deadlines.forEach { (app,deadline) -> putLong("unlock_until:$app",deadline) }
        }
    }
    fun markBlockingDay(since: LocalDate = LocalDate.now()) {
        if (!_enabled.value || _selected.value.isEmpty()) return
        val today = LocalDate.now()
        var day = since.coerceAtMost(today)
        var changed = false
        while (true) {
            if (_history.value[day]?.blockingTracked != true) {
                editDay(day, persist = false) { it.copy(blockingTracked = true) }
                changed = true
            }
            if (day == today) break
            day = day.plusDays(1)
        }
        // An unchanged poll must leave pending meditation time on its own checkpoint schedule.
        if (changed) flushHistory()
    }
    fun saveUsageTotals(totals: Map<LocalDate,Long>) {
        val today = LocalDate.now()
        var changed = false
        for ((day, total) in totals) {
            val usage = total.coerceAtLeast(0)
            if (day > today || _history.value[day]?.appUsageMs == usage) continue
            editDay(day, persist = false) { it.copy(appUsageMs = usage) }
            changed = true
        }
        if (changed) flushHistory()
    }
    private fun editDay(day: LocalDate, persist: Boolean = true, change: (DayRecord) -> DayRecord) {
        val old = _history.value[day] ?: DayRecord()
        val next = change(old)
        if (old == next) return
        _history.value = _history.value + (day to next)
        dirtyDays.add(day)
        if (persist) flushHistory()
    }
    private fun writeHistory(editor: SharedPreferences.Editor) {
        dirtyDays.forEach { day -> editor.putString("history:$day",encodeDay(_history.value.getValue(day))) }
        dirtyDays.clear()
    }
    private fun flushHistory() {
        // Keep saved running-time progress and the timer checkpoint in the same edit.
        if (dirtyDays.isNotEmpty()) session(_timer.value,persist=true)
    }

    fun allowance(pkg: String, value: Int) {
        val allowed = value.coerceIn(1, MAX_DAILY_ALLOWANCE)
        val members = linkedMembers(pkg)
        preferences.edit { members.forEach { putInt("allowance:$it", allowed) } }
        _allowances.value = _allowances.value + members.associateWith { allowed }
        if (mode(pkg) == BlockingMode.USAGE_LIMITS && usage(pkg).exceeded) editDay(LocalDate.now()) { it.copy(limitExceeded=true) }
    }
    fun refreshDay() {
        val next = _dailyOpens.value.forDay(LocalDate.now().toString())
        if (next != _dailyOpens.value) saveOpens(next)
    }
    fun usage(pkg: String): AppDailyUsage {
        refreshDay()
        return _links.value.usage(pkg, _dailyOpens.value, _allowances.value[pkg] ?: DEFAULT_DAILY_ALLOWANCE)
    }
    fun recordOpen(pkg: String) {
        if (pkg !in _selected.value) return
        saveOpens(_dailyOpens.value.record(pkg, LocalDate.now().toString()))
        editDay(LocalDate.now()) { it.copy(blockingTracked=true, opens=it.opens+1, limitExceeded=it.limitExceeded || usage(pkg).exceeded) }
    }
    private fun saveOpens(value: DailyOpens) {
        preferences.edit {
            preferences.all.keys.filter { it.startsWith("opens:") }.forEach { remove(it) }
            putString("open_day", value.day)
            value.counts.forEach { (pkg, count) -> putInt("opens:$pkg", count) }
        }
        _dailyOpens.value = value
    }
    fun select(pkg: String) {
        if (pkg in _selected.value) unlinkApp(pkg)
        val next = _selected.value.toMutableSet().apply { if (!add(pkg)) remove(pkg) }.toSet()
        preferences.edit().putStringSet("selected", next).apply()
        _selected.value = next
        if (pkg !in next) {
            clearRepeatWindow(pkg)
            windows = windows.copy(deadlines=windows.deadlines-pkg)
            preferences.edit { remove("unlock_until:$pkg") }
        }
    }
    fun enable(value: Boolean) { preferences.edit().putBoolean("enabled", value).apply(); _enabled.value = value }
    fun duration(value: Int) {
        if(!_timer.value.configurationEditable || _guidedAudioId.value != null) return
        if(_guidedAudioId.value==null && _duration.value==value.coerceIn(1,180)) return
        _guidedAudioId.value = null
        _guidedPauseSeconds.value = 0
        preferences.edit { remove("guided_audio"); remove("guided_extra_ms"); remove("guided_pause_seconds"); remove("guided_mix") }
        val nextInterval=resizeChime(_intervalSeconds.value,_duration.value,value)
        _duration.value = value.coerceIn(1, 180)
        preferences.edit().putInt("minutes", _duration.value).apply()
        intervalSeconds(nextInterval)
        preferences.edit { detachPreset(this) }
        session(readySession())
    }
    fun intervalSeconds(value: Int) {
        if(!_timer.value.configurationEditable || _guidedAudioId.value != null) return
        val next=snapChime(value,_duration.value)
        if(next==_intervalSeconds.value) return
        _intervalSeconds.value = next
        preferences.edit { putInt("interval_seconds", _intervalSeconds.value); detachPreset(this) }
        if(_timer.value.status==TimerStatus.PAUSED) session(readySession())
    }
    fun session(value: TimerSession, persist: Boolean = true) {
        val old = _timer.value
        var completion: CalendarMeditation? = null
        if (old.status == TimerStatus.RUNNING && value.durationMs == old.durationMs &&
            value.status in setOf(TimerStatus.RUNNING,TimerStatus.PAUSED,TimerStatus.FINISHED)) {
            val delta = (old.remainingMs-value.remainingMs).coerceAtLeast(0)
            val now = SystemClock.elapsedRealtime()
            val overdue = if (value.status == TimerStatus.FINISHED && old.guidedAudioId == null)
                (now - old.deadlineMs).coerceAtLeast(0) else 0
            val end = System.currentTimeMillis()-overdue
            splitRunningTime(end-delta,end,ZoneId.systemDefault()).forEach { (day,ms) ->
                editDay(day,persist=false) { it.copy(meditationMs=it.meditationMs+ms) }
            }
            if (value.status==TimerStatus.FINISHED) {
                val day = java.time.Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault()).toLocalDate()
                editDay(day,persist=false) { it.copy(sessions=it.sessions+1) }
                if (_calendarSharing.value && context.calendarInstalled()) {
                    completion = old.calendarCompletion(end, now - overdue)
                }
                ReminderNotifications.clearDelivered(context)
            }
        }
        _timer.value = value
        if (persist || value.status == TimerStatus.FINISHED || SystemClock.elapsedRealtime()-lastCheckpoint >= 10_000) {
            preferences.edit {
                writeSession(value, this)
                completion?.let { putString(CALENDAR_PREFIX + it.id, it.encode()) }
            }
            if (completion != null) context.notifyCalendarChanged()
        }
    }
    private fun writeSession(value: TimerSession, editor: SharedPreferences.Editor) {
        lastCheckpoint = SystemClock.elapsedRealtime()
        editor.putLong("total", value.durationMs).putLong("remaining", value.remainingMs)
            .putLong("deadline", value.deadlineMs).putLong("chime_ms", value.intervalMs)
            .putLong("last_chime", value.lastChime).putString("status", value.status.name)
            .putInt("boot", boot)
            .putString("session_audio", value.guidedAudioId).putBoolean("waiting_audio", value.waitingForAudio)
            .putString("session_mix_plan", value.guidedMixPlan)
        if (value.status == TimerStatus.RUNNING || value.status == TimerStatus.PAUSED)
            editor.putLong("session_start_elapsed", value.startedElapsedMs)
        else editor.remove("session_start_elapsed")
        writeHistory(editor)
    }
    private fun restore(): TimerSession {
        val status = runCatching { TimerStatus.valueOf(preferences.getString("status", "IDLE")!!) }.getOrDefault(TimerStatus.IDLE)
        if (preferences.getInt("boot", -1) != boot) return readySession()
        val waiting = preferences.getBoolean("waiting_audio", false)
        val audio = GuidedMeditations.find(preferences.getString("session_audio", null))?.id
        if(audio != null && status in setOf(TimerStatus.IDLE,TimerStatus.FINISHED)) return readySession().copy(status=status)
        val plan = preferences.getString("session_mix_plan", null)
        val total = preferences.getLong("total",600_000)
        val fixedDuration = GuidedMeditations.find(audio)?.durationMs ?: 600_000L
        val oldRecording = audio != null && (total != fixedDuration || plan != null) && !GuidedPlan.validFor(plan,audio,total)
        if ((oldRecording || plan == null) && (plan?.startsWith("studio-") == true || plan?.startsWith("breath-short-") == true ||
                plan?.startsWith("guided-cut-") == true ||
                GuidedMeditations.additions.any { it.id == audio })) return readySession()
        if(oldRecording) return TimerSession(durationMs = fixedDuration, guidedAudioId = audio,
            status = if(status in setOf(TimerStatus.RUNNING, TimerStatus.PAUSED)) TimerStatus.PAUSED else TimerStatus.IDLE)
        return TimerSession(preferences.getLong("total", 600_000), preferences.getLong("remaining", 600_000),
            preferences.getLong("deadline", 0), preferences.getLong("chime_ms", 0),
            preferences.getLong("last_chime", 0), if((waiting || audio != null) && status == TimerStatus.RUNNING) TimerStatus.PAUSED else status,
            audio, guidedMixPlan = plan.takeIf { GuidedPlan.validFor(it,audio,total) },
            startedElapsedMs = preferences.getLong("session_start_elapsed", -1))
    }
}

private fun decodeDay(encoded: String): DayRecord = JSONObject(encoded).let {
    DayRecord(it.optLong("meditation"),it.optInt("sessions"),it.optBoolean("tracked"),it.optBoolean("exceeded"),
        it.optInt("opens"),if (it.has("usage")) it.getLong("usage") else null, it.optInt("registered_sessions").coerceAtLeast(0))
}
private fun encodeDay(day: DayRecord) = JSONObject().apply {
    put("meditation",day.meditationMs); put("sessions",day.sessions); put("tracked",day.blockingTracked)
    put("registered_sessions",day.registeredSessions)
    put("exceeded",day.limitExceeded); put("opens",day.opens); day.appUsageMs?.let { put("usage",it) }
}.toString()

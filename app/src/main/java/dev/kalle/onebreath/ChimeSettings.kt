package dev.kalle.onebreath

enum class ChimeEvent(val key: String, private val labelEn: String) {
    START("start", "Start"), INTERVAL("interval", "Interval"), END("end", "End");

    val label: String get() = enumText(labelEn)

    internal fun queueHeading(intervalEnabled: Boolean): String =
        if (this == INTERVAL && !intervalEnabled) "$label · ${chimeLabel(0)}" else label
}

enum class ChimeSound(val key: String, private val labelEn: String) {
    OFF("off", "Off"), CHIME("chime", "Chime"), DOUBLE("double", "Double"),
    GONG("gong", "Gong"), BOWL("bowl", "Bowl"), WOOD("wood", "Wood"),
    TEMPLE("temple", "Temple"), SINGING_BOWL("singing_bowl", "Singing bowl"), SHIMMER("shimmer", "Shimmer"),
    CLEAR_CHIME("chime_a", "Clear chime"), SMALL_BELL("chime_b", "Small bell"),
    CLEAR_DOUBLE("double_a", "Clear chime, twice"), FIFTH_DOUBLE("double_b", "Two tones, a fifth apart"),
    BOSSED_GONG("gong_a", "Bossed gong"), GREAT_BELL("gong_b", "Great bell"),
    RIN_BOWL("bowl_a", "Rin bowl"), CRYSTAL_BOWL("bowl_b", "Crystal bowl"),
    ROSEWOOD("wood_a", "Rosewood bar"), WOODEN_FISH("wood_b", "Wooden fish"),
    ZEN_RIN("temple_a", "Zen rin"), TEMPLE_BELL("temple_b", "Temple bell"),
    TIBETAN_BOWL("singing_bowl_a", "Tibetan bowl"), LOW_CRYSTAL_BOWL("singing_bowl_b", "Crystal bowl, low"),
    OPEN_FIFTHS("shimmer_a", "Open fifths"), WIND_CHIMES("shimmer_b", "Wind-chime sparkle");

    val label: String get() = enumText(labelEn)
}

enum class ChimeVibration(val key: String, private val labelEn: String, val timings: List<Long>, val amplitudes: List<Int>) {
    OFF("off", "Off", emptyList(), emptyList()),
    SINGLE("single", "Single", listOf(0, 220), listOf(0, 150)),
    DOUBLE("double", "Double", listOf(0, 160, 180, 160), listOf(0, 150, 0, 150)),
    TRIPLE("triple", "Triple", listOf(0, 110, 140, 110, 140, 110), listOf(0, 150, 0, 150, 0, 150)),
    WAVE("wave", "Wave", listOf(0, 180, 240, 300, 300, 240, 180), listOf(0, 45, 90, 150, 110, 65, 30));

    val durationMs: Long get() = timings.sum()

    val label: String get() = enumText(labelEn)
}

data class ChimeStep(val sound: ChimeSound = ChimeSound.OFF, val vibration: ChimeVibration = ChimeVibration.OFF) {
    val silent get() = sound == ChimeSound.OFF && vibration == ChimeVibration.OFF
    val label get() = when {
        sound == ChimeSound.OFF -> vibration.label
        vibration == ChimeVibration.OFF -> sound.label
        else -> "${sound.label} · ${vibration.label}"
    }
    val description get() = if(sound == ChimeSound.OFF) (if (AppLanguage.swedish) "Vibration: ${vibration.label}" else "${vibration.label} vibration") else label
    val key get() = "${sound.key}:${vibration.key}"
}

data class ChimeCue(val entries: List<ChimeStep>) {
    // Legacy constructors preserve simultaneous sound/vibration settings during migration.
    constructor(sounds: List<ChimeSound>, vibration: ChimeVibration = ChimeVibration.OFF) : this(
        sounds.filter { it != ChimeSound.OFF }.map { ChimeStep(it, vibration) }.ifEmpty {
            if(vibration == ChimeVibration.OFF) emptyList() else listOf(ChimeStep(vibration=vibration))
        })
    constructor(sound: ChimeSound, vibration: ChimeVibration = ChimeVibration.OFF) : this(listOf(sound), vibration)
    constructor(step: ChimeStep) : this(listOf(step).filterNot { it.silent })
    val sound: ChimeSound get() = entries.firstOrNull()?.sound ?: ChimeSound.OFF
    val vibration: ChimeVibration get() = entries.firstOrNull()?.vibration ?: ChimeVibration.OFF
    val sounds: List<ChimeSound> get() = entries.map { it.sound }.ifEmpty { listOf(ChimeSound.OFF) }
    val soundKeys: String get() = sounds.joinToString(",") { it.key }
    val entryKeys: String get() = entries.joinToString(",") { it.key }
}

fun defaultCue(event: ChimeEvent) = ChimeCue(if (event == ChimeEvent.END) ChimeSound.DOUBLE else ChimeSound.CHIME)

fun decodeCue(event: ChimeEvent, sound: String?, vibration: String?): ChimeCue {
    val decoded = sound?.split(',')?.mapNotNull { key -> ChimeSound.entries.firstOrNull { it.key == key } }.orEmpty()
    val audible = decoded.filter { it != ChimeSound.OFF }
    return ChimeCue(audible.ifEmpty { listOf(if (ChimeSound.OFF in decoded) ChimeSound.OFF else defaultCue(event).sound) },
        ChimeVibration.entries.firstOrNull { it.key == vibration } ?: ChimeVibration.OFF)
}

/** Mixed sequences persist every occurrence, including adjacent duplicate vibrations. */
fun decodeChimeQueue(event: ChimeEvent, encoded: String?, legacySound: String?, legacyVibration: String?): ChimeCue {
    if(encoded == null) return decodeCue(event,legacySound,legacyVibration)
    if(encoded.isEmpty()) return ChimeCue(ChimeSound.OFF)
    val entries=encoded.split(',').mapNotNull { item ->
        val parts=item.split(':')
        if(parts.size!=2) return@mapNotNull null
        val sound=ChimeSound.entries.firstOrNull { it.key==parts[0] } ?: return@mapNotNull null
        val vibration=ChimeVibration.entries.firstOrNull { it.key==parts[1] } ?: return@mapNotNull null
        ChimeStep(sound,vibration).takeUnless { it.silent }
    }
    return if(entries.isEmpty()) decodeCue(event,legacySound,legacyVibration) else ChimeCue(entries)
}

// Sound-only projection retained for callers that inspect legacy settings.
val ChimeCue.queue: List<ChimeSound> get() = entries.map { it.sound }.filter { it != ChimeSound.OFF }
fun ChimeCue.addStep(step: ChimeStep) = if(step.silent) this else ChimeCue(entries + step)
fun ChimeCue.removeStep(index: Int) = ChimeCue(entries.filterIndexed { i, _ -> i != index })
fun ChimeCue.addSound(sound: ChimeSound) = addStep(ChimeStep(sound))
fun ChimeCue.removeSound(index: Int) = removeStep(index)

/** One local inverse, valid only for the queues produced by this removal. */
internal class ChimeRemoval(queues: Map<ChimeEvent, ChimeCue>, val event: ChimeEvent, val index: Int) {
    val step = queues.getValue(event).entries[index]
    val remaining = queues + (event to queues.getValue(event).removeStep(index))

    fun restore(current: Map<ChimeEvent, ChimeCue>): Map<ChimeEvent, ChimeCue>? {
        if (current != remaining) return null
        val entries = current.getValue(event).entries.toMutableList()
        entries.add(index, step)
        return current + (event to ChimeCue(entries))
    }
}

/** The insertion index refers to the target sequence before removal of the source item. */
fun Map<ChimeEvent, ChimeCue>.moveChime(source: ChimeEvent, index: Int, target: ChimeEvent, insertion: Int): Map<ChimeEvent, ChimeCue> {
    val from = getValue(source).entries
    val step = from.getOrNull(index) ?: return this
    val to = getValue(target).entries
    val slot = insertion.coerceIn(0, to.size)
    if (source == target) {
        val next = from.toMutableList().apply {
            removeAt(index)
            add(if (slot > index) slot - 1 else slot, step)
        }
        return this + (source to ChimeCue(next))
    }
    return this + (source to getValue(source).removeStep(index)) +
        (target to ChimeCue(to.toMutableList().apply { add(slot, step) }))
}

data class RotatedCue(val cue: ChimeCue, val lastSound: String, val lastIndex: Int = 0)

/** A bounded position distinguishes duplicate entries; the old sound ID migrates existing rotations. */
fun ChimeCue.nextAfter(lastSound: String?, lastIndex: Int? = null): RotatedCue {
    val choices = entries
    if (choices.isEmpty()) return RotatedCue(ChimeCue(ChimeSound.OFF), ChimeSound.OFF.key)
    val index = lastIndex?.takeIf { it in choices.indices } ?: choices.indexOfFirst { it.sound.key == lastSound }
    val nextIndex = (index + 1) % choices.size
    val next = choices[nextIndex]
    return RotatedCue(ChimeCue(next), next.sound.key, nextIndex)
}

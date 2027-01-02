package dev.kalle.onebreath

import kotlin.math.roundToInt
import kotlin.random.Random

/** Whole seconds of practice silence between complete sections, including the original quiet time. */
object GuidedPauses {
    const val MAX_SECONDS = 300
    fun count(id: String?) = Studio[id]?.gaps ?: when(id) {
        GuidedMeditations.first.id -> GuidedMixCatalog.sections.lastIndex
        GuidedMeditations.bodyScan.id -> BodyScanCatalog.sections.lastIndex
        else -> 0
    }
    fun normalize(id: String?, seconds: Int) = if(count(id)==0) 0 else seconds.coerceIn(0,MAX_SECONDS)
    internal fun sections(id: String, legacy: Boolean = false) = when(id) {
        GuidedMeditations.first.id -> GuidedMixCatalog.sections
        GuidedMeditations.glenBreath.id -> GlenBreathCatalog.sections
        GuidedMeditations.glenBodyScan.id -> GlenBodyScanCatalog.sections
        GuidedMeditations.bodyScan.id -> if(legacy) LegacyBodyScanCatalog.sections else BodyScanCatalog.sections
        else -> error("Unknown recording")
    }
    internal fun lengths(id: String, legacy: Boolean = false) = when(id) {
        GuidedMeditations.first.id -> GuidedMixCatalog.frames
        GuidedMeditations.glenBreath.id -> GlenBreathCatalog.frames
        GuidedMeditations.glenBodyScan.id -> GlenBodyScanCatalog.frames
        else -> if(legacy) LegacyBodyScanCatalog.frames else BodyScanCatalog.frames
    }
    internal fun henrySections(id: String, short: Boolean): List<MixSection> {
        require(id == GuidedMeditations.first.id || id == GuidedMeditations.bodyScan.id)
        val source = sections(id)
        return source.dropLast(1) + GuidedClosing.henry(source.last(), short)
    }
    private fun henryFrames(id: String, short: Boolean) = henrySections(id, short).map { section ->
        (section.openings.take(1) + section.shared).sumOf { lengths(id).getValue(it) } +
            section.pauses.sum() + section.quietAfter
    }
    internal fun minimumFrames(id: String): Long = Studio[id]?.previewFrames(0) ?: henryFrames(id, false).sum()
    internal fun milliseconds(frames: Long) = (frames*1000+GuidedMix.RATE-1)/GuidedMix.RATE
    private fun shortFixed(id: String, count: Int): Long = Studio[id]?.estimatedFixed(count)
        ?: Guidance.estimatedFixed(id, count, henryFrames(id, true))

    fun durationMs(id: String, seconds: Int, sections: Int = Guidance.full(id)): Long {
        val n = Guidance.normalize(id, sections)
        val pause = normalize(id, seconds)
        if (n < Guidance.full(id)) return milliseconds(shortFixed(id, n) + pause * (n - 1) * GuidedMix.RATE.toLong())
        return milliseconds(Studio[id]?.previewFrames(pause) ?: (minimumFrames(id) + pause * count(id) * GuidedMix.RATE.toLong()))
    }
    fun forDurationMs(id: String, durationMs: Long, sections: Int = Guidance.full(id)): Int {
        val n = Guidance.normalize(id, sections)
        if (n < Guidance.full(id)) return Guidance.nearest(durationMs, shortFixed(id, n), n)
        return Studio[id]?.nearest(durationMs) ?: normalize(id,
            ((durationMs/1000.0*GuidedMix.RATE-minimumFrames(id))/(count(id)*GuidedMix.RATE.toDouble())).roundToInt())
    }
    fun forMinutes(id: String, minutes: Int): Int = forDurationMs(id, minutes*60_000L)
    fun defaultSeconds(id: String) = forMinutes(id,if(GuidedMeditations.isBodyScan(id)) 14 else 10)
    // Only the original full 10-minute setting changes. Custom pauses and cuts retain their values.
    internal fun revisedDeepBreathPause(id: String?, seconds: Int, sections: Int) =
        if (id == GuidedMeditations.deepBreath.id && Guidance.normalize(id, sections) == Guidance.full(id) &&
            seconds == Studio.originalDeepBreath.defaultSeconds) defaultSeconds(id) else seconds
    // Preserve edited total durations; upgrade the old standard Body Scan to its more spacious default.
    fun migrateSeconds(id: String?, seconds: Int): Int = if(id!=GuidedMeditations.bodyScan.id) normalize(id,seconds)
        else if(seconds==26) defaultSeconds(id) else legacySeconds(id,11_000L*seconds+309_580L-600_000L)
    fun legacySeconds(id: String?, extraMs: Long): Int = if(count(id)==0) 0 else normalize(id,
        ((600_000.0+extraMs-milliseconds(minimumFrames(id!!)))/(count(id)*1000.0)).roundToInt())
}

internal data class GuidedTimeline(val recording: String, val frames: Long, val spans: List<MixSpan>) {
    val durationMs get() = GuidedPauses.milliseconds(frames)
}

/** Version the ending with the plan so earlier checkpoints keep their timing and cached audio. */
internal object GuidedPlan {
    private const val VERSION = "guided-pauses-v4"
    private const val CUT = "guided-cut-v2"
    fun choose(configuration: MeditationConfiguration, random: Random = Random.Default): String? {
        val value = configuration.normalized()
        val id = value.guidedAudioId ?: return null
        val remove = Guidance.full(id) - value.guidanceSections
        if (remove > 0) {
            // Draw all variants first so moving either slider keeps the same underlying take.
            val variants = Studio[id]?.variants(random) ?: if (id == GuidedMeditations.first.id)
                GuidedMix.choose(random) else "ordered"
            val omitted = Guidance.optional(id).shuffled(random).take(remove).sorted().joinToString(",")
            return "$CUT;$id;${value.guidedPauseSeconds};$omitted;$variants"
        }
        Studio[id]?.let { return it.choose(value.guidedPauseSeconds!!, random) }
        val choices = if(id == GuidedMeditations.first.id) GuidedMix.decode(GuidedMix.choose(random))
            else GuidedPauses.sections(id).map { MixChoice(it.id,0) }
        val timeline = compose(id,choices,value.guidedPauseSeconds!!)
        val starts = starts(timeline,choices,id)
        return "$VERSION;$id;${value.guidedPauseSeconds};" + choices.mapIndexed { i,c ->
            "${c.section}:${c.opening}:${starts[i]}"
        }.joinToString(",") + ";${timeline.frames}"
    }
    private fun validateChoices(id: String, choices: List<MixChoice>, legacy: Boolean = false) {
        if(id==GuidedMeditations.first.id) GuidedMix.decode(GuidedMix.encode(choices))
        else require(choices==GuidedPauses.sections(id,legacy).map { MixChoice(it.id,0) }) { "Preserve the complete ordered practice" }
    }
    private fun starts(timeline: GuidedTimeline, choices: List<MixChoice>, id: String, legacy: Boolean = false): List<Long> {
        var index=0
        return choices.map { choice ->
            val start=timeline.spans[index].start
            index+=1+GuidedPauses.sections(id,legacy).first { it.id==choice.section }.shared.size
            start
        }
    }
    private fun compose(id: String, all: List<MixChoice>, seconds: Int, legacy: Boolean = false,
                        omitted: Set<Int> = emptySet(), originalClosing: Boolean = false): GuidedTimeline {
        validateChoices(id,all,legacy)
        require(seconds==GuidedPauses.normalize(id,seconds))
        val catalogue = if (originalClosing) GuidedPauses.sections(id, legacy)
            else GuidedPauses.henrySections(id, omitted.isNotEmpty())
        val lengths=GuidedPauses.lengths(id,legacy)
        // Henry Breath shuffles the middle. Section numbers always refer to the unshuffled script.
        val excluded = omitted.map { catalogue[it - 1].id }.toSet()
        val choices = all.filterNot { it.section in excluded }
        val folder=when(id) { GuidedMeditations.first.id -> "breath"; GuidedMeditations.glenBreath.id -> "breath-glen-a"; GuidedMeditations.glenBodyScan.id -> "body-scan-glen-a"; else -> "body-scan" }
        var cursor=0L
        val spans=buildList {
            choices.forEachIndexed { index,choice ->
                val section=catalogue.first { it.id==choice.section }
                val opening = section.openings.singleOrNull() ?: section.openings[choice.opening]
                (listOf(opening)+section.shared).forEachIndexed { part,clip ->
                    val size=lengths.getValue(clip)
                    add(MixSpan("$folder/$clip",cursor,size)); cursor+=size
                    if(part<section.pauses.size) cursor+=section.pauses[part]
                }
                cursor+=section.quietAfter
                if(index<choices.lastIndex) cursor+=seconds*GuidedMix.RATE.toLong()
            }
        }
        return GuidedTimeline(id,cursor,spans)
    }
    fun resolve(plan: String): GuidedTimeline {
        if (plan.substringBefore(';') in listOf(CUT, "guided-cut-v1", "breath-short-v1")) {
            val (version, id, pause, level, variants) = plan.split(';', limit = 5)
            val omitted = if (version != "breath-short-v1") {
                val positions = level.split(',').map { it.toInt() }
                require(positions.distinct() == positions && Guidance.optional(id).containsAll(positions))
                positions.toSet()
            } else {
                // The initial Breath draft used a fixed restoration order. Preserve existing checkpoints.
                val count = level.toInt()
                require(GuidedMeditations.isBreath(id) && count in 5..8)
                listOf(6, 7, 4, 5).drop(count - 5).toSet()
            }
            Studio.forPlan(id, variants)?.let { return it.resolve(pause.toInt(), variants, omitted, originalClosing = version != CUT) }
            val choices = if (id == GuidedMeditations.first.id) GuidedMix.decode(variants) else {
                require(id == GuidedMeditations.bodyScan.id && variants == "ordered")
                BodyScanCatalog.sections.map { MixChoice(it.id, 0) }
            }
            return compose(id, choices, pause.toInt(), omitted = omitted, originalClosing = version != CUT)
        }
        if(plan.startsWith("breath-v3;")) return GuidedTimeline(GuidedMeditations.first.id,GuidedMix.FRAMES,
            GuidedMix.spans(plan).map { it.copy(clip="breath/${it.clip}") })
        val fields=plan.split(';')
        if(fields[0] == "studio-v1" || fields[0] == "studio-v2") {
            require(fields.size == 4)
            return requireNotNull(Studio.forPlan(fields[1], fields[3])).resolve(fields[2].toInt(), fields[3],
                originalClosing = fields[0] == "studio-v1")
        }
        if(fields.firstOrNull()=="guided-space-v1") return legacy(fields)
        require(fields.size==5 && fields[0] in listOf(VERSION,"guided-pauses-v3","guided-pauses-v2"))
        val legacy=fields[0]=="guided-pauses-v2"
        val id=fields[1]; val seconds=fields[2].toInt()
        val rows=fields[3].split(',').map { it.split(':').also { parts -> require(parts.size==3) } }
        val choices=rows.map { MixChoice(it[0],it[1].toInt()) }
        val timeline=compose(id,choices,seconds,legacy, originalClosing = fields[0] != VERSION)
        require(rows.map { it[2].toLong() }==starts(timeline,choices,id,legacy))
        require(fields[4].toLong()==timeline.frames)
        return timeline
    }
    private fun legacy(fields: List<String>): GuidedTimeline {
        require(fields.size==4)
        val id=fields[1]; val extra=fields[2].toLong()
        val catalogue=GuidedPauses.sections(id,true)
        require(extra in 1..(catalogue.size-1)*180_000L)
        val rows=fields[3].split(',').map { it.split(':').also { parts -> require(parts.size==3) } }
        val choices=rows.map { MixChoice(it[0],it[1].toInt()) }; validateChoices(id,choices,true)
        val starts=rows.map { it[2].toLong() }; val frames=GuidedMix.FRAMES+extra*GuidedMix.RATE/1000
        require(starts==catalogue.indices.map { catalogue[it].slot+(frames-GuidedMix.FRAMES)*it/catalogue.lastIndex })
        val lengths=GuidedPauses.lengths(id,true); val folder=when(id) { GuidedMeditations.first.id -> "breath"; GuidedMeditations.glenBreath.id -> "breath-glen-a"; GuidedMeditations.glenBodyScan.id -> "body-scan-glen-a"; else -> "body-scan" }
        val spans=buildList {
            choices.forEachIndexed { index,choice ->
                val section=catalogue.first { it.id==choice.section }; var cursor=starts[index]
                (listOf(section.openings[choice.opening])+section.shared).forEachIndexed { part,clip ->
                    val size=lengths.getValue(clip); add(MixSpan("$folder/$clip",cursor,size)); cursor+=size
                    if(part<section.pauses.size) cursor+=section.pauses[part]
                }
                require(cursor+section.quietAfter<=(starts.getOrNull(index+1) ?: frames))
            }
        }
        return GuidedTimeline(id,frames,spans)
    }
    fun validFor(plan: String?, id: String?, durationMs: Long): Boolean = plan!=null && runCatching {
        val timeline=resolve(plan); timeline.recording==id && timeline.durationMs==durationMs
    }.getOrDefault(false)
}

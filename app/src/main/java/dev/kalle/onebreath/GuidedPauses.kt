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
    internal fun minimumFrames(id: String): Long = Studio[id]?.previewFrames(0) ?: sections(id).sumOf { section ->
        (listOf(section.openings.first())+section.shared).sumOf { lengths(id).getValue(it) } + section.pauses.sum()+section.quietAfter
    }
    internal fun milliseconds(frames: Long) = (frames*1000+GuidedMix.RATE-1)/GuidedMix.RATE
    fun durationMs(id: String, seconds: Int) = milliseconds(
        Studio[id]?.previewFrames(normalize(id,seconds))
            ?: (minimumFrames(id)+normalize(id,seconds)*count(id)*GuidedMix.RATE.toLong()))
    fun forDurationMs(id: String, durationMs: Long): Int = Studio[id]?.nearest(durationMs) ?: normalize(id,
        ((durationMs/1000.0*GuidedMix.RATE-minimumFrames(id))/(count(id)*GuidedMix.RATE.toDouble())).roundToInt())
    fun forMinutes(id: String, minutes: Int): Int = forDurationMs(id, minutes*60_000L)
    fun defaultSeconds(id: String) = forMinutes(id,if(GuidedMeditations.isBodyScan(id)) 14 else 10)
    // Preserve edited total durations; upgrade the old standard Body Scan to its more spacious default.
    fun migrateSeconds(id: String?, seconds: Int): Int = if(id!=GuidedMeditations.bodyScan.id) normalize(id,seconds)
        else if(seconds==26) defaultSeconds(id) else legacySeconds(id,11_000L*seconds+309_580L-600_000L)
    fun legacySeconds(id: String?, extraMs: Long): Int = if(count(id)==0) 0 else normalize(id,
        ((600_000.0+extraMs-milliseconds(minimumFrames(id!!)))/(count(id)*1000.0)).roundToInt())
}

internal data class GuidedTimeline(val recording: String, val frames: Long, val spans: List<MixSpan>) {
    val durationMs get() = GuidedPauses.milliseconds(frames)
}

/** Resolved section starts and frame count are saved once. Both older plan versions stay readable. */
internal object GuidedPlan {
    private const val VERSION = "guided-pauses-v3"
    fun choose(configuration: MeditationConfiguration, random: Random = Random.Default): String? {
        val value = configuration.normalized()
        val id = value.guidedAudioId ?: return null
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
    private fun compose(id: String, choices: List<MixChoice>, seconds: Int, legacy: Boolean = false): GuidedTimeline {
        validateChoices(id,choices,legacy)
        require(seconds==GuidedPauses.normalize(id,seconds))
        val catalogue=GuidedPauses.sections(id,legacy); val lengths=GuidedPauses.lengths(id,legacy)
        val folder=when(id) { GuidedMeditations.first.id -> "breath"; GuidedMeditations.glenBreath.id -> "breath-glen-a"; GuidedMeditations.glenBodyScan.id -> "body-scan-glen-a"; else -> "body-scan" }
        var cursor=0L
        val spans=buildList {
            choices.forEachIndexed { index,choice ->
                val section=catalogue.first { it.id==choice.section }
                (listOf(section.openings[choice.opening])+section.shared).forEachIndexed { part,clip ->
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
        if(plan.startsWith("breath-v3;")) return GuidedTimeline(GuidedMeditations.first.id,GuidedMix.FRAMES,
            GuidedMix.spans(plan).map { it.copy(clip="breath/${it.clip}") })
        val fields=plan.split(';')
        if(fields.firstOrNull()=="studio-v1") {
            require(fields.size == 4)
            return requireNotNull(Studio[fields[1]]).resolve(fields[2].toInt(), fields[3])
        }
        if(fields.firstOrNull()=="guided-space-v1") return legacy(fields)
        require(fields.size==5 && fields[0] in listOf(VERSION,"guided-pauses-v2"))
        val legacy=fields[0]=="guided-pauses-v2"
        val id=fields[1]; val seconds=fields[2].toInt()
        val rows=fields[3].split(',').map { it.split(':').also { parts -> require(parts.size==3) } }
        val choices=rows.map { MixChoice(it[0],it[1].toInt()) }
        val timeline=compose(id,choices,seconds,legacy)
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

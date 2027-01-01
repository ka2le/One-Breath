package dev.kalle.onebreath

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GuidedPausesTest {
    @Test fun wholeSecondPausesIncludeExistingQuietAndCanShortenBelowTenMinutes() {
        assertEquals(53,GuidedPauses.defaultSeconds(GuidedMeditations.first.id))
        assertEquals(19,GuidedPauses.defaultSeconds(GuidedMeditations.bodyScan.id))
        for(recording in listOf(GuidedMeditations.first,GuidedMeditations.bodyScan)) {
            for(seconds in 0..GuidedPauses.MAX_SECONDS) {
                val config=guidedConfiguration(recording).copy(guidedPauseSeconds=seconds).normalized()
                val plan=GuidedPlan.choose(config)!!; val timeline=GuidedPlan.resolve(plan)
                assertTrue(GuidedPlan.validFor(plan,recording.id,timeline.durationMs))
                val catalog=GuidedPauses.henrySections(recording.id, false)
                val sections=plan.split(';')[3].split(',').map { row -> catalog.single { it.id==row.substringBefore(':') } }
                assertEquals(timeline.spans.sumOf { it.frames } + sections.sumOf { it.pauses.sum()+it.quietAfter } +
                    seconds*GuidedPauses.count(recording.id)*GuidedMix.RATE.toLong(),timeline.frames)
                var index=0
                sections.dropLast(1).forEach { section ->
                    index+=section.shared.size+1
                    val last=timeline.spans[index-1]; val next=timeline.spans[index]
                    assertEquals(seconds*GuidedMix.RATE.toLong()+section.quietAfter,next.start-last.start-last.frames)
                }
                assertEquals(timeline,GuidedPlan.resolve(plan))
            }
            assertTrue(guidedConfiguration(recording).copy(guidedPauseSeconds=0).durationMs<600_000)
            assertTrue(guidedConfiguration(recording).copy(guidedPauseSeconds=10).durationMs<600_000)
            assertTrue(guidedConfiguration(recording).normalized().guidedPauseSeconds!!>0)
        }
    }
    @Test fun shortcutsUseNearestWholeSecondAndShowTheActualTotal() {
        for(recording in listOf(GuidedMeditations.first,GuidedMeditations.bodyScan)) {
            for(minutes in listOf(10,15,20,30)) {
                val seconds=GuidedPauses.forMinutes(recording.id,minutes)
                val config=guidedConfiguration(recording).copy(guidedPauseSeconds=seconds)
                val timeline=GuidedPlan.resolve(GuidedPlan.choose(config)!!)
                assertTrue(abs(minutes*60_000L-config.durationMs)<=GuidedPauses.count(recording.id)*500L+1)
                if(recording==GuidedMeditations.bodyScan) assertEquals(config.durationMs,timeline.durationMs)
            }
        }
    }
    @Test fun randomizedMixedPlansKeepAllSpeechAndProtectedClosingAtZeroAndLongPauses() {
        repeat(1000) { seed ->
            val seconds=listOf(0,1,26,53,GuidedPauses.MAX_SECONDS)[seed%5]
            val config=guidedConfiguration(GuidedMeditations.first).copy(guidedPauseSeconds=seconds)
            val plan=GuidedPlan.choose(config,Random(seed))!!; val timeline=GuidedPlan.resolve(plan)
            val spans=timeline.spans
            assertEquals(22,spans.size)
            assertEquals(spans.size,spans.map { it.clip }.toSet().size)
            assertTrue(spans.zipWithNext().all { (a,b) -> a.start+a.frames<=b.start })
            val closing=spans.takeLast(5)
            assertEquals(listOf("acknowledge", "notice", "day", "over"),
                closing.drop(1).map { it.clip.substringAfter("--") })
            assertEquals(listOf(2L,3L,6L,5L).map { it*GuidedMix.RATE },closing.zipWithNext().map { (a,b) -> b.start-a.start-a.frames })
            assertEquals(0L,timeline.frames-spans.last().start-spans.last().frames)
            assertTrue(GuidedPlan.validFor(plan,GuidedMeditations.first.id,timeline.durationMs))
            val paused=TimerSession(durationMs=timeline.durationMs,guidedAudioId=GuidedMeditations.first.id,guidedMixPlan=plan).start(1000).pause(2000)
            assertEquals(plan,paused.start(4000).guidedMixPlan)
        }
        val body=GuidedPlan.resolve(GuidedPlan.choose(guidedConfiguration(GuidedMeditations.bodyScan).copy(guidedPauseSeconds=0))!!)
        assertEquals(GuidedPauses.henrySections(body.recording, false).flatMap { it.openings+it.shared }.map { "body-scan/$it" },body.spans.map { it.clip })
    }
    @Test fun olderSettingsAndBothOldPlanVersionsRemainReadable() {
        for(recording in listOf(GuidedMeditations.first,GuidedMeditations.bodyScan)) {
            assertEquals(GuidedPauses.forMinutes(recording.id,10),GuidedPauses.legacySeconds(recording.id,0))
            assertEquals(GuidedPauses.forMinutes(recording.id,15),GuidedPauses.legacySeconds(recording.id,300_000))
            val sections=GuidedPauses.sections(recording.id,true)
            val old="guided-space-v1;${recording.id};300000;"+sections.mapIndexed { i,s -> "${s.id}:0:${s.slot+300L*GuidedMix.RATE*i/sections.lastIndex}" }.joinToString(",")
            assertTrue(GuidedPlan.validFor(old,recording.id,900_000))
        }
        assertTrue(GuidedPlan.validFor(GuidedMix.choose(Random(1)),GuidedMeditations.first.id,600_000))
    }
    @Test fun boundsAndMalformedPlansCannotChangeSpeechOrInventAnImpossibleTimeline() {
        assertEquals(0,guidedConfiguration().copy(guidedPauseSeconds=-1).normalized().guidedPauseSeconds)
        assertEquals(GuidedPauses.MAX_SECONDS,guidedConfiguration().copy(guidedPauseSeconds=Int.MAX_VALUE).normalized().guidedPauseSeconds)
        assertEquals(initialTimerConfiguration().normalized(),initialTimerConfiguration().copy(guidedPauseSeconds=99).normalized())
        val config=guidedConfiguration(GuidedMeditations.bodyScan).copy(guidedPauseSeconds=26)
        val plan=GuidedPlan.choose(config)!!
        listOf(plan.replace("guided-pauses-v4","unknown"),plan.replace("settle:0:0","settle:0:1"),
            plan.replace("neck:0","neck:1"),plan.replace("ankles:0","belly:0"),plan.replace(";26;",";-1;")).forEach {
            assertFalse(GuidedPlan.validFor(it,config.guidedAudioId,config.durationMs))
        }
        assertFalse(GuidedPlan.validFor(plan,GuidedMeditations.first.id,config.durationMs))
        assertFalse(GuidedPlan.validFor(plan,config.guidedAudioId,config.durationMs+1))
    }
    @Test fun bodyScanKeepsSeparateFocusesAndTimeBeforeTheReminderAtBothDurations() {
        val id=GuidedMeditations.bodyScan.id
        assertEquals(28,GuidedPauses.count(id))
        assertEquals(10,GuidedPauses.forMinutes(id,10))
        assertEquals(19,GuidedPauses.migrateSeconds(id,26))
        assertEquals(595_580L,GuidedPauses.durationMs(id,10))
        for(minutes in listOf(10,14)) {
            val timeline=GuidedPlan.resolve(GuidedPlan.choose(guidedConfiguration(GuidedMeditations.bodyScan)
                .copy(guidedPauseSeconds=GuidedPauses.forMinutes(id,minutes)))!!)
            val ids=BodyScanCatalog.sections.map { it.id }
            assertTrue(ids.indexOf("knees")<ids.indexOf("thighs"))
            assertEquals(listOf("hands","wrists","forearms","elbows","upper-arms","shoulders"),ids.subList(ids.indexOf("hands"),ids.indexOf("shoulders")+1))
            assertEquals(listOf("jaw","lips","cheeks","eyes","forehead","scalp"),ids.subList(ids.indexOf("jaw"),ids.indexOf("scalp")+1))
            val reminder=timeline.spans.first { it.clip=="body-scan/paced-return" }
            val previous=timeline.spans[timeline.spans.indexOf(reminder)-1]
            assertTrue(reminder.start-previous.start-previous.frames>=22L*GuidedMix.RATE)
        }
    }
    @Test fun previousBodyPlanRetainsItsOriginalFramesAndOrder() {
        val id=GuidedMeditations.bodyScan.id
        var cursor=0L
        val parts=LegacyBodyScanCatalog.sections.map { s ->
            val result="${s.id}:0:$cursor"
            cursor+=(s.openings.take(1)+s.shared).sumOf { LegacyBodyScanCatalog.frames.getValue(it) }+s.pauses.sum()+s.quietAfter
            if(s.id!="closing") cursor+=26L*GuidedMix.RATE
            result
        }
        val plan="guided-pauses-v2;$id;26;${parts.joinToString(",")};$cursor"
        val restored=GuidedPlan.resolve(plan)
        assertEquals(595_580L,restored.durationMs)
        assertEquals(27,restored.spans.size)
    }
}

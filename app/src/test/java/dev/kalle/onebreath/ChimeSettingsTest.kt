package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class ChimeSettingsTest {
    @Test fun undoOnlyRestoresTheRemovedOccurrenceAndRejectsLaterEdits() {
        val wood = ChimeStep(ChimeSound.WOOD)
        val pair = ChimeStep(ChimeSound.BOWL, ChimeVibration.WAVE)
        val buzz = ChimeStep(vibration = ChimeVibration.DOUBLE)
        val queues = ChimeEvent.entries.associateWith(::defaultCue) +
            (ChimeEvent.INTERVAL to ChimeCue(listOf(wood, pair, wood, buzz)))
        for (event in ChimeEvent.entries) {
            for (index in queues.getValue(event).entries.indices) {
                val removal = ChimeRemoval(queues, event, index)
                assertEquals(queues.getValue(event).entries[index], removal.step)
                assertEquals(queues, removal.restore(removal.remaining))
                val later = removal.remaining + (ChimeEvent.START to ChimeCue(buzz))
                assertNull(removal.restore(later))
            }
        }
        val removed = ChimeRemoval(queues, ChimeEvent.INTERVAL, 2)
        assertEquals(listOf(wood, pair, buzz), removed.remaining.getValue(ChimeEvent.INTERVAL).entries)
        val moved = removed.remaining.moveChime(ChimeEvent.INTERVAL, 0, ChimeEvent.END, 0)
        assertNull(removed.restore(moved))
    }

    @Test fun rotationWrapsInSelectionOrderAndKeepsVibration() {
        val cue = ChimeCue(listOf(ChimeSound.WOOD, ChimeSound.GONG, ChimeSound.CHIME), ChimeVibration.WAVE)
        var last: String? = null
        val actual = (1..7).map {
            val next = cue.nextAfter(last); last = next.lastSound
            assertEquals(ChimeVibration.WAVE, next.cue.vibration)
            next.cue.sound
        }
        assertEquals(listOf(ChimeSound.WOOD, ChimeSound.GONG, ChimeSound.CHIME,
            ChimeSound.WOOD, ChimeSound.GONG, ChimeSound.CHIME, ChimeSound.WOOD), actual)
    }
    @Test fun serializedQueuesKeepOrderAndDuplicatesAndIgnoreUnknownIds() {
        val cue = ChimeCue(listOf(ChimeSound.SMALL_BELL, ChimeSound.WOOD, ChimeSound.GREAT_BELL), ChimeVibration.DOUBLE)
        assertEquals(cue, decodeCue(ChimeEvent.START, cue.soundKeys, cue.vibration.key))
        assertEquals(listOf(ChimeSound.SMALL_BELL,ChimeSound.WOOD,ChimeSound.WOOD,ChimeSound.GREAT_BELL),
            decodeCue(ChimeEvent.START, "chime_b,removed,wood,wood,gong_b", "double").sounds)
    }
    @Test fun duplicateEntriesEachConsumeASeparateRotationPosition() {
        val cue=ChimeCue(listOf(ChimeSound.WOOD,ChimeSound.WOOD,ChimeSound.GONG),ChimeVibration.WAVE)
        var index: Int?=null
        var last: String?=null
        val actual=(1..7).map {
            val next=cue.nextAfter(last,index); index=next.lastIndex; last=next.lastSound
            assertEquals(ChimeVibration.WAVE,next.cue.vibration)
            next.cue.sound
        }
        assertEquals(listOf(ChimeSound.WOOD,ChimeSound.WOOD,ChimeSound.GONG,ChimeSound.WOOD,ChimeSound.WOOD,ChimeSound.GONG,ChimeSound.WOOD),actual)
    }
    @Test fun oldSoundPositionMigratesAndInvalidPositionFallsBackSafely() {
        val cue=ChimeCue(listOf(ChimeSound.WOOD,ChimeSound.GONG,ChimeSound.BOWL))
        assertEquals(ChimeSound.BOWL,cue.nextAfter("gong").cue.sound)
        assertEquals(ChimeSound.GONG,cue.nextAfter("missing",0).cue.sound)
        assertEquals(ChimeSound.WOOD,cue.nextAfter("missing",99).cue.sound)
    }
    @Test fun addAllowsDuplicatesAndRemovingDeletesOnlyThatOccurrence() {
        val cue=ChimeCue(ChimeSound.OFF).addSound(ChimeSound.WOOD).addSound(ChimeSound.GONG).addSound(ChimeSound.WOOD)
        assertEquals(listOf(ChimeSound.WOOD,ChimeSound.GONG,ChimeSound.WOOD),cue.queue)
        assertEquals(listOf(ChimeSound.WOOD,ChimeSound.WOOD),cue.removeSound(1).queue)
        assertEquals(ChimeVibration.OFF,cue.removeSound(0).vibration)
        assertEquals(ChimeCue(ChimeSound.OFF),cue.removeSound(2).removeSound(1).removeSound(0))
    }
    @Test fun moveWithinQueueWorksInBothDirectionsAndAtItsEnds() {
        val initial=ChimeEvent.entries.associateWith { ChimeCue(listOf(ChimeSound.WOOD,ChimeSound.GONG,ChimeSound.BOWL)) }
        val moved=initial.moveChime(ChimeEvent.START,0,ChimeEvent.START,3)
        assertEquals(listOf(ChimeSound.GONG,ChimeSound.BOWL,ChimeSound.WOOD),moved.getValue(ChimeEvent.START).queue)
        assertEquals(initial,moved.moveChime(ChimeEvent.START,2,ChimeEvent.START,0))
        assertEquals(initial,initial.moveChime(ChimeEvent.START,1,ChimeEvent.START,2))
    }
    @Test fun moveBetweenQueuesPreservesDuplicatesAndEachEntriesFeedback() {
        val initial=mapOf(ChimeEvent.START to ChimeCue(listOf(ChimeSound.WOOD,ChimeSound.WOOD),ChimeVibration.SINGLE),
            ChimeEvent.INTERVAL to ChimeCue(ChimeSound.WOOD,ChimeVibration.WAVE),ChimeEvent.END to defaultCue(ChimeEvent.END))
        val moved=initial.moveChime(ChimeEvent.START,1,ChimeEvent.INTERVAL,0)
        assertEquals(ChimeCue(ChimeSound.WOOD,ChimeVibration.SINGLE),moved.getValue(ChimeEvent.START))
        assertEquals(ChimeCue(listOf(ChimeStep(ChimeSound.WOOD,ChimeVibration.SINGLE),ChimeStep(ChimeSound.WOOD,ChimeVibration.WAVE))),moved.getValue(ChimeEvent.INTERVAL))
        assertEquals(initial.getValue(ChimeEvent.END),moved.getValue(ChimeEvent.END))
    }
    @Test fun movingLastEntryToEmptyQueueSilencesOnlySource() {
        val initial=ChimeEvent.entries.associateWith { ChimeCue(ChimeSound.OFF) }+(ChimeEvent.START to ChimeCue(ChimeSound.GONG))
        val moved=initial.moveChime(ChimeEvent.START,0,ChimeEvent.END,99)
        assertTrue(moved.getValue(ChimeEvent.START).queue.isEmpty())
        assertEquals(listOf(ChimeSound.GONG),moved.getValue(ChimeEvent.END).queue)
        assertEquals(initial,initial.moveChime(ChimeEvent.START,8,ChimeEvent.END,0))
    }
    @Test fun changedSelectionRestartsSafelyWhenPreviousSoundIsAbsent() {
        val cue = ChimeCue(listOf(ChimeSound.WOOD, ChimeSound.GONG))
        assertEquals(ChimeSound.WOOD, cue.nextAfter("removed").cue.sound)
        assertEquals(ChimeSound.WOOD, cue.nextAfter(null).cue.sound)
    }
    @Test fun silentAndSingleSelectionsAreStableAcrossRepeatedEvents() {
        for(sound in listOf(ChimeSound.OFF, ChimeSound.CHIME)) {
            val cue = ChimeCue(sound, ChimeVibration.SINGLE)
            assertEquals(cue, cue.nextAfter(sound.key).cue)
        }
        assertEquals(ChimeSound.OFF, ChimeCue(emptyList<ChimeStep>()).nextAfter(null).cue.sound)
    }
    @Test fun mixedSilenceAndSoundsDecodeToAudibleChoicesOnly() {
        assertEquals(listOf(ChimeSound.GONG,ChimeSound.WOOD), decodeCue(ChimeEvent.START,"off,gong,wood","off").sounds)
    }
    @Test fun everySoundKeepsItsStableIdForAllEvents() {
        assertEquals(ChimeSound.entries.size, ChimeSound.entries.map { it.key }.distinct().size)
        ChimeEvent.entries.forEach { event ->
            ChimeSound.entries.forEach { sound ->
                assertEquals(ChimeCue(sound, ChimeVibration.WAVE), decodeCue(event, sound.key, "wave"))
            }
        }
    }
    @Test fun upgradesKeepExistingBellsAndDoNotAddVibration() {
        assertEquals(ChimeCue(ChimeSound.CHIME), decodeCue(ChimeEvent.START, null, null))
        assertEquals(ChimeCue(ChimeSound.CHIME), decodeCue(ChimeEvent.INTERVAL, null, null))
        assertEquals(ChimeCue(ChimeSound.DOUBLE), decodeCue(ChimeEvent.END, null, null))
    }
    @Test fun unknownIdsFallBackPerEventWhileExplicitSilenceSurvives() {
        assertEquals(defaultCue(ChimeEvent.END), decodeCue(ChimeEvent.END, "removed", "removed"))
        assertEquals(ChimeCue(ChimeSound.OFF, ChimeVibration.WAVE), decodeCue(ChimeEvent.START, "off", "wave"))
        assertEquals(ChimeCue(ChimeSound.GONG), decodeCue(ChimeEvent.INTERVAL, "gong", "off"))
    }
    @Test fun fourthEntryCanBeAVibrationAndRotatesInVisibleOrder() {
        val entries=listOf(ChimeStep(ChimeSound.WOOD),ChimeStep(ChimeSound.GONG),ChimeStep(ChimeSound.WOOD),ChimeStep(vibration=ChimeVibration.WAVE))
        val cue=ChimeCue(entries)
        var index: Int?=null
        val actual=(0..8).map {
            val next=cue.nextAfter(null,index); index=next.lastIndex
            next.cue.entries.single()
        }
        assertEquals(entries+entries+entries.first(),actual)
    }
    @Test fun mixedSequenceEncodingPreservesTypesDuplicatesAndExplicitSilence() {
        val cue=ChimeCue(listOf(ChimeStep(ChimeSound.WOOD),ChimeStep(vibration=ChimeVibration.DOUBLE),ChimeStep(vibration=ChimeVibration.DOUBLE)))
        assertEquals(cue,decodeChimeQueue(ChimeEvent.INTERVAL,cue.entryKeys,null,null))
        assertEquals(ChimeCue(ChimeSound.OFF),decodeChimeQueue(ChimeEvent.END,"","gong","wave"))
        assertEquals(ChimeCue(ChimeStep(vibration=ChimeVibration.WAVE)),decodeChimeQueue(ChimeEvent.START,"missing:wave,off:wave",null,null))
    }
    @Test fun legacyCombinedFeedbackMigratesWithoutLosingItsPatternOrOrder() {
        val legacy=decodeChimeQueue(ChimeEvent.INTERVAL,null,"wood,wood,gong","wave")
        assertEquals(listOf(ChimeStep(ChimeSound.WOOD,ChimeVibration.WAVE),ChimeStep(ChimeSound.WOOD,ChimeVibration.WAVE),ChimeStep(ChimeSound.GONG,ChimeVibration.WAVE)),legacy.entries)
        assertEquals(legacy,decodeChimeQueue(ChimeEvent.INTERVAL,legacy.entryKeys,null,null))
        assertEquals(defaultCue(ChimeEvent.END),decodeChimeQueue(ChimeEvent.END,"unknown:unknown",null,null))
    }
    @Test fun vibrationOccurrenceMovesAndDeletesLikeSoundOccurrences() {
        val initial=ChimeEvent.entries.associateWith {ChimeCue(ChimeSound.OFF)}+
            (ChimeEvent.INTERVAL to ChimeCue(listOf(ChimeStep(ChimeSound.WOOD),ChimeStep(vibration=ChimeVibration.SINGLE),ChimeStep(vibration=ChimeVibration.SINGLE))))
        val moved=initial.moveChime(ChimeEvent.INTERVAL,1,ChimeEvent.END,0)
        assertEquals(listOf(ChimeStep(vibration=ChimeVibration.SINGLE)),moved.getValue(ChimeEvent.END).entries)
        assertEquals(listOf(ChimeStep(ChimeSound.WOOD),ChimeStep(vibration=ChimeVibration.SINGLE)),moved.getValue(ChimeEvent.INTERVAL).entries)
        assertEquals(listOf(ChimeStep(ChimeSound.WOOD)),moved.getValue(ChimeEvent.INTERVAL).removeStep(1).entries)
    }
    @Test fun patternsAreBoundedNonRepeatingWaveformsWithDistinctRhythms() {
        val patterns = ChimeVibration.entries.filter { it != ChimeVibration.OFF }
        assertEquals(4, patterns.size)
        assertEquals(4, patterns.map { it.timings }.distinct().size)
        patterns.forEach {
            assertEquals(it.timings.size, it.amplitudes.size)
            assertEquals(0L, it.timings.first())
            assertEquals(0, it.amplitudes.first())
            assertTrue(it.timings.all { time -> time >= 0 })
            assertTrue(it.amplitudes.all { amplitude -> amplitude in 0..255 })
            assertTrue(it.durationMs in 1..2000)
            assertTrue(it.amplitudes.any { amplitude -> amplitude > 0 })
        }
    }
}

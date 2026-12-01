package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class ChimeIntervalsTest {
    @Test fun fiveMinutesUsesQuarterMinuteSteps() {
        assertEquals(listOf(0)+(15..285 step 15),chimeIntervals(5))
        assertEquals(60,defaultChime(5))
    }
    @Test fun tenMinutesUsesHalfMinuteSteps() {
        assertEquals(listOf(0)+(30..570 step 30),chimeIntervals(10))
        assertEquals(120,defaultChime(10))
    }
    @Test fun allDurationsHaveSortedRoundedChoicesWithinPercentageBounds() {
        for(minutes in 1..180) {
            val choices=chimeIntervals(minutes)
            assertEquals(0,choices.first())
            assertTrue(choices.zipWithNext().all { (a,b) -> a<b })
            assertTrue(choices.size in 10..40)
            assertTrue(choices.drop(1).all {it*100>=minutes*60 && it*100<=minutes*60*99})
            assertTrue(defaultChime(minutes) in choices.drop(1))
        }
    }
    @Test fun snappingRetainsOffAndFitsChangedDuration() {
        assertEquals(0,snapChime(0,5))
        assertEquals(0,snapChime(Int.MIN_VALUE,5))
        assertEquals(15,snapChime(1,5))
        assertEquals(75,snapChime(77,5))
        assertEquals(285,snapChime(Int.MAX_VALUE,5))
        assertEquals(30,snapChime(15,10))
    }
    @Test fun labelsIncludeSecondsWithoutMinuteTruncation() {
        assertEquals("Off",chimeLabel(0))
        assertEquals("15s",chimeLabel(15))
        assertEquals("1m",chimeLabel(60))
        assertEquals("1m 15s",chimeLabel(75))
        assertEquals("170m",chimeLabel(10_200))
    }
    @Test fun changingDurationFitsCustomValuesAndScalesSuggestedDefault() {
        assertEquals(60,resizeChime(120,10,5))
        assertEquals(120,resizeChime(60,5,10))
        assertEquals(75,resizeChime(75,5,5))
        assertEquals(60,resizeChime(75,5,10))
        assertEquals(285,resizeChime(570,10,5))
        assertEquals(0,resizeChime(0,10,5))
    }
}

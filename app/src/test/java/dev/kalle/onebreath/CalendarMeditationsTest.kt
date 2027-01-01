package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class CalendarMeditationsTest {
    private val item = CalendarMeditation("session", "Meditation: Breath", 100, 200)

    @Test fun halfOpenBoundsIncludeCrossingSessionsAndExcludeTouchingEdges() {
        assertTrue(item.overlaps(50, 101))
        assertTrue(item.overlaps(150, 151))
        assertTrue(item.overlaps(100, 200))
        assertTrue(item.overlaps(199, 300))
        assertFalse(item.overlaps(0, 100))
        assertFalse(item.overlaps(200, 300))
        assertFalse(item.overlaps(150, 150))
        assertFalse(item.overlaps(180, 110))
    }

    @Test fun onlyValidCalendarRowsRoundTripWithStableIdentity() {
        val key = CALENDAR_PREFIX + item.id
        assertEquals(item, CalendarMeditation.decode(key, item.encode()))
        assertNull(CalendarMeditation.decode("history:2026-12-17", item.encode()))
        assertNull(CalendarMeditation.decode(CALENDAR_PREFIX, item.encode()))
        assertNull(CalendarMeditation.decode(key, "100:90:invalid"))
        assertNull(CalendarMeditation.decode(key, "nan:200:invalid"))
        assertNull(CalendarMeditation.decode(key, false))
    }

    @Test fun timerRetainsRealStartAcrossPauseAndDelayedCompletion() {
        val timer = TimerSession(durationMs = 1000).start(500).pause(700).start(5_000)
        val end = timer.deadlineMs
        val row = requireNotNull(timer.calendarCompletion(100_000, end))
        assertEquals(94_700L, row.startMs)
        assertEquals(100_000L, row.endMs)
        assertEquals("Meditation", row.title)
        assertNotEquals(row.id, timer.calendarCompletion(100_000, end)?.id)
        assertNull(timer.pause(5_100).calendarCompletion(100_000, end))
        assertNull(timer.tick(end).session.calendarCompletion(100_000, end))
    }

    @Test fun guidedStartExcludesPreparationAndNeverGuessesLegacyStart() {
        val waiting = TimerSession(durationMs = 1000, guidedAudioId = GuidedMeditations.vision.id)
            .start(20).copy(waitingForAudio = true)
        assertNull(waiting.calendarCompletion(10_000, 2_500))
        val playing = waiting.start(1_500)
        val row = requireNotNull(playing.calendarCompletion(10_000, 2_500))
        assertEquals(9_000L, row.startMs)
        assertTrue(row.title.startsWith("Meditation · "))
        assertNull(playing.copy(startedElapsedMs = -1).calendarCompletion(10_000, 2_500))
        assertNull(playing.calendarCompletion(10_000, 1_500))
    }

    @Test fun rejectsUnrecognizedSigner() {
        assertFalse(matchesCalendarSigner(byteArrayOf(1, 2, 3)))
    }
}

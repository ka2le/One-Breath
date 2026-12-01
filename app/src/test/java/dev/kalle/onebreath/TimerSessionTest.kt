package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class TimerSessionTest {
    @Test fun subMinuteIntervalsRespectPauseAndCompletionPriority() {
        val session=TimerSession(durationMs=300_000,intervalMs=15_000).start(1000)
        assertFalse(session.tick(15_999).chime)
        val first=session.tick(16_000)
        assertTrue(first.chime)
        assertFalse(first.session.tick(16_250).chime)
        val paused=first.session.pause(20_000)
        val resumed=paused.start(100_000)
        assertFalse(resumed.tick(110_999).chime)
        assertTrue(resumed.tick(111_000).chime)
        val completion=resumed.tick(resumed.deadlineMs)
        assertTrue(completion.finished)
        assertFalse(completion.chime)
    }
    @Test fun deadlineUsesElapsedTime() {
        val session=TimerSession(durationMs=600_000).start(20_000)
        assertEquals(620_000,session.deadlineMs)
        assertEquals(590_000,session.tick(30_000).session.remainingMs)
    }
    @Test fun pauseDoesNotConsumeTimeAndResumeKeepsRemainder() {
        val paused=TimerSession(durationMs=600_000).start(10_000).pause(100_000)
        assertEquals(TimerStatus.PAUSED,paused.status)
        assertEquals(510_000,paused.tick(9_000_000).session.remainingMs)
        assertEquals(510_000,paused.start(9_000_000).tick(9_000_000).session.remainingMs)
    }
    @Test fun chimeAtBoundaryOnlyOnce() {
        val original=TimerSession(durationMs=600_000,intervalMs=60_000).start(1_000)
        assertFalse(original.tick(60_999).chime)
        val boundary=original.tick(61_000)
        assertTrue(boundary.chime)
        assertFalse(boundary.session.tick(61_250).chime)
    }
    @Test fun delayedTickDoesNotReplayMissedBells() {
        val tick=TimerSession(durationMs=600_000,intervalMs=60_000).start(0).tick(250_000)
        assertTrue(tick.chime)
        assertEquals(4,tick.session.lastChime)
        assertFalse(tick.session.tick(250_500).chime)
    }
    @Test fun completionReplacesIntervalChime() {
        val tick=TimerSession(durationMs=120_000,intervalMs=60_000).start(0).tick(120_000)
        assertTrue(tick.finished)
        assertFalse(tick.chime)
        assertEquals(TimerStatus.FINISHED,tick.session.status)
        assertEquals(0,tick.session.remainingMs)
        assertFalse(tick.session.tick(130_000).finished)
    }
    @Test fun pauseAtDeadlineFinishes() {
        assertEquals(TimerStatus.FINISHED,TimerSession(durationMs=10_000).start(0).pause(10_000).status)
    }
    @Test fun pausedIntervalIsBasedOnMeditationTime() {
        val paused=TimerSession(durationMs=600_000,intervalMs=60_000).start(0).pause(30_000)
        val resumed=paused.start(100_000)
        assertFalse(resumed.tick(129_999).chime)
        assertTrue(resumed.tick(130_000).chime)
    }
    @Test fun disabledAndLongIntervalsDoNotChime() {
        assertFalse(TimerSession(durationMs=600_000).start(0).tick(300_000).chime)
        assertFalse(TimerSession(durationMs=60_000,intervalMs=120_000).start(0).tick(50_000).chime)
    }
    @Test fun expiredRestoredDeadlineFinishesOnce() {
        val restored=TimerSession(durationMs=60_000,deadlineMs=70_000,status=TimerStatus.RUNNING)
        assertTrue(restored.tick(200_000).finished)
        assertEquals(0,restored.tick(200_000).session.remainingMs)
    }
    @Test fun displayedSecondsRoundUpAndNeverNegative() {
        assertEquals("1:00",timeLabel(60_000))
        assertEquals("1:00",timeLabel(59_001))
        assertEquals("0:01",timeLabel(1))
        assertEquals("0:00",timeLabel(-5))
    }
}

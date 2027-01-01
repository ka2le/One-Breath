package dev.kalle.onebreath

import org.junit.Assert.*
import org.junit.Test

class TimerSessionTest {
    @Test fun returningToTheOpeningConfigurationRestoresOnlyThatPausedPractice() {
        for (recording in listOf(GuidedMeditations.glenBreath, GuidedMeditations.first)) {
            val setup = guidedConfiguration(recording).normalized()
            val plan = GuidedPlan.choose(setup)!!
            val duration = GuidedPlan.resolve(plan).durationMs
            val paused = TimerSession(durationMs = duration, remainingMs = duration - 2400,
                status = TimerStatus.PAUSED, guidedAudioId = recording.id, guidedMixPlan = plan, startedElapsedMs = 101)
            val origin = PausedEdit(setup, paused, "saved")
            val cut = setup.copy(guidanceSections = 5).normalized()
            val ready = paused.reconfigured(cut)!!
            assertFalse(origin.matches(cut, ready))
            assertFalse(origin.matches(setup.copy(guidedPauseSeconds = 0), ready))
            assertFalse(origin.matches(setup, ready.start(2000)))
            assertTrue(origin.matches(cut.copy(guidanceSections = 9).normalized(), ready))
            assertEquals(plan, origin.session.guidedMixPlan)
            assertEquals(duration - 2400, origin.session.remainingMs)
        }
    }

    @Test fun interruptedResumeKeepsTheLastHeardPositionUntilSeekCompletes() {
        val paused = TimerSession(durationMs = 600_000, remainingMs = 360_000, status = TimerStatus.PAUSED,
            guidedAudioId = GuidedMeditations.glenBreath.id, guidedMixPlan = "saved-plan")
        val seeking = paused.start(1_000).copy(waitingForAudio = true)
        val interrupted = seeking.interrupted(1_500, mediaPositionMs = 0)
        assertEquals(paused, interrupted)
        assertEquals(paused, interrupted.interrupted(2_000, mediaPositionMs = 241_000))
        assertEquals(359_000L, seeking.start(2_000).interrupted(3_000, mediaPositionMs = 241_000).remainingMs)
    }

    @Test fun pausedEditsReplaceCheckpointWithoutStartingOrCompleting() {
        val original=TimerSession(durationMs=600_000,remainingMs=600_000,status=TimerStatus.PAUSED,
            guidedAudioId=GuidedMeditations.bodyScan.id,guidedMixPlan="old-plan",lastChime=3,waitingForAudio=true)
        val edited=original.reconfigured(guidedConfiguration(GuidedMeditations.bodyScan).copy(guidedPauseSeconds=10))!!
        assertTrue(original.configurationEditable)
        assertEquals(TimerStatus.IDLE,edited.status)
        assertEquals(edited.durationMs,edited.remainingMs)
        assertTrue(edited.durationMs<600_000)
        assertNull(edited.guidedMixPlan)
        assertFalse(edited.waitingForAudio)
        assertEquals(0L,edited.deadlineMs)
        assertEquals(0L,edited.lastChime)
        assertEquals(TimerStatus.PAUSED,original.status)
        assertEquals("old-plan",original.guidedMixPlan)
        assertFalse(edited.tick(Long.MAX_VALUE).finished)
    }
    @Test fun pausedPresetSwitchCanChangeBetweenGuidesAndTimerButRunningIsProtected() {
        val paused=TimerSession(remainingMs=300_000,status=TimerStatus.PAUSED,guidedAudioId=GuidedMeditations.bodyScan.id)
        val timer=paused.reconfigured(initialTimerConfiguration())!!
        assertNull(timer.guidedAudioId)
        assertEquals(600_000L,timer.durationMs)
        val breath=paused.reconfigured(guidedConfiguration())!!
        assertEquals(GuidedMeditations.defaultBreath.id,breath.guidedAudioId)
        assertEquals(TimerStatus.IDLE,breath.status)
        val running=paused.start(1000)
        assertFalse(running.configurationEditable)
        assertNull(running.reconfigured(guidedConfiguration()))
        assertEquals(300_000L,running.remainingMs)
    }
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

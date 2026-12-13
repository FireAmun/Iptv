package com.fireamun.iptv.core.model

import com.fireamun.iptv.core.model.StallWatch.Stall
import org.junit.Assert.*
import org.junit.Test

class PlaybackCueTest {
    @Test fun httpAnswersNameTheirProblem() {
        assertEquals(PlaybackProblem.REFUSED, PlaybackProblem.ofHttpStatus(401))
        assertEquals(PlaybackProblem.REFUSED, PlaybackProblem.ofHttpStatus(403))
        assertEquals(PlaybackProblem.NOT_FOUND, PlaybackProblem.ofHttpStatus(404))
        assertEquals(PlaybackProblem.NOT_FOUND, PlaybackProblem.ofHttpStatus(410))
        assertEquals(PlaybackProblem.SERVER_ERROR, PlaybackProblem.ofHttpStatus(503))
        assertEquals(PlaybackProblem.UNKNOWN, PlaybackProblem.ofHttpStatus(200))
        assertEquals(PlaybackProblem.UNKNOWN, PlaybackProblem.ofHttpStatus(416))
        assertTrue(PlaybackProblem.UNREACHABLE.passing)
        assertFalse("A refusal is not tried again by itself", PlaybackProblem.REFUSED.passing)
        assertFalse(PlaybackProblem.NOT_FOUND.passing)
    }

    @Test fun waitingTurnsSlowAfterTenSeconds() {
        val watch = StallWatch()
        assertEquals(Stall.WAITING, watch.sample(0, waiting = true, playing = false, positionMs = 0))
        assertEquals(Stall.WAITING, watch.sample(9_999, waiting = true, playing = false, positionMs = 0))
        assertEquals(Stall.SLOW, watch.sample(10_000, waiting = true, playing = false, positionMs = 0))
        assertEquals(Stall.NONE, watch.sample(11_000, waiting = false, playing = true, positionMs = 1))
        assertEquals("A new wait counts from its own start", Stall.WAITING, watch.sample(12_000, waiting = true, playing = false, positionMs = 1))
    }

    @Test fun aPictureThatStopsMovingWhilePlayingIsWaiting() {
        val watch = StallWatch()
        assertEquals(Stall.NONE, watch.sample(0, waiting = false, playing = true, positionMs = 100))
        assertEquals(Stall.NONE, watch.sample(1_000, waiting = false, playing = true, positionMs = 1_100))
        assertEquals(Stall.NONE, watch.sample(4_999, waiting = false, playing = true, positionMs = 1_100))
        assertEquals(Stall.WAITING, watch.sample(5_000, waiting = false, playing = true, positionMs = 1_100))
        assertEquals("Counted from when it stopped moving", Stall.SLOW, watch.sample(11_000, waiting = false, playing = true, positionMs = 1_100))
        assertEquals(Stall.NONE, watch.sample(11_500, waiting = false, playing = true, positionMs = 1_600))
        assertEquals("Paused is not stuck", Stall.NONE, watch.sample(30_000, waiting = false, playing = false, positionMs = 1_600))
    }

    @Test fun reconnectsThreeTimesThenStopsUntilItPlaysSteadily() {
        val plan = ReconnectPlan(listOf(2_000, 5_000, 10_000), steadyMs = 30_000)
        assertEquals(2_000L, plan.next()); assertEquals(1, plan.attempt)
        assertEquals(5_000L, plan.next())
        plan.playing(0, true); plan.playing(29_999, true)
        assertEquals("Not yet steady", 10_000L, plan.next())
        assertNull(plan.next())
        plan.playing(40_000, true); plan.playing(70_000, true)
        assertEquals("Steady playing starts the count again", 2_000L, plan.next())
        assertEquals(3, plan.attempts)
    }

    @Test fun cuesSayWhetherTheyWaitOrOfferRetry() {
        assertTrue(PlaybackCue.Opening.waiting); assertFalse(PlaybackCue.Opening.offersRetry)
        assertTrue(PlaybackCue.Slow.waiting); assertTrue(PlaybackCue.Slow.offersRetry)
        assertTrue(PlaybackCue.Reconnecting(1, 3).waiting)
        assertFalse(PlaybackCue.Failed(PlaybackProblem.UNKNOWN).waiting); assertTrue(PlaybackCue.Failed(PlaybackProblem.UNKNOWN).offersRetry)
    }
}

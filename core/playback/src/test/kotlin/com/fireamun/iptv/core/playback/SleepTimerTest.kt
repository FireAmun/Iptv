package com.fireamun.iptv.core.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerTest {
    @Test fun endsOnceAfterTheChosenTimeAndShowsWholeMinutesLeft() = runTest {
        val timer = SleepTimer(backgroundScope, testScheduler::currentTime)
        var ended = 0
        backgroundScope.launch { timer.expired.collect { ended++ } }
        runCurrent()
        assertNull(timer.minutesLeft())
        timer.start(15)
        assertEquals(15, timer.minutesLeft())
        advanceTimeBy(60_001)
        assertEquals("A part minute counts as a whole one", 14, timer.minutesLeft())
        advanceTimeBy(14 * 60_000L - 2)
        runCurrent()
        assertEquals(0, ended)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, ended)
        assertNull(timer.endsAt.value)
        advanceTimeBy(60 * 60_000L)
        assertEquals("It does not repeat", 1, ended)
    }

    @Test fun aNewChoiceReplacesTheOldOneAndOffStopsIt() = runTest {
        val timer = SleepTimer(backgroundScope, testScheduler::currentTime)
        var ended = 0
        backgroundScope.launch { timer.expired.collect { ended++ } }
        runCurrent()
        timer.start(15)
        advanceTimeBy(10 * 60_000L)
        timer.start(30)
        advanceTimeBy(20 * 60_000L)
        runCurrent()
        assertEquals("The first choice no longer ends playback", 0, ended)
        assertEquals(10, timer.minutesLeft())
        timer.cancel()
        assertNull(timer.endsAt.value)
        advanceTimeBy(60 * 60_000L)
        runCurrent()
        assertEquals(0, ended)
        assertEquals(listOf(15, 30, 45, 60, 90, 120), SleepTimer.CHOICES)
    }
}

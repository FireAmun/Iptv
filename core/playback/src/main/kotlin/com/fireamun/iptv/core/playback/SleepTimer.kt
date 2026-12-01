package com.fireamun.iptv.core.playback

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Stops playback after a chosen time. There is one per app, so it keeps counting when the channel or episode
 * changes; the library screen closes the player when it ends and turns it off when the player is closed.
 */
class SleepTimer(private val scope: CoroutineScope, private val now: () -> Long) {
    private var job: Job? = null
    private val mutableEndsAt = MutableStateFlow<Long?>(null)
    /** When playback stops, on the [now] clock; null while the timer is off. */
    val endsAt: StateFlow<Long?> = mutableEndsAt
    private val mutableExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits once each time the chosen time runs out. */
    val expired: SharedFlow<Unit> = mutableExpired

    fun start(minutes: Int) = startMillis(minutes * 60_000L)

    /** Also used by tests to run a short timer. */
    fun startMillis(duration: Long) {
        require(duration > 0)
        job?.cancel()
        val end = now() + duration
        mutableEndsAt.value = end
        job = scope.launch {
            delay(duration)
            if (mutableEndsAt.value == end) {
                mutableEndsAt.value = null
                mutableExpired.emit(Unit)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        mutableEndsAt.value = null
    }

    /** Whole minutes left, rounded up, or null while off. */
    fun minutesLeft(at: Long = now()): Int? = endsAt.value?.let { end -> ((end - at).coerceAtLeast(0) + 59_999) / 60_000 }?.toInt()

    companion object {
        val CHOICES = listOf(15, 30, 45, 60, 90, 120)
        val instance: SleepTimer by lazy { SleepTimer(MainScope(), SystemClock::elapsedRealtime) }
    }
}

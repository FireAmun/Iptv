package com.fireamun.iptv.core.model

/** Why a stream would not start or stopped, as far as the player can tell. */
enum class PlaybackProblem {
    /** The device has no network at all. */
    NO_INTERNET,
    /** The server did not answer in time, or could not be reached. */
    UNREACHABLE,
    /** The server answered but refused this stream: often an ended subscription or too many devices at once. */
    REFUSED,
    /** The server no longer has this channel or video. */
    NOT_FOUND,
    /** The server failed (a 5xx answer). */
    SERVER_ERROR,
    /** The stream arrived but its format or codec cannot be played here. */
    UNSUPPORTED,
    UNKNOWN;

    /** Whether trying again by itself in a moment may help: a dropped connection or a busy server, not a refusal. */
    val passing: Boolean get() = this == NO_INTERNET || this == UNREACHABLE || this == SERVER_ERROR

    companion object {
        /** The problem an HTTP answer [code] shows, or UNKNOWN for an answer that is not an error. */
        fun ofHttpStatus(code: Int): PlaybackProblem = when (code) {
            401, 403, 407, 429, 451, 458 -> REFUSED
            404, 410 -> NOT_FOUND
            in 500..599 -> SERVER_ERROR
            else -> UNKNOWN
        }
    }
}

/** What the player says over the picture while it waits or after it stopped; null while the picture just plays. */
sealed interface PlaybackCue {
    /** The stream is starting. */
    data object Opening : PlaybackCue
    /** Playback waits for more of the stream. */
    data object Loading : PlaybackCue
    /** Opening or loading has taken longer than it should; Try again is offered. */
    data object Slow : PlaybackCue
    /** A live stream dropped and is being opened again by itself: try [attempt] of [of]. */
    data class Reconnecting(val attempt: Int, val of: Int) : PlaybackCue
    /** Playback stopped for [problem]; Try again is offered. */
    data class Failed(val problem: PlaybackProblem) : PlaybackCue

    val offersRetry: Boolean get() = this == Slow || this is Failed
    val waiting: Boolean get() = this == Opening || this == Loading || this == Slow || this is Reconnecting
}

/**
 * Notices a stream that waits too long or stops moving. Each [sample] tells it whether the player is waiting for data
 * (opening or buffering while it should play), whether it plays, and where it is. A picture whose position does not move
 * for [stuckAfterMs] while it should play counts as waiting too, since some streams freeze without saying so.
 */
class StallWatch(private val slowAfterMs: Long = 10_000, private val stuckAfterMs: Long = 4_000) {
    enum class Stall { NONE, WAITING, SLOW }

    private var waitingSince: Long? = null
    private var position = Long.MIN_VALUE
    private var movedAt = 0L

    fun sample(nowMs: Long, waiting: Boolean, playing: Boolean, positionMs: Long): Stall {
        if (positionMs != position) { position = positionMs; movedAt = nowMs }
        val stuck = playing && nowMs - movedAt >= stuckAfterMs
        if (!waiting && !stuck) { waitingSince = null; return Stall.NONE }
        val since = waitingSince ?: (if (stuck) movedAt else nowMs).also { waitingSince = it }
        return if (nowMs - since >= slowAfterMs) Stall.SLOW else Stall.WAITING
    }

    /** Forgets the wait, as when the user pauses or the stream starts again. */
    fun reset() { waitingSince = null; position = Long.MIN_VALUE }
}

/**
 * How a dropped stream is opened again by itself: after each of [delaysMs] in turn, then no more. After [steadyMs] of
 * playing without trouble, the count starts again, so a long evening of short drops is still recovered.
 */
class ReconnectPlan(private val delaysMs: List<Long> = listOf(2_000, 5_000, 10_000), private val steadyMs: Long = 30_000) {
    private var used = 0
    private var playingSince: Long? = null

    val attempts: Int get() = delaysMs.size
    /** The try about to be made, from 1, or 0 before any. */
    val attempt: Int get() = used

    /** The wait before the next try, or null when every try is used. */
    fun next(): Long? = delaysMs.getOrNull(used)?.also { used++; playingSince = null }

    /** Starts the count again, as when the user tries again. */
    fun reset() { used = 0; playingSince = null }

    /** Tells the plan whether the stream plays at [nowMs]. */
    fun playing(nowMs: Long, playing: Boolean) {
        if (!playing) { playingSince = null; return }
        val since = playingSince ?: nowMs.also { playingSince = it }
        if (nowMs - since >= steadyMs) used = 0
    }
}

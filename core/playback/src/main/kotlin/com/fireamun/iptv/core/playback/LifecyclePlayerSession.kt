package com.fireamun.iptv.core.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.PlaybackCheckpoint
import com.fireamun.iptv.core.model.PlaybackCue
import com.fireamun.iptv.core.model.PlaybackProblem
import com.fireamun.iptv.core.model.ReconnectPlan
import com.fireamun.iptv.core.model.StallWatch
import com.fireamun.iptv.core.model.PlaybackRequest
import com.fireamun.iptv.core.model.PlaybackStart
import com.fireamun.iptv.core.model.PlaybackStatus
import com.fireamun.iptv.core.model.isBookmarkEligible
import com.fireamun.iptv.core.model.resumeOffset

/** Long enough for the library to be drawn and the decoder to stop first. */
private const val LEAVING_MS = 400L

@OptIn(UnstableApi::class)
internal class LifecyclePlayerSession(
    private val context: Context,
    private val request: PlaybackRequest,
    private val startInstance: () -> PlaybackStart?,
    private val onCheckpoint: (String, PlaybackCheckpoint) -> Unit,
    private val onStatus: (PlaybackStatus) -> Unit,
    private val onDisposed: () -> Unit,
    private val onPlayerChanged: (Player?) -> Unit,
    private val onPresentation: (PlaybackPresentation) -> Unit = {},
    private val onCommands: (PlaybackCommands?) -> Unit = {},
    /** What the card over the picture says: opening, loading, slow, reconnecting or why it stopped; null while it plays. */
    private val onCue: (PlaybackCue?) -> Unit = {},
) : DefaultLifecycleObserver {
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var listener: Player.Listener? = null
    private var view: PlayerView? = null
    private var instanceId: String? = null
    private var prepared = false
    private var checkedTimeline = false
    private var lastEligibleCheckpoint: PlaybackCheckpoint? = null
    // In-memory preferences belong to this request only, never the next programme.
    private var trackParameters: TrackSelectionParameters? = null
    // Pause intent survives a real STOP/START of the same request, like the track choices above.
    private var playbackIntent = true
    private var controlsVisible = true
    private var closed = false
    private val stall = StallWatch()
    // A live stream that drops, or any stream that had started, is opened again by itself a few times.
    private val reconnects = ReconnectPlan()
    private var reconnecting: PlaybackCue.Reconnecting? = null
    private var failure: PlaybackProblem? = null
    private var shownCue: PlaybackCue? = null
    private val watch = object : Runnable {
        override fun run() {
            val active = player ?: return
            if (closed) return
            updateCue(active)
            handler.postDelayed(this, 1_000)
        }
    }
    private val poll = object : Runnable {
        override fun run() {
            val active = player ?: return
            if (closed || !active.isPlaying) return
            checkpoint(active)
            handler.postDelayed(this, 5_000)
        }
    }

    fun attach(target: PlayerView) {
        if (closed || view === target) return
        view?.player = null
        view = target
        target.player = player
        showControls(target)
    }

    /** Picture-in-picture hides the native controller; the same view and player stay attached. */
    fun setControlsVisible(visible: Boolean) {
        if (controlsVisible == visible) return
        controlsVisible = visible
        view?.let(::showControls)
    }

    private fun showControls(target: PlayerView) {
        target.useController = controlsVisible
        if (controlsVisible) { target.showController(); target.requestFocus() } else target.hideController()
    }

    private fun updateCue(active: ExoPlayer) {
        if (closed || player !== active) return
        val now = SystemClock.elapsedRealtime()
        reconnects.playing(now, active.isPlaying)
        // Waiting only counts while it should play: a paused stream that fills its buffer is not a problem.
        val waiting = active.playWhenReady && active.playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_IDLE)
        val cue = failure?.let { PlaybackCue.Failed(it) } ?: reconnecting ?: when (stall.sample(now, waiting, active.isPlaying, active.currentPosition)) {
            StallWatch.Stall.NONE -> null
            StallWatch.Stall.WAITING -> if (prepared) PlaybackCue.Loading else PlaybackCue.Opening
            StallWatch.Stall.SLOW -> PlaybackCue.Slow
        }
        if (cue != shownCue) { shownCue = cue; onCue(cue) }
    }

    /** Whether the device has a network that reaches the internet; true when that cannot be read. */
    private fun online(): Boolean = runCatching {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return true
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    private fun present(active: ExoPlayer) {
        if (closed || player !== active) return
        val size = active.videoSize
        val ratio = if (size.width > 0 && size.height > 0)
            (size.width * size.pixelWidthHeightRatio / size.height).takeIf { it.isFinite() && it > 0 } ?: (16f / 9f)
        else 16f / 9f
        val available = active.playerError == null && active.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO) &&
            active.playbackState in setOf(Player.STATE_READY, Player.STATE_BUFFERING)
        onPresentation(PlaybackPresentation(available,
            active.playWhenReady && active.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            active.isPlaying, ratio))
    }

    override fun onStart(owner: LifecycleOwner) {
        if (closed || player != null) return
        val start = startInstance() ?: return
        instanceId = start.instanceId
        prepared = false
        checkedTimeline = false
        lastEligibleCheckpoint = null
        failure = null
        reconnecting = null
        stall.reset()
        // Nested network exceptions may contain credentials; never enable provider logs.
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
        val sources = DefaultMediaSourceFactory(PlaybackDataSourceFactory(allowCleartext = request.address.isCleartext))
        val renderers = DefaultRenderersFactory(context).setMediaCodecSelector(playbackCodecSelector())
        val active = ExoPlayer.Builder(context, renderers).setMediaSourceFactory(sources)
            .setSeekBackIncrementMs(30_000).setSeekForwardIncrementMs(30_000).build()
        // The same video coming back keeps its own choices; a new one starts from the remembered languages.
        active.trackSelectionParameters = trackParameters ?: PlayerPreferences.get(context).choices.value.applyTo(active.trackSelectionParameters)
        player = active
        onPlayerChanged(active)
        onCommands(PlaybackCommands(
            { if (!closed && player === active) active.play() },
            { if (!closed && player === active) active.pause() },
            { close(leaving = true) },
        ))
        active.setAudioAttributes(AudioAttributes.DEFAULT, true)
        active.setHandleAudioBecomingNoisy(true)
        val observer = object : Player.Listener {
            private fun current() = !closed && player === active
            override fun onEvents(player: Player, events: Player.Events) { if (current()) present(active) }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!current()) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> onStatus(PlaybackStatus.BUFFERING)
                    Player.STATE_READY -> {
                        prepared = true
                        reconnecting = null
                        if (!checkedTimeline && request.kind in setOf(ContentKind.MOVIE, ContentKind.EPISODE)) {
                            checkedTimeline = true
                            if (!isBookmarkEligible(request.kind, true, active.isCurrentMediaItemSeekable,
                                    active.isCurrentMediaItemDynamic, active.isCurrentMediaItemLive)) {
                                active.seekToDefaultPosition()
                            } else if (active.duration > 0 && active.contentPosition >= active.duration) {
                                active.seekTo(resumeOffset(active.contentPosition, active.duration))
                            }
                        }
                        onStatus(if (active.isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED)
                    }
                    Player.STATE_ENDED -> {
                        checkpoint(active, ended = true)
                        onStatus(PlaybackStatus.ENDED)
                    }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!current()) return
                handler.removeCallbacks(poll)
                if (isPlaying) handler.postDelayed(poll, 5_000) else checkpoint(active)
                if (active.playbackState == Player.STATE_READY) onStatus(if (isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED)
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (current() && reason == Player.DISCONTINUITY_REASON_SEEK) checkpoint(active, ended = false)
            }
            override fun onPlayerError(error: PlaybackException) {
                if (!current()) return
                // A live stream that fell behind what the server keeps carries on from the live edge.
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { active.seekToDefaultPosition(); active.prepare(); return }
                val http = generateSequence(error.cause) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
                val problem = playbackProblem(error.errorCode, http?.responseCode, online())
                val live = request.kind == ContentKind.LIVE || request.kind == ContentKind.UNKNOWN || active.isCurrentMediaItemLive
                if (problem.passing && (live || prepared)) reconnects.next()?.let { wait ->
                    checkpoint(active)
                    reconnecting = PlaybackCue.Reconnecting(reconnects.attempt, reconnects.attempts)
                    updateCue(active)
                    handler.postDelayed({ if (current()) { stall.reset(); active.prepare() } }, wait)
                    return
                }
                reconnecting = null
                failure = problem
                updateCue(active)
                val latest = checkpoint(active)
                if (latest?.eligible != true) {
                    lastEligibleCheckpoint?.let { saved -> instanceId?.let { onCheckpoint(it, saved) } }
                }
                onStatus(PlaybackStatus.FAILED)
            }
        }
        listener = observer
        active.addListener(observer)
        onStatus(PlaybackStatus.PREPARING)
        handler.removeCallbacks(watch)
        handler.post(watch)
        view?.let { it.player = active; showControls(it) }
        val item = MediaItem.fromUri(request.address.reveal())
        if (request.kind in setOf(ContentKind.MOVIE, ContentKind.EPISODE))
            active.setMediaItem(item, resumeOffset(start.positionMs, null))
        else active.setMediaItem(item)
        active.prepare()
        active.playWhenReady = playbackIntent
    }

    override fun onStop(owner: LifecycleOwner) { release() }
    override fun onDestroy(owner: LifecycleOwner) { close() }

    private fun checkpoint(active: ExoPlayer, ended: Boolean = active.playbackState == Player.STATE_ENDED): PlaybackCheckpoint? {
        if (closed || player !== active) return null
        val id = instanceId ?: return null
        val position = active.contentPosition
        val duration = active.duration.takeIf { it > 0 }
        val value = PlaybackCheckpoint(position, duration, ended,
            isBookmarkEligible(request.kind, prepared, active.isCurrentMediaItemSeekable,
                active.isCurrentMediaItemDynamic, active.isCurrentMediaItemLive))
        if (value.eligible && value.positionMs >= 0) lastEligibleCheckpoint = value
        onCheckpoint(id, value)
        return value
    }

    /** [leaving] goes back to the library: the decoder stops in the background and the rest waits until the library is drawn. */
    private fun release(leaving: Boolean = false) {
        handler.removeCallbacks(poll)
        handler.removeCallbacks(watch)
        val old = player ?: return
        checkpoint(old, old.playbackState == Player.STATE_ENDED)
        trackParameters = old.trackSelectionParameters
        playbackIntent = old.playWhenReady
        player = null
        onPlayerChanged(null)
        onPresentation(PlaybackPresentation())
        onCommands(null)
        shownCue = null
        onCue(null)
        listener?.let(old::removeListener)
        listener = null
        instanceId = null
        prepared = false
        lastEligibleCheckpoint = null
        val target = view
        if (leaving) {
            old.stop()
            handler.postDelayed({ if (target?.player === old) target.player = null; old.release() }, LEAVING_MS)
        } else {
            // The next video may need the only decoder, so this one is given back before anything else happens.
            target?.player = null
            old.release()
        }
    }

    fun close(leaving: Boolean = false) {
        if (closed) return
        release(leaving)
        closed = true
        view = null
        onDisposed()
    }
}

/**
 * Why playback stopped, from Media3's [errorCode], the HTTP answer [httpStatus] when the server sent one, and whether
 * the device is [online].
 */
internal fun playbackProblem(errorCode: Int, httpStatus: Int?, online: Boolean): PlaybackProblem = when {
    !online -> PlaybackProblem.NO_INTERNET
    httpStatus != null && PlaybackProblem.ofHttpStatus(httpStatus) != PlaybackProblem.UNKNOWN -> PlaybackProblem.ofHttpStatus(httpStatus)
    errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
        errorCode == PlaybackException.ERROR_CODE_TIMEOUT -> PlaybackProblem.UNREACHABLE
    errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> PlaybackProblem.NOT_FOUND
    errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> PlaybackProblem.SERVER_ERROR
    errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE || errorCode in 3000..3999 || errorCode in 4000..4999 -> PlaybackProblem.UNSUPPORTED
    else -> PlaybackProblem.UNKNOWN
}

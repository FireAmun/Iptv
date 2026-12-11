package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.model.ContentKind
import com.sun.jna.Native
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.Canvas
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseMotionAdapter
import java.util.Locale

/**
 * Where the player starts the entry it is given, and where it tells the window how far playback got: every few
 * seconds while a video that can seek plays, when it pauses, when it ends and when the player closes. Streams that
 * cannot seek or have no length (live channels) are never reported. [onEnded] runs once when a video that played
 * reaches its end, whatever kind it is.
 */
class PlaybackHooks(
    val startAtMs: Long = 0,
    val onEnded: () -> Unit = {},
    val onProgress: (positionMs: Long, lengthMs: Long, ended: Boolean) -> Unit = { _, _, _ -> },
)

/** Without a window's own (a player on its own, in a test), playback starts at the beginning and reports nowhere. */
val LocalPlayback = compositionLocalOf { PlaybackHooks() }

/** No pointer, for a video that plays in full screen. */
private val blankCursor: java.awt.Cursor by lazy {
    java.awt.Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "none")
}

/** Where playback was last seen, for the report when the player closes. */
private class LastSeen { var positionMs = -1L; var lengthMs = 0L; var ended = false; var finished = false }

/**
 * Plays [entry] with libVLC in a native video area, with its state, Pause/Play, seeking (when the stream allows it),
 * audio and subtitle tracks, volume and full screen in a bar under it (over it in full screen). Double-clicking the video also toggles full screen, and
 * the window's keyboard shortcuts work it while it shows.
 */
@Composable
fun PlayerPane(entry: PlaylistEntry, modifier: Modifier = Modifier, fullScreen: Boolean = false, onFullScreen: (Boolean) -> Unit = {}) {
    val status = VlcRuntime.status
    if (status is VlcRuntime.Status.Missing) {
        PlayerMessage(modifier, Words.vlcReinstall(status.reason()))
        return
    }
    val address = entry.address
    if (address == null) {
        PlayerMessage(modifier, Words.cannotPlay(entry.channel.title.orEmpty()))
        return
    }
    val setup = LocalPlayerSetup.current
    // Each start has its own hooks: new hooks start playback again (Continue or Start over), and a report never lands
    // on the next entry.
    val hooks = LocalPlayback.current
    val choices = setup.settings.choices
    val toggleFullScreen by rememberUpdatedState { onFullScreen(!fullScreen) }
    // The video area's size in pixels, for Fill and Stretch.
    var area by remember { mutableStateOf(0 to 0) }
    // Whether the full-screen controls show, and a count that goes up as the mouse moves over the video.
    var controlsShown by remember { mutableStateOf(true) }
    var moves by remember { mutableIntStateOf(0) }
    // The video goes into a heavyweight AWT canvas; libVLC draws into its native window. The canvas never takes
    // keyboard focus, so keys (Esc to leave full screen) stay with the app's window.
    val canvas = remember {
        Canvas().apply {
            background = java.awt.Color.BLACK
            isFocusable = false
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) { if (event.clickCount == 2) toggleFullScreen() }
            })
            addMouseMotionListener(object : MouseMotionAdapter() {
                private var at: java.awt.Point? = null
                private var last = 0L
                // Windows also reports a move when a window over the video changes; only a new place counts.
                override fun mouseMoved(event: MouseEvent) {
                    if (event.locationOnScreen == at) return
                    at = event.locationOnScreen
                    if (event.`when` - last > 200) { last = event.`when`; moves++ }
                }
            })
            addComponentListener(object : ComponentAdapter() {
                override fun componentResized(event: ComponentEvent) { area = width to height }
            })
        }
    }
    // The subtitle look is set when libVLC starts, so a new look starts a new player (and carries on from the same place).
    val look = choices.subtitleStyle.vlcOptions()
    val player = remember(look) { VlcPlayer.create(*look.toTypedArray()) }
    if (player == null) {
        PlayerMessage(modifier, Words.vlcNotStarted())
        return
    }
    val scope = rememberCoroutineScope()
    // Try again restarts the same address by bumping this.
    var attempt by remember(address) { mutableStateOf(0) }
    var outcome by remember(address) { mutableStateOf(PlaybackOutcome.LOADING) }
    var snapshot by remember(address) { mutableStateOf(PlayerSnapshot.Closed) }
    // Where a seekable video was, so a new player (after a new subtitle look) carries on from there.
    // It starts where the window asks (Continue), then follows playback.
    var resumeAt by remember(address, hooks) { mutableStateOf(hooks.startAtMs) }
    val seen = remember(address, hooks) { LastSeen() }
    // The quality picked for this stream; the next one starts on Automatic again, as on Android.
    var quality by remember(address) { mutableStateOf<Quality?>(null) }
    var qualities by remember(address) { mutableStateOf<Qualities>(Qualities.Unread) }
    val reader = remember { QualityReader() }
    // Set when playback starts again for a new quality while it was paused, so that it stays paused.
    val stayPaused = remember(address) { booleanArrayOf(false) }
    LaunchedEffect(address, hooks, attempt, player) {
        val report = hooks.onProgress
        val finish = hooks.onEnded
        outcome = PlaybackOutcome.LOADING
        while (!canvas.isDisplayable) delay(20)
        // What lies under the canvas can show as a thin line at its edge; keep it as dark as the picture's bars.
        generateSequence(canvas.parent) { it.parent }.forEach { it.background = java.awt.Color.BLACK }
        player.attach(Native.getComponentPointer(canvas))
        if (!player.play(address, setup.settings.choices.mediaOptions() + quality?.mediaOptions().orEmpty())) { outcome = PlaybackOutcome.FAILED; return@LaunchedEffect }
        var played = false
        // Where to start: libVLC ignores a seek while a stream is still opening (HLS especially), so the seek waits
        // until the picture moves and is repeated until it holds. Nothing is reported before that.
        val target = resumeAt
        var resumed = target <= 0
        var seeks = 0
        var subtitlesChecked = false
        // The first report waits a while, so a position from before the resume seek is never kept.
        var reportedAt = System.nanoTime() / 1_000_000
        var lastState = PlaybackState.IDLE
        while (isActive) {
            val now = player.snapshot().playing(entry)
            // Progress is only known for a video that can seek, once it is where it should start.
            if (!resumed && now.state == PlaybackState.PLAYING && now.seekable && now.timeMs > 0) {
                if (now.timeMs >= target - RESUME_SLACK_MS || seeks >= 5) { resumed = true; reportedAt = System.nanoTime() / 1_000_000 }
                else { player.seek(target); seeks++; delay(500); continue }
            }
            if (played && resumed && now.seekable && now.lengthMs > 0 && !seen.ended) {
                val clock = System.nanoTime() / 1_000_000
                when {
                    now.state == PlaybackState.ENDED -> { seen.ended = true; report(now.lengthMs, now.lengthMs, true) }
                    now.state == PlaybackState.PLAYING || now.state == PlaybackState.PAUSED -> {
                        seen.positionMs = now.timeMs; seen.lengthMs = now.lengthMs
                        if (clock - reportedAt >= PROGRESS_EVERY_MS || now.state == PlaybackState.PAUSED && lastState != PlaybackState.PAUSED) {
                            reportedAt = clock; report(now.timeMs, now.lengthMs, false)
                        }
                    }
                }
            }
            // libVLC also reports a stream that never opened as ended; only one that played has finished.
            if (played && now.state == PlaybackState.ENDED && !seen.finished) { seen.finished = true; finish() }
            // Paused again once it is back where it was, or at once when it has no place to go back to.
            if (stayPaused[0] && resumed && now.state == PlaybackState.PLAYING && now.timeMs > 0) { stayPaused[0] = false; player.setPaused(true) }
            lastState = now.state
            if (now.state == PlaybackState.PLAYING) {
                played = true
                // Subtitles chosen "off" stay off, even when a stream marks a track as its default.
                if (!subtitlesChecked && now.subtitleTracks.isNotEmpty()) {
                    subtitlesChecked = true
                    if (setup.settings.choices.subtitlesOff && now.subtitleTrack >= 0) player.selectSubtitles(-1)
                }
                placeIn(entry, now)?.let { resumeAt = it }
            }
            snapshot = now
            outcome = PlaybackOutcome.of(now.state, played)
            delay(250)
        }
    }
    LaunchedEffect(player, choices.picture, area) { player.setPicture(choices.picture, area.first, area.second) }

    // Pause and Play, from the button or Space. libVLC can drop a play asked for just after a seek made while paused,
    // so a play is asked again, once a second up to three times, while the player still says it is paused and nothing
    // newer was asked.
    val pauseRequest = remember(player) { arrayOfNulls<Pair<Boolean, Long>>(1) }
    fun requestPause(pause: Boolean) {
        val request = pause to System.nanoTime() / 1_000_000
        pauseRequest[0] = request
        scope.launch {
            player.setPaused(pause)
            if (!pause) repeat(3) {
                delay(1_000)
                if (pauseRequest[0] !== request || player.snapshot().state != PlaybackState.PAUSED) return@launch
                player.setPaused(false)
            }
        }
    }

    // The window's keys (see PlayerShortcuts). Snapshots arrive every quarter second, so quick presses build on the
    // last thing asked for rather than on a state, position or volume the player has not reported yet.
    val latest by rememberUpdatedState(snapshot to outcome)
    DisposableEffect(player, setup.shortcuts) {
        var muteTo: Pair<Boolean, Long>? = null
        var seekTo: Pair<Long, Long>? = null
        var volumeTo: Pair<Int, Long>? = null
        fun now() = System.nanoTime() / 1_000_000
        fun <T> Pair<T, Long>?.pending(within: Long = PENDING_MS): T? = this?.takeIf { now() - it.second < within }?.first
        val detach = setup.shortcuts.attach { command ->
            val (shown, state) = latest
            when (command) {
                PlayerCommand.PLAY_PAUSE -> {
                    if (state != PlaybackOutcome.PLAYING && state != PlaybackOutcome.PAUSED) return@attach false
                    // A quick second press undoes the first; after that, what the player reports decides.
                    requestPause(!(pauseRequest[0].pending(within = TOGGLE_PENDING_MS) ?: (state == PlaybackOutcome.PAUSED)))
                    true
                }
                PlayerCommand.BACK, PlayerCommand.FORWARD -> {
                    if (!shown.seekable || shown.lengthMs <= 0) return@attach false
                    val from = seekTo.pending() ?: shown.timeMs
                    val step = if (command == PlayerCommand.FORWARD) SEEK_STEP_MS else -SEEK_STEP_MS
                    val target = (from + step).coerceIn(0, shown.lengthMs)
                    seekTo = target to now()
                    scope.launch { player.seek(target) }
                    true
                }
                PlayerCommand.LOUDER, PlayerCommand.QUIETER -> {
                    val from = volumeTo.pending() ?: shown.volume.coerceIn(0, 100)
                    val target = (from + if (command == PlayerCommand.LOUDER) VOLUME_STEP else -VOLUME_STEP).coerceIn(0, 100)
                    volumeTo = target to now()
                    scope.launch { player.setVolume(target) }
                    true
                }
                PlayerCommand.MUTE -> {
                    val mute = !(muteTo.pending(within = TOGGLE_PENDING_MS) ?: shown.muted)
                    muteTo = mute to now()
                    scope.launch { player.setMuted(mute) }
                    true
                }
                PlayerCommand.FULL_SCREEN -> { toggleFullScreen(); true }
            }
        }
        onDispose(detach)
    }

    // In full screen the controls float over the picture in a window of their own, as on Android, and go away (with the
    // pointer) when the mouse rests while the video plays.
    var menus by remember { mutableIntStateOf(0) }
    var hovering by remember { mutableStateOf(false) }
    // The bar goes with full screen without saying that the pointer left it.
    LaunchedEffect(fullScreen) { hovering = false }
    LaunchedEffect(fullScreen, moves, outcome, menus, hovering) {
        controlsShown = true
        if (!fullScreen || outcome != PlaybackOutcome.PLAYING || menus > 0 || hovering) return@LaunchedEffect
        delay(CONTROLS_STAY_MS)
        controlsShown = false
    }
    LaunchedEffect(canvas, fullScreen, controlsShown) { canvas.cursor = if (fullScreen && !controlsShown) blankCursor else java.awt.Cursor.getDefaultCursor() }

    /** Plays the stream again in [picked], from the same place; VLC takes the limit only when a stream starts. */
    fun choose(picked: Quality?) {
        if (picked == quality) return
        quality = picked
        if (outcome == PlaybackOutcome.FINISHED) return
        if (outcome == PlaybackOutcome.PLAYING || outcome == PlaybackOutcome.PAUSED) {
            stayPaused[0] = outcome == PlaybackOutcome.PAUSED
            resumeAt = placeIn(entry, snapshot) ?: 0
        }
        attempt++
    }
    fun readQualities() {
        if (qualities == Qualities.Reading || qualities is Qualities.Listed) return
        qualities = Qualities.Reading
        scope.launch { qualities = reader.read(address) }
    }
    val controls: @Composable (Modifier) -> Unit = { place ->
        PlayerControls(titleOf(entry).takeIf { fullScreen }, snapshot, outcome, setup, fullScreen, place, onMenu = { open -> menus += if (open) 1 else -1 },
            onRetry = { attempt++ }, onPause = ::requestPause, onSeek = { target -> scope.launch { player.seek(target) } },
            onAudio = { track -> setup.settings.audioChosen(track); scope.launch { player.selectAudio(track.id) } },
            onSubtitles = { track -> setup.settings.subtitlesChosen(track); scope.launch { player.selectSubtitles(track.id) } },
            onMute = { scope.launch { player.setMuted(!snapshot.muted) } }, onVolume = { level, done -> scope.launch { player.setVolume(level); done() } },
            onFullScreen = { onFullScreen(!fullScreen) }, quality = QualityMenu(qualities, quality, ::readQualities, ::choose))
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (fullScreen) 0.dp else 10.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
            SwingPanel(background = Color.Black, factory = { canvas }, modifier = Modifier.fillMaxSize())
            if (fullScreen && controlsShown) Popup(Alignment.BottomCenter, properties = PopupProperties(focusable = false)) {
                controls(Modifier.padding(24.dp).widthIn(max = 1100.dp).fillMaxWidth().hovering { hovering = it })
            }
        }
        if (!fullScreen) controls(Modifier.fillMaxWidth())
    }
    // Closing the player (or moving to another entry) keeps where it got to.
    DisposableEffect(address, hooks) {
        val report = hooks.onProgress
        onDispose { if (!seen.ended && seen.positionMs >= 0) report(seen.positionMs, seen.lengthMs, false) }
    }
    // Declared after the SwingPanel so it is disposed first: playback stops before the video window goes away.
    DisposableEffect(player) { onDispose { player.closeAndWait() } }
}

/** VLC reports a live HLS channel as a short video that can seek: the last half minute or so the server keeps. It is live. */
internal fun PlayerSnapshot.playing(entry: PlaylistEntry) = if (entry.channel.kind == ContentKind.LIVE) copy(seekable = false) else this

/**
 * Where [entry] would carry on when its stream has to start again, or null when it has no such place. A plain playlist
 * does not say whether an item is live, so a short one that does not look like a film or episode counts as live.
 */
internal fun placeIn(entry: PlaylistEntry, now: PlayerSnapshot): Long? =
    now.timeMs.takeIf { it > 0 && now.seekable && now.lengthMs > 0 && (tracksProgress(entry) || now.lengthMs >= LONGEST_LIVE_WINDOW_MS) }

private const val LONGEST_LIVE_WINDOW_MS = 5 * 60_000L
private const val PROGRESS_EVERY_MS = 10_000L
private const val RESUME_SLACK_MS = 3_000L
private const val PENDING_MS = 1_500L
/** How long the full-screen controls stay after the mouse last moved. */
private const val CONTROLS_STAY_MS = 3_000L
/** Long enough for the next snapshot to show a pause or mute; a press after that goes by what the player reports. */
private const val TOGGLE_PENDING_MS = 600L

/** libVLC calls the "no track" entry "Disable". */
internal fun trackName(track: Track): String = if (track.id < 0) Words.off() else track.name.ifBlank { null }?.let(::named) ?: Words.track(track.id)

/** 0:05, 12:34 or 1:02:03. */
internal fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val h = seconds / 3600; val m = seconds / 60 % 60; val s = seconds % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

internal fun describe(outcome: PlaybackOutcome): String = when (outcome) {
    PlaybackOutcome.LOADING -> Words.opening()
    PlaybackOutcome.PLAYING -> Words.playing()
    PlaybackOutcome.PAUSED -> Words.paused()
    PlaybackOutcome.FINISHED -> Words.finished()
    PlaybackOutcome.FAILED -> Words.playFailed()
}

@Composable
private fun PlayerMessage(modifier: Modifier, text: String) {
    Box(modifier.background(cinemaPalette().panel, RoundedCornerShape(16.dp)).padding(24.dp).testTag("player_message"), contentAlignment = Alignment.Center) {
        Text(text, color = cinemaPalette().muted)
    }
}

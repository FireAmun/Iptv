package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.data.PlaylistEntry
import com.sun.jna.Native
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.Canvas
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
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

/** Where playback was last seen, for the report when the player closes. */
private class LastSeen { var positionMs = -1L; var lengthMs = 0L; var ended = false; var finished = false }

/**
 * Plays [entry] with libVLC in a native video area, with its title, state, Pause/Play, seeking (when the stream
 * allows it), audio and subtitle tracks, volume and full screen. Double-clicking the video also toggles full screen, and
 * the window's keyboard shortcuts work it while it shows.
 */
@Composable
fun PlayerPane(entry: PlaylistEntry, modifier: Modifier = Modifier, fullScreen: Boolean = false, onFullScreen: (Boolean) -> Unit = {}) {
    val status = VlcRuntime.status
    if (status is VlcRuntime.Status.Missing) {
        PlayerMessage(modifier, "${status.reason} Reinstall Amar Iptv to restore its video player.")
        return
    }
    val address = entry.address
    if (address == null) {
        PlayerMessage(modifier, "${entry.channel.title.orEmpty()} cannot be played here yet.")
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
    // The video goes into a heavyweight AWT canvas; libVLC draws into its native window. The canvas never takes
    // keyboard focus, so keys (Esc to leave full screen) stay with the app's window.
    val canvas = remember {
        Canvas().apply {
            background = java.awt.Color.BLACK
            isFocusable = false
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) { if (event.clickCount == 2) toggleFullScreen() }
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
        PlayerMessage(modifier, "VLC could not start.")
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
    LaunchedEffect(address, hooks, attempt, player) {
        val report = hooks.onProgress
        val finish = hooks.onEnded
        outcome = PlaybackOutcome.LOADING
        while (!canvas.isDisplayable) delay(20)
        player.attach(Native.getComponentPointer(canvas))
        if (!player.play(address, setup.settings.choices.mediaOptions())) { outcome = PlaybackOutcome.FAILED; return@LaunchedEffect }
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
            val now = player.snapshot()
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
            lastState = now.state
            if (now.state == PlaybackState.PLAYING) {
                played = true
                // Subtitles chosen "off" stay off, even when a stream marks a track as its default.
                if (!subtitlesChecked && now.subtitleTracks.isNotEmpty()) {
                    subtitlesChecked = true
                    if (setup.settings.choices.subtitlesOff && now.subtitleTrack >= 0) player.selectSubtitles(-1)
                }
                if (now.seekable && now.timeMs > 0) resumeAt = now.timeMs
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

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
            SwingPanel(background = Color.Black, factory = { canvas }, modifier = Modifier.fillMaxSize())
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(entry.channel.title.orEmpty(), Modifier.weight(1f), color = Saffron, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(describe(outcome), Modifier.testTag("player_state"), color = if (outcome == PlaybackOutcome.FAILED) MaterialTheme.colorScheme.error else Sand)
            if (outcome == PlaybackOutcome.FAILED) {
                Button(onClick = { attempt++ }, Modifier.testTag("player_retry")) { Text("Try again") }
            }
        }
        // The seek bar has its own row, so the buttons never squeeze it.
        SeekBar(snapshot, Modifier.fillMaxWidth()) { target -> scope.launch { player.seek(target) } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val playing = outcome == PlaybackOutcome.PLAYING
            OutlinedButton(onClick = { requestPause(playing) }, Modifier.testTag("player_pause"),
                enabled = playing || outcome == PlaybackOutcome.PAUSED) {
                Text(if (outcome == PlaybackOutcome.PAUSED) "Play" else "Pause")
            }
            Spacer(Modifier.weight(1f))
            // A picked track's language is remembered for the next videos, as on Android.
            TrackMenu("Audio", "player_audio", snapshot.audioTracks, snapshot.audioTrack, minimum = 3) { track ->
                setup.settings.audioChosen(track); scope.launch { player.selectAudio(track.id) }
            }
            TrackMenu("Subtitles", "player_subtitles", snapshot.subtitleTracks, snapshot.subtitleTrack, minimum = 2) { track ->
                setup.settings.subtitlesChosen(track); scope.launch { player.selectSubtitles(track.id) }
            }
            SleepMenu(setup.sleep)
            TextButton(onClick = { scope.launch { player.setMuted(!snapshot.muted) } }, Modifier.testTag("player_mute")) {
                Text(if (snapshot.muted) "Unmute" else "Mute")
            }
            var volume by remember { mutableStateOf<Float?>(null) }
            Slider(volume ?: snapshot.volume.coerceIn(0, 100).toFloat(), { volume = it }, Modifier.width(120.dp).testTag("player_volume"),
                valueRange = 0f..100f, onValueChangeFinished = { volume?.let { v -> scope.launch { player.setVolume(v.toInt()); volume = null } } })
            OutlinedButton(onClick = { onFullScreen(!fullScreen) }, Modifier.testTag("player_fullscreen")) {
                Text(if (fullScreen) "Exit full screen" else "Full screen")
            }
        }
    }
    // Closing the player (or moving to another entry) keeps where it got to.
    DisposableEffect(address, hooks) {
        val report = hooks.onProgress
        onDispose { if (!seen.ended && seen.positionMs >= 0) report(seen.positionMs, seen.lengthMs, false) }
    }
    // Declared after the SwingPanel so it is disposed first: playback stops before the video window goes away.
    DisposableEffect(player) { onDispose { player.closeAndWait() } }
}

private const val PROGRESS_EVERY_MS = 10_000L
private const val RESUME_SLACK_MS = 3_000L
private const val PENDING_MS = 1_500L
/** Long enough for the next snapshot to show a pause or mute; a press after that goes by what the player reports. */
private const val TOGGLE_PENDING_MS = 600L

/** Position and length with a slider when the stream can seek; "Live" otherwise. */
@Composable
private fun SeekBar(snapshot: PlayerSnapshot, modifier: Modifier, onSeek: (Long) -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (snapshot.seekable && snapshot.lengthMs > 0) {
            // While dragging, the slider follows the hand; the position is applied on release.
            var dragging by remember { mutableStateOf<Float?>(null) }
            val position = dragging ?: snapshot.timeMs.coerceIn(0, snapshot.lengthMs).toFloat()
            Text(clock(position.toLong()), color = Sand, maxLines = 1, softWrap = false)
            Slider(position, { dragging = it }, Modifier.weight(1f).testTag("player_seek"), valueRange = 0f..snapshot.lengthMs.toFloat(),
                onValueChangeFinished = { dragging?.let { onSeek(it.toLong()) }; dragging = null })
            Text(clock(snapshot.lengthMs), color = Sand, maxLines = 1, softWrap = false)
        } else if (snapshot.state == PlaybackState.PLAYING || snapshot.state == PlaybackState.PAUSED) {
            Text("Live", Modifier.testTag("player_live"), color = Sand)
        }
    }
}

/**
 * A menu of libVLC tracks. libVLC lists "Disable" as well as the real tracks, so the menu appears only when there is
 * a real choice: [minimum] entries counting "Disable" (two audio tracks, or one subtitle track).
 */
@Composable
private fun TrackMenu(label: String, tag: String, tracks: List<Track>, current: Int, minimum: Int, onSelect: (Track) -> Unit) {
    if (tracks.size < minimum) return
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, Modifier.testTag(tag)) { Text(label) }
        DropdownMenu(open, { open = false }) {
            tracks.forEach { track ->
                DropdownMenuItem(
                    text = { Text(trackName(track), fontWeight = if (track.id == current) FontWeight.SemiBold else FontWeight.Normal, color = if (track.id == current) Saffron else Cream) },
                    onClick = { open = false; onSelect(track) },
                    modifier = Modifier.testTag("${tag}_option"),
                )
            }
        }
    }
}

/** Stops playback after 15 minutes to 2 hours; shows the minutes left while it runs. */
@Composable
private fun SleepMenu(sleep: SleepTimer) {
    var open by remember { mutableStateOf(false) }
    // Redrawn every few seconds so the minutes left stay current.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(sleep.endsAt) { while (sleep.endsAt != null) { delay(5_000); tick++ } }
    val left = remember(sleep.endsAt, tick) { sleep.minutesLeft() }
    Box {
        TextButton(onClick = { open = true }, Modifier.testTag("player_sleep")) { Text(if (left == null) "Sleep" else "Sleep · $left min") }
        DropdownMenu(open, { open = false }) {
            SleepTimer.CHOICES.forEach { minutes ->
                DropdownMenuItem(text = { Text(if (minutes < 60 || minutes % 60 != 0) "$minutes minutes" else "${minutes / 60} hour${if (minutes > 60) "s" else ""}") },
                    onClick = { open = false; sleep.start(minutes) }, modifier = Modifier.testTag("player_sleep_$minutes"))
            }
            if (left != null) DropdownMenuItem(text = { Text("Turn off") }, onClick = { open = false; sleep.cancel() }, modifier = Modifier.testTag("player_sleep_off"))
        }
    }
}

/** libVLC calls the "no track" entry "Disable". */
internal fun trackName(track: Track): String = if (track.id < 0) "Off" else track.name.ifBlank { "Track ${track.id}" }

/** 0:05, 12:34 or 1:02:03. */
internal fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val h = seconds / 3600; val m = seconds / 60 % 60; val s = seconds % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

internal fun describe(outcome: PlaybackOutcome): String = when (outcome) {
    PlaybackOutcome.LOADING -> "Opening…"
    PlaybackOutcome.PLAYING -> "Playing"
    PlaybackOutcome.PAUSED -> "Paused"
    PlaybackOutcome.FINISHED -> "Finished"
    PlaybackOutcome.FAILED -> "This channel could not be played. Check the playlist, or try another channel."
}

@Composable
private fun PlayerMessage(modifier: Modifier, text: String) {
    Box(modifier.background(Panel).padding(16.dp).testTag("player_message"), contentAlignment = Alignment.Center) { Text(text, color = Sand) }
}

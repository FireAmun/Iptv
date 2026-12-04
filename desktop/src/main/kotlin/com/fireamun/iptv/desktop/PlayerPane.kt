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
 * Plays [entry] with libVLC in a native video area, with its title, state, Pause/Play, seeking (when the stream
 * allows it), audio and subtitle tracks, volume and full screen. Double-clicking the video also toggles full screen.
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
    var resumeAt by remember(address) { mutableStateOf(0L) }
    LaunchedEffect(address, attempt, player) {
        outcome = PlaybackOutcome.LOADING
        while (!canvas.isDisplayable) delay(20)
        player.attach(Native.getComponentPointer(canvas))
        if (!player.play(address, setup.settings.choices.mediaOptions())) { outcome = PlaybackOutcome.FAILED; return@LaunchedEffect }
        var played = false
        var resumed = resumeAt <= 0
        var subtitlesChecked = false
        while (isActive) {
            val now = player.snapshot()
            if (now.state == PlaybackState.PLAYING) {
                played = true
                if (!resumed && now.seekable) { player.seek(resumeAt); resumed = true }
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
            OutlinedButton(onClick = { scope.launch { player.setPaused(playing) } }, Modifier.testTag("player_pause"),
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
    // Declared after the SwingPanel so it is disposed first: playback stops before the video window goes away.
    DisposableEffect(player) { onDispose { player.closeAndWait() } }
}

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

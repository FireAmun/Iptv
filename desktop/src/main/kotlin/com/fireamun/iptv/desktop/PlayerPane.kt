package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import java.awt.Canvas

/** Plays [entry] with libVLC in a native video area, with its title, state and Pause/Play. */
@Composable
fun PlayerPane(entry: PlaylistEntry, modifier: Modifier = Modifier) {
    val status = VlcRuntime.status
    if (status is VlcRuntime.Status.Missing) {
        PlayerMessage(modifier, "${status.reason} Playback needs VLC media player 3 (64-bit) from videolan.org. Install it, then open Amar Iptv again.")
        return
    }
    val address = entry.address
    if (address == null) {
        PlayerMessage(modifier, "${entry.channel.title.orEmpty()} cannot be played here yet.")
        return
    }
    // The video goes into a heavyweight AWT canvas; libVLC draws into its native window.
    val canvas = remember { Canvas().apply { background = java.awt.Color.BLACK } }
    val player = remember { VlcPlayer.create() }
    if (player == null) {
        PlayerMessage(modifier, "VLC could not start.")
        return
    }
    var outcome by remember(address) { mutableStateOf(PlaybackOutcome.LOADING) }
    LaunchedEffect(address) {
        while (!canvas.isDisplayable) delay(20)
        player.attach(Native.getComponentPointer(canvas))
        if (!player.play(address)) { outcome = PlaybackOutcome.FAILED; return@LaunchedEffect }
        var played = false
        while (isActive) {
            val state = player.state
            if (state == PlaybackState.PLAYING) played = true
            outcome = PlaybackOutcome.of(state, played)
            delay(250)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
            SwingPanel(background = Color.Black, factory = { canvas }, modifier = Modifier.fillMaxSize())
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(entry.channel.title.orEmpty(), Modifier.weight(1f), color = Saffron, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(describe(outcome), Modifier.testTag("player_state"), color = if (outcome == PlaybackOutcome.FAILED) MaterialTheme.colorScheme.error else Sand)
            OutlinedButton(onClick = { player.setPaused(outcome == PlaybackOutcome.PLAYING) }, Modifier.testTag("player_pause"),
                enabled = outcome == PlaybackOutcome.PLAYING || outcome == PlaybackOutcome.PAUSED) {
                Text(if (outcome == PlaybackOutcome.PAUSED) "Play" else "Pause")
            }
        }
    }
    // Declared after the SwingPanel so it is disposed first: playback stops before the video window goes away.
    DisposableEffect(player) { onDispose { player.close() } }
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

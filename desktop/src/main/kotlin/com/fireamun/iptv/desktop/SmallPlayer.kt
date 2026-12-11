package com.fireamun.iptv.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.designsystem.Cinema
import com.fireamun.iptv.core.designsystem.CinemaSymbol
import com.fireamun.iptv.core.designsystem.cinemaAccent
import com.fireamun.iptv.core.designsystem.cinemaPalette

@Composable
private fun SmallBar(modifier: Modifier, content: @Composable () -> Unit) = PlayerTheme {
    val p = cinemaPalette()
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = p.panel, contentColor = p.text, border = BorderStroke(1.dp, p.outline.copy(alpha = .3f)), content = content)
}

/** Along the top of the small player: what plays, back to the window, and Close. */
@Composable
internal fun SmallPlayerTop(title: String, onLeave: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) = SmallBar(modifier) {
    Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).testTag("small_title"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        CinemaIconButton(CinemaSymbol.LEAVE_SMALL_PLAYER, Words.leaveSmallPlayer(), onLeave, Modifier.testTag("small_leave"), size = 36.dp)
        CinemaIconButton(CinemaSymbol.CLOSE, Words.closePlayer(), onClose, Modifier.testTag("small_close"), size = 36.dp)
    }
}

/** Along the bottom of the small player: Pause and Play, the skips or Live, sound, and a line for how far it is. */
@Composable
internal fun SmallPlayerBottom(snapshot: PlayerSnapshot, outcome: PlaybackOutcome, onRetry: () -> Unit, onPause: (Boolean) -> Unit, onSeek: (Long) -> Unit, onMute: () -> Unit, modifier: Modifier = Modifier) = SmallBar(modifier) {
    val p = cinemaPalette()
    val playing = outcome == PlaybackOutcome.PLAYING
    val started = playing || outcome == PlaybackOutcome.PAUSED
    val seekable = snapshot.seekable && snapshot.lengthMs > 0
    if (outcome == PlaybackOutcome.FAILED) Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(describe(outcome), Modifier.weight(1f).testTag("small_state"), color = p.error, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        CinemaIconButton(CinemaSymbol.REFRESH, Words.tryAgain(), onRetry, Modifier.testTag("small_retry"), size = 36.dp)
    } else LeftToRight { Column {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.background(if (started) cinemaAccent() else p.raised, CircleShape)) {
                CinemaIconButton(if (playing) CinemaSymbol.PAUSE else CinemaSymbol.PLAY, if (playing) Words.pause() else Words.play(), { onPause(playing) }, Modifier.testTag("small_pause"), enabled = started,
                    tint = if (started) Cinema.Night else p.muted, size = 36.dp, round = true)
            }
            if (started && seekable) {
                CinemaTextTool(Words.backTen(), Words.backTenLabel(), "small_rewind") { onSeek((snapshot.timeMs - SEEK_STEP_MS).coerceAtLeast(0)) }
                CinemaTextTool(Words.forwardTen(), Words.forwardTenLabel(), "small_forward") { onSeek((snapshot.timeMs + SEEK_STEP_MS).coerceAtMost(snapshot.lengthMs)) }
                Text(clock(snapshot.timeMs), Modifier.weight(1f).padding(horizontal = 4.dp), color = p.muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else Text(if (playing) Words.liveNow() else describe(outcome), Modifier.weight(1f).padding(start = 8.dp).testTag("small_state"), color = if (playing) p.focus else p.muted,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            CinemaIconButton(if (snapshot.muted) CinemaSymbol.MUTED else CinemaSymbol.VOLUME, if (snapshot.muted) Words.unmute() else Words.mute(), onMute, Modifier.testTag("small_mute"), size = 36.dp)
        }
        if (started && seekable) Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(p.outline.copy(alpha = .6f))) {
            Box(Modifier.fillMaxWidth((snapshot.timeMs.toFloat() / snapshot.lengthMs).coerceIn(0f, 1f)).fillMaxHeight().background(cinemaAccent()))
        }
    } }
}

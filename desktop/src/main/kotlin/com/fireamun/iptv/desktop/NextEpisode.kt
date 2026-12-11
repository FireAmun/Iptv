package com.fireamun.iptv.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.designsystem.CinemaSymbol
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.model.ContentKind
import kotlinx.coroutines.delay

/** Seconds shown before the next episode starts by itself, as on Android. */
const val UP_NEXT_SECONDS = 10

/**
 * The episode right after [current] in the series' list (the Android app's rule): the same series group and, when
 * both carry numbers, a later episode of the same season or the first of the next season. Anything else is not
 * treated as the next episode.
 */
fun nextEpisode(episodes: List<PlaylistEntry>, current: PlaylistEntry): PlaylistEntry? {
    val index = episodes.indexOfFirst { it === current }.takeIf { it >= 0 } ?: episodes.indexOf(current)
    if (index < 0 || current.channel.kind != ContentKind.EPISODE) return null
    val next = episodes.getOrNull(index + 1)
        ?.takeIf { it.channel.kind == ContentKind.EPISODE && it.channel.group == current.channel.group && it.address != null } ?: return null
    val from = current.channel.episode
    val to = next.channel.episode
    if (from != null && to != null) {
        val season = current.channel.season ?: 0
        val nextSeason = next.channel.season ?: 0
        if (!(nextSeason == season && to > from || nextSeason == season + 1)) return null
    }
    return next
}

/** Seconds left before [onPlay] runs by itself; it starts again for each new [next]. */
@Composable
fun rememberUpNextCountdown(next: PlaylistEntry, onPlay: () -> Unit): Int {
    var seconds by remember(next) { mutableIntStateOf(UP_NEXT_SECONDS) }
    val latestPlay by rememberUpdatedState(onPlay)
    LaunchedEffect(next) {
        while (seconds > 0) { delay(1000); seconds-- }
        latestPlay()
    }
    return seconds
}

/** Shown under the episode that ended: Play now starts the next one at once and Cancel stays on this one. In the [small] player both are icons. */
@Composable
fun UpNextCard(next: PlaylistEntry, seconds: Int, onPlay: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    val p = cinemaPalette()
    Surface(modifier.testTag("up_next"), shape = RoundedCornerShape(16.dp), color = p.panel, contentColor = p.text, border = BorderStroke(1.dp, p.outline)) {
        Row(Modifier.padding(horizontal = if (small) 10.dp else 16.dp, vertical = if (small) 4.dp else 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (small) 4.dp else 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(Words.nextEpisodeIn(seconds), Modifier.testTag("up_next_countdown"), color = p.muted, style = MaterialTheme.typography.labelLarge)
                Text(episodeName(next), Modifier.testTag("up_next_title"), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (small) {
                CinemaIconButton(CinemaSymbol.CLOSE, Words.cancel(), onCancel, Modifier.testTag("up_next_cancel"), size = 36.dp)
                CinemaIconButton(CinemaSymbol.PLAY, Words.playNow(), onPlay, Modifier.testTag("up_next_play"), size = 36.dp, tint = p.focus)
                return@Row
            }
            CinemaButton(Words.cancel(), onCancel, Modifier.testTag("up_next_cancel"))
            CinemaButton(Words.playNow(), onPlay, Modifier.testTag("up_next_play"), icon = CinemaSymbol.PLAY, primary = true)
        }
    }
}

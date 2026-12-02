package com.fireamun.iptv.prototype

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.designsystem.Cinema
import com.fireamun.iptv.core.designsystem.cinemaAccent
import com.fireamun.iptv.core.designsystem.cinemaFont
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import kotlinx.coroutines.delay

/** Seconds shown before the next episode starts by itself. */
internal const val UP_NEXT_SECONDS = 10

/**
 * The episode right after [currentId] in the list it was opened from: the same series group and, when both carry
 * numbers, a later episode of the same season or the next season. Anything else is not treated as the next episode.
 */
internal fun nextEpisode(items: List<Channel>, currentId: Int): Channel? {
    val index = items.indexOfFirst { it.id == currentId }
    if (index < 0) return null
    val current = items[index]
    if (current.kind != ContentKind.EPISODE) return null
    val next = items.getOrNull(index + 1)?.takeIf { it.kind == ContentKind.EPISODE && it.group == current.group } ?: return null
    val from = current.episode
    val to = next.episode
    if (from != null && to != null) {
        val season = current.season ?: 0
        val nextSeason = next.season ?: 0
        if (!(nextSeason == season && to > from || nextSeason == season + 1)) return null
    }
    return next
}

/** Seconds left before [onPlay] runs by itself. Kept outside the card so the countdown also runs in picture-in-picture. */
@Composable
internal fun rememberUpNextCountdown(onPlay: () -> Unit): Int {
    var seconds by remember { mutableIntStateOf(UP_NEXT_SECONDS) }
    val latestPlay by rememberUpdatedState(onPlay)
    LaunchedEffect(Unit) {
        while (seconds > 0) { delay(1000); seconds-- }
        latestPlay()
    }
    return seconds
}

/** Shown over the ended episode; Play now starts the next one at once and Cancel stays on this one. */
@Composable
internal fun UpNextCard(title: String?, seconds: Int, television: Boolean, onPlay: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val p = cinemaPalette()
    val playFocus = remember { FocusRequester() }
    Surface(modifier.widthIn(max = 420.dp).testTag("up_next"), shape = RoundedCornerShape(16.dp), color = p.panel.copy(alpha = .94f),
        contentColor = p.text, border = BorderStroke(1.dp, p.outline)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.up_next_countdown, seconds), color = p.muted, fontFamily = cinemaFont(), style = MaterialTheme.typography.labelLarge)
            Text(title ?: stringResource(R.string.up_next_untitled), fontFamily = cinemaFont(), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("up_next_title"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onPlay, Modifier.heightIn(min = 48.dp).focusProperties { canFocus = true }.focusRequester(playFocus).testTag("up_next_play"),
                    colors = ButtonDefaults.buttonColors(containerColor = cinemaAccent(), contentColor = Cinema.Night)) {
                    Text(stringResource(R.string.up_next_play), fontFamily = cinemaFont())
                }
                OutlinedButton(onCancel, Modifier.heightIn(min = 48.dp).focusProperties { canFocus = true }.testTag("up_next_cancel")) {
                    Text(stringResource(R.string.up_next_cancel), color = p.text, fontFamily = cinemaFont())
                }
            }
        }
    }
    // On TV the remote lands on Play now, so OK starts the next episode at once.
    if (television) LaunchedEffect(Unit) { withFrameNanos { }; playFocus.requestFocus() }
}

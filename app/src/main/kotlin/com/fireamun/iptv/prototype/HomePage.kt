package com.fireamun.iptv.prototype

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import com.fireamun.iptv.core.data.ProgressReference
import com.fireamun.iptv.core.data.RecentWatch
import com.fireamun.iptv.core.designsystem.*
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.LibraryState
import com.fireamun.iptv.core.model.LibraryTab
import java.text.NumberFormat

/** The phone's first page: a card for each part of the library, then what was being watched. */
@Composable
internal fun HomePage(state: LibraryState, watch: ContinueWatchingState, imageLoader: ImageLoader, onTab: (LibraryTab) -> Unit, onRecent: (ProgressReference) -> Unit) {
    val counts = state.homeCounts
    val cards = listOf(
        Triple(LibraryTab.LIVE, R.plurals.home_channels, counts?.live), Triple(LibraryTab.MOVIES, R.plurals.home_films, counts?.movies),
        Triple(LibraryTab.SERIES, R.plurals.home_shows, counts?.series), Triple(LibraryTab.FAVOURITES, R.plurals.home_saved, counts?.favourites))
    // On its side the phone has room for all four in one row, which leaves Continue Watching in view.
    val across = if (LocalConfiguration.current.screenWidthDp >= 600) 4 else 2
    val recent = if (watch.home && watch.sourceId == state.activeSourceId) watch.items else emptyList()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("home_page").padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.nav_home), Modifier.padding(horizontal = 20.dp).semantics { heading() }, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            cards.chunked(across).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (tab, words, count) -> HomeCard(tab, count?.let { pluralStringResource(words, it, NumberFormat.getIntegerInstance().format(it)) }, Modifier.weight(1f).fillMaxHeight()) { onTab(tab) } }
                }
            }
        }
        if (recent.isNotEmpty()) {
            Text(stringResource(R.string.browse_continue_watching), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp).semantics { heading() }, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
            LazyRow(Modifier.fillMaxWidth().testTag("home_continue"), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                items(recent, key = { it.reference.refDigest }) { item -> HomeRecent(item, !watch.loading, imageLoader) { onRecent(item.reference) } }
            }
        }
    }
}

@Composable
private fun HomeCard(tab: LibraryTab, detail: String?, modifier: Modifier, onClick: () -> Unit) {
    val p = cinemaPalette()
    BrowserTarget(onClick, modifier.testTag("home_" + tab.tag().removePrefix("nav_"))) {
        Column(Modifier.fillMaxWidth().heightIn(min = 124.dp).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            NavIcon(tab, Modifier.size(28.dp), selected = true)
            Column(Modifier.padding(top = 16.dp)) {
                Text(stringResource(tab.label()), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
                // The line keeps its height while the numbers are counted, so nothing jumps.
                Text(detail.orEmpty(), color = p.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun HomeRecent(item: RecentWatch, enabled: Boolean, imageLoader: ImageLoader, onClick: () -> Unit) {
    val p = cinemaPalette()
    val duration = item.progress.durationMs?.takeIf { it > 0 }
    BrowserTarget(onClick, Modifier.width(144.dp).testTag("home_recent_${item.reference.refDigest}"), enabled = enabled, quiet = true) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().height(82.dp).clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                RecentArtwork(item, imageLoader, Modifier.fillMaxSize())
                if (item.artwork != null) Box(Modifier.size(36.dp).background(Color.Black.copy(alpha = .55f), CircleShape), contentAlignment = Alignment.Center) {
                    CinemaIcon(CinemaSymbol.PLAY, Modifier.size(20.dp), Color.White)
                }
                // Time runs left to right in Arabic too, as in the player.
                if (duration != null) Box(Modifier.align(AbsoluteAlignment.BottomLeft).fillMaxWidth((item.progress.positionMs.toFloat() / duration).coerceIn(0f, 1f)).height(4.dp).background(p.focus))
            }
            Text(item.parentTitle ?: item.title ?: stringResource(R.string.browse_progress_untitled), Modifier.padding(horizontal = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            val detail = when {
                item.kind == ContentKind.EPISODE && item.season != null && item.episode != null -> stringResource(R.string.browse_episode, item.season!!, item.episode!!)
                duration != null -> stringResource(R.string.home_left, minutesLeft(item.progress.positionMs, duration))
                else -> null
            }
            if (detail != null) Text(detail, Modifier.padding(start = 2.dp, end = 2.dp, bottom = 4.dp), color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Whole minutes left, never 0 while something is still to be watched. */
internal fun minutesLeft(positionMs: Long, durationMs: Long): Int = (((durationMs - positionMs).coerceAtLeast(0) + 59_999) / 60_000).toInt().coerceAtLeast(1)

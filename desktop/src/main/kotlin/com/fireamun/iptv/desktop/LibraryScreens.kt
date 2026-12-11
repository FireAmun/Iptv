package com.fireamun.iptv.desktop

import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.designsystem.*
import com.fireamun.iptv.core.model.ContentKind
import kotlinx.coroutines.launch
import java.util.Locale

/** The space beside every page, as on a TV. */
internal val PagePadding = 36.dp

/** The Android app's pages, in the order of its navigation bar, with Search opened from the top. */
enum class LibraryPage(val label: Phrase, val caption: Phrase, internal val symbol: CinemaSymbol) {
    LIVE(Words.live, Words.liveCaption, CinemaSymbol.LIVE),
    MOVIES(Words.movies, Words.moviesCaption, CinemaSymbol.MOVIES),
    SERIES(Words.series, Words.seriesCaption, CinemaSymbol.SERIES),
    FAVOURITES(Words.favourites, Words.favouritesCaption, CinemaSymbol.FAVOURITE),
    SETTINGS(Words.settings, Words.settingsCaption, CinemaSymbol.SETTINGS),
    SEARCH(Words.search, Words.searchCaption, CinemaSymbol.SEARCH);

    val tag = "nav_" + name.lowercase(Locale.ROOT)

    /** The kind of items this page lists, or null for a page that covers them all. */
    val section: LibrarySection? get() = when (this) {
        LIVE -> LibrarySection.LIVE; MOVIES -> LibrarySection.MOVIES; SERIES -> LibrarySection.SERIES; else -> null
    }

    companion object {
        fun of(section: LibrarySection) = when (section) {
            LibrarySection.LIVE -> LIVE; LibrarySection.MOVIES -> MOVIES; LibrarySection.SERIES -> SERIES
        }
    }
}

/** What a card or row shows about an entry besides its own details: the heart, and where it stopped. */
internal class EntryMarks(val favourite: Boolean, val canMark: Boolean, val detail: String?)

/** An entry's name and category as the app shows them. */
internal fun titleOf(entry: PlaylistEntry): String = named(entry.channel.title.orEmpty())
internal fun groupOf(entry: PlaylistEntry): String? = entry.channel.group?.let(::named)

/** An item that stopped part way, for the Continue Watching row. [fraction] is null when its length is unknown. */
internal class Watching(val entry: PlaylistEntry, val title: String, val subtitle: String?, val at: String?, val fraction: Float?, val onOpen: () -> Unit)

/** The app's name and the search button; Search itself shows a way back. */
@Composable
internal fun LibraryTopBar(page: LibraryPage, searchable: Boolean, onSearch: () -> Unit, onCloseSearch: () -> Unit) {
    val p = cinemaPalette()
    Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (page == LibraryPage.SEARCH) CinemaIconButton(CinemaSymbol.BACK, Words.back(), onCloseSearch, Modifier.testTag("search_back"))
        AmarWordmark(p.text, Modifier.weight(1f).testTag("app_brand"), 22.sp)
        if (searchable) CinemaIconButton(CinemaSymbol.SEARCH, LibraryPage.SEARCH.label(), onSearch, Modifier.testTag(LibraryPage.SEARCH.tag), selected = page == LibraryPage.SEARCH, quiet = false)
        else Spacer(Modifier.height(44.dp))
    }
}

/** The bar along the bottom that moves between the pages. */
@Composable
internal fun LibraryNavigation(page: LibraryPage, onPage: (LibraryPage) -> Unit) {
    val p = cinemaPalette()
    HorizontalDivider(color = p.outline.copy(alpha = .2f))
    Row(Modifier.fillMaxWidth().background(p.panel).padding(horizontal = 32.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LibraryPage.entries.filter { it != LibraryPage.SEARCH }.forEach { each ->
            val chosen = each == page
            CinemaTarget({ onPage(each) }, Modifier.weight(1f).testTag(each.tag).semantics { selected = chosen }, quiet = true) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(3.dp).width(22.dp).clip(RoundedCornerShape(3.dp)).background(if (chosen) p.focus else Color.Transparent))
                    Row(Modifier.heightIn(min = 48.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaIcon(each.symbol, Modifier.size(22.dp), if (chosen) p.focus else p.muted)
                        Text(each.label(), color = if (chosen) p.focus else p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1,
                            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** A page's large title and the line under it, or a way back for a page opened from another. */
@Composable
internal fun PageTitle(title: String, caption: String?, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, backTag: String = "series_back", end: @Composable RowScope.() -> Unit = {}) {
    val p = cinemaPalette()
    Row(modifier.fillMaxWidth().padding(horizontal = PagePadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        onBack?.let { CinemaIconButton(CinemaSymbol.BACK, Words.back(), it, Modifier.testTag(backTag), quiet = false) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            caption?.let { Text(it, color = p.muted, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        end()
    }
}

/** The playlist's categories as chips, with a button that opens them all in a searchable list. */
@Composable
internal fun CategoryChips(categories: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    val p = cinemaPalette()
    var choosing by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f).wheelSideways(list).testTag("category_list"), state = list, contentPadding = PaddingValues(start = PagePadding, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { CinemaChip(Words.allCategories(), selected == null, { onSelect(null) }, Modifier.testTag("category_all")) }
            items(categories, key = { it }) { name -> CinemaChip(named(name), selected == name, { onSelect(name) }, Modifier.testTag("category")) }
        }
        CinemaIconButton(CinemaSymbol.CATEGORIES, Words.browseCategories(), { choosing = true }, Modifier.padding(end = PagePadding).testTag("browse_categories"), tint = p.focus, quiet = false)
    }
    // A category chosen in the list may be far along the row.
    LaunchedEffect(selected, categories) { categories.indexOf(selected).takeIf { it >= 0 }?.let { index -> if (list.layoutInfo.visibleItemsInfo.none { it.index == index + 1 }) list.scrollToItem(index + 1) } }
    if (choosing) CategoryPicker(categories, selected, onSelect = { choosing = false; onSelect(it) }, onDismiss = { choosing = false })
}

/** Every category in a list that can be searched, as on Android: to choose the one to show, or, with [checked], to tick any number. */
@Composable
internal fun CategoryPicker(categories: List<String>, selected: String?, onSelect: (String?) -> Unit, onDismiss: () -> Unit, title: String = Words.allCategories(), checked: Set<String>? = null) {
    var query by remember { mutableStateOf("") }
    val shown = remember(categories, query) { categories.filter { it.contains(query.trim(), ignoreCase = true) } }
    CinemaDialog(title, onDismiss, actions = { CinemaButton(if (checked == null) Words.close() else Words.done(), onDismiss, Modifier.testTag("category_picker_close"), primary = checked != null) }) {
        CinemaField(query, { query = it }, Modifier.fillMaxWidth().testTag("category_search"), hint = Words.findCategory(), icon = CinemaSymbol.SEARCH)
        if (shown.isEmpty()) Text(Words.noCategories(), Modifier.padding(vertical = 24.dp), color = cinemaPalette().muted)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).testTag("category_picker_list"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (query.isBlank() && checked == null) item { CategoryRow(Words.allCategories(), selected == null, "category_pick_all") { onSelect(null) } }
            items(shown, key = { it }) { name -> CategoryRow(named(name), if (checked == null) name == selected else name in checked, "category_pick") { onSelect(name) } }
        }
    }
}

@Composable
private fun CategoryRow(label: String, chosen: Boolean, tag: String, onClick: () -> Unit) {
    val p = cinemaPalette()
    CinemaTarget(onClick, Modifier.fillMaxWidth().testTag(tag).semantics { selected = chosen }, selected = chosen, quiet = true, radius = 12.dp) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = if (chosen) p.focus else p.text, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
            if (chosen) CinemaIcon(CinemaSymbol.CHECK, tint = p.focus)
        }
    }
}

/** Posters (or, with [tiles], channel tiles) under an optional Continue Watching row. */
@Composable
internal fun CatalogueGrid(entries: List<PlaylistEntry>, state: LazyGridState, tiles: Boolean, logos: Boolean, showKind: Boolean, watching: List<Watching>, marks: (PlaylistEntry) -> EntryMarks,
    onOpen: (PlaylistEntry) -> Unit, onFavourite: (PlaylistEntry, Boolean) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        LazyVerticalGrid(GridCells.Adaptive(if (tiles) 180.dp else 150.dp), Modifier.fillMaxSize().testTag("catalogue_grid"), state = state,
            contentPadding = PaddingValues(start = PagePadding, end = PagePadding, top = 6.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(if (tiles) 14.dp else 20.dp)) {
            if (watching.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { ContinueWatching(watching) }
            items(entries) { entry ->
                val mark = marks(entry)
                if (tiles) ChannelTile(entry, mark, logos, { onOpen(entry) }) { onFavourite(entry, it) }
                else PosterCard(entry, mark, showKind, { onOpen(entry) }) { onFavourite(entry, it) }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(4.dp), style = cinemaScrollbar())
    }
}

/** Entries one under another: live channels when Settings says so, and search results. */
@Composable
internal fun CatalogueList(entries: List<PlaylistEntry>, state: LazyListState, logos: Boolean, showKind: Boolean, marks: (PlaylistEntry) -> EntryMarks, onOpen: (PlaylistEntry) -> Unit,
    onFavourite: (PlaylistEntry, Boolean) -> Unit, modifier: Modifier = Modifier, current: PlaylistEntry? = null, sidePadding: androidx.compose.ui.unit.Dp = PagePadding) {
    val p = cinemaPalette()
    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize().testTag("catalogue_list"), state = state, contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 6.dp, bottom = 20.dp)) {
            items(entries) { entry ->
                val mark = marks(entry)
                EntryRow(entry, titleOf(entry), groupOf(entry), mark, "channel", logos || entry.channel.kind == ContentKind.MOVIE || isSeries(entry), entry === current,
                    showKind = showKind, onOpen = { onOpen(entry) }, onFavourite = { onFavourite(entry, it) })
                HorizontalDivider(color = p.outline.copy(alpha = .18f))
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp), style = cinemaScrollbar())
    }
}

/** A series' episodes by season, with Continue for the one watched last when it stopped part way. */
@Composable
internal fun EpisodeList(episodes: List<PlaylistEntry>, season: Int?, current: PlaylistEntry?, marks: PlaylistMarks, keys: Map<PlaylistEntry, String>, state: LazyListState,
    onSeason: (Int) -> Unit, onPlay: (PlaylistEntry) -> Unit, modifier: Modifier = Modifier, onContinue: ((PlaylistEntry, Long) -> Unit)? = null, sidePadding: androidx.compose.ui.unit.Dp = PagePadding) {
    val p = cinemaPalette()
    val seasons = remember(episodes) { episodes.mapNotNull { it.channel.season }.distinct().sorted() }
    val chosen = season?.takeIf { it in seasons } ?: seasons.firstOrNull()
    val shown = remember(episodes, chosen) { episodes.filter { chosen == null || it.channel.season == chosen } }
    val last = remember(episodes, marks, keys) {
        episodes.mapNotNull { episode -> keys[episode]?.let { marks.progress[it] }?.let { episode to it } }.maxByOrNull { it.second.watchedAtMs }
            ?.let { (episode, _) -> keys[episode]?.let(marks::resumeAt)?.let { episode to it } }
    }
    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize().testTag("series"), state = state, contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 6.dp, bottom = 20.dp)) {
            if (onContinue != null && last != null) item {
                val (episode, at) = last
                CinemaButton(Words.continueEpisode(episodeName(episode), clock(at)), { onContinue(episode, at) }, Modifier.padding(bottom = 12.dp).testTag("series_continue"), icon = CinemaSymbol.PLAY, primary = true)
            }
            if (seasons.size > 1) item {
                val chips = rememberLazyListState()
                LazyRow(Modifier.fillMaxWidth().wheelSideways(chips).padding(bottom = 8.dp), state = chips, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons) { number -> CinemaChip(Words.season(number), number == chosen, { onSeason(number) }, Modifier.testTag("season_$number")) }
                }
            }
            items(shown) { episode ->
                EntryRow(episode, episodeName(episode), null, EntryMarks(false, false, progressLabel(episode, keys[episode], marks)), "episode", picture = true, current = episode === current,
                    showKind = false, onOpen = { onPlay(episode) }, onFavourite = {})
                HorizontalDivider(color = p.outline.copy(alpha = .18f))
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp), style = cinemaScrollbar())
    }
}

@Composable
private fun EntryRow(entry: PlaylistEntry, title: String, subtitle: String?, marks: EntryMarks, tag: String, picture: Boolean, current: Boolean, showKind: Boolean,
    onOpen: () -> Unit, onFavourite: (Boolean) -> Unit) {
    val p = cinemaPalette()
    CinemaTarget(onOpen, Modifier.fillMaxWidth().testTag(tag).semantics { selected = current }, selected = current, quiet = true) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (picture) Artwork(entry, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontSize = 15.sp, color = if (current) p.focus else p.text, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, color = p.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (showKind) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(LibrarySection.of(entry).label(), color = p.focus, style = MaterialTheme.typography.labelSmall)
                    Metadata(entry)
                }
            }
            marks.detail?.let { Text(it, Modifier.testTag("${tag}_detail"), color = p.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
            if (marks.canMark) Heart(marks.favourite, onArtwork = false, onFavourite)
        }
    }
}

/** A film or series: its poster with the name over it, the heart on top, and the year and rating below. */
@Composable
private fun PosterCard(entry: PlaylistEntry, marks: EntryMarks, showKind: Boolean, onOpen: () -> Unit, onFavourite: (Boolean) -> Unit) {
    val p = cinemaPalette()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            CinemaTarget(onOpen, Modifier.fillMaxSize().testTag("channel")) {
                Artwork(entry, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Cinema.Night.copy(alpha = .92f)))))
                Text(titleOf(entry), Modifier.align(Alignment.BottomStart).padding(12.dp), color = Cinema.Cream, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (marks.canMark) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { Heart(marks.favourite, onArtwork = true, onFavourite) }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // One line: where it stopped matters more than the year and rating, which its details show too.
            if (marks.detail != null) Text(marks.detail, Modifier.testTag("channel_detail"), color = p.focus, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else {
                Metadata(entry)
                if (showKind) Text(LibrarySection.of(entry).label(), color = p.muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

/** A live channel in the grid: its logo (unless logos are hidden), name and category. */
@Composable
private fun ChannelTile(entry: PlaylistEntry, marks: EntryMarks, logos: Boolean, onOpen: () -> Unit, onFavourite: (Boolean) -> Unit) {
    val p = cinemaPalette()
    Box(Modifier.fillMaxWidth()) {
        CinemaTarget(onOpen, Modifier.fillMaxWidth().testTag("channel")) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (logos) Artwork(entry, Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(10.dp)))
                Text(titleOf(entry), Modifier.padding(top = 2.dp, end = if (logos || !marks.canMark) 0.dp else 40.dp), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                // One line whatever the channel has, so every tile in the row is as tall.
                Text(marks.detail ?: groupOf(entry).orEmpty(), if (marks.detail == null) Modifier else Modifier.testTag("channel_detail"), color = if (marks.detail == null) p.muted else p.focus,
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (marks.canMark) Box(Modifier.align(Alignment.TopEnd).padding(if (logos) 14.dp else 6.dp)) { Heart(marks.favourite, onArtwork = logos, onFavourite) }
    }
}

@Composable
internal fun Heart(favourite: Boolean, onArtwork: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val p = cinemaPalette()
    Box(modifier.clip(CircleShape).background(if (onArtwork) Cinema.Night.copy(alpha = .72f) else Color.Transparent)) {
        CinemaIconButton(if (favourite) CinemaSymbol.FAVOURITE_FILLED else CinemaSymbol.FAVOURITE, if (favourite) Words.removeFavourite() else Words.addFavourite(), { onChange(!favourite) },
            Modifier.testTag("favourite_toggle"), tint = if (favourite) { if (onArtwork) cinemaAccent() else p.focus } else if (onArtwork) Cinema.Cream else p.muted, size = 36.dp, round = true)
    }
}

/** The year and the rating, when the provider gives them. */
@Composable
internal fun Metadata(entry: PlaylistEntry) {
    val p = cinemaPalette()
    entry.channel.year?.let { Text(it.toString(), color = p.muted, fontSize = 12.sp) }
    entry.channel.rating?.takeIf { it > 0 }?.let { rating ->
        val value = String.format(Locale.ROOT, "%.1f", rating)
        Text("★ $value", Modifier.clearAndSetSemantics { contentDescription = Words.rating(value) }, color = p.focus, fontSize = 12.sp)
    }
}

/** What was stopped part way, newest first, with how far it got. */
@Composable
private fun ContinueWatching(items: List<Watching>) {
    val p = cinemaPalette()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp).testTag("continue_watching"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Words.continueWatching(), Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            // A mouse wheel only moves up and down, so the row has buttons when there is more of it.
            if (list.canScrollBackward || list.canScrollForward) {
                fun move(by: Int) { scope.launch { list.animateScrollToItem((list.firstVisibleItemIndex + by).coerceIn(0, items.lastIndex)) } }
                // The row runs from the right in Arabic, and so do its arrows.
                val turn = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 90f else -90f
                CinemaIconButton(CinemaSymbol.CHEVRON_UP, Words.rowEarlier(), { move(-3) }, Modifier.rotate(turn), enabled = list.canScrollBackward, size = 36.dp)
                CinemaIconButton(CinemaSymbol.CHEVRON_UP, Words.rowFurther(), { move(3) }, Modifier.rotate(-turn), enabled = list.canScrollForward, size = 36.dp)
            }
        }
        LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(items) { item ->
                CinemaTarget(item.onOpen, Modifier.width(190.dp).testTag("recent")) {
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Artwork(item.entry, Modifier.fillMaxWidth().height(100.dp).clip(RoundedCornerShape(10.dp)))
                        Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(item.subtitle, item.at).joinToString(" · "), color = p.muted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LeftToRight {
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(if (item.fraction == null) Color.Transparent else p.outline.copy(alpha = .6f))) {
                                item.fraction?.let { Box(Modifier.fillMaxWidth(it).fillMaxHeight().background(p.focus)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Shown in place of a list with nothing in it. */
@Composable
internal fun EmptyPage(symbol: CinemaSymbol, title: String, body: String, modifier: Modifier = Modifier) {
    val p = cinemaPalette()
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(PagePadding).widthIn(max = 440.dp).testTag("empty_view"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CinemaIcon(symbol, Modifier.size(52.dp), p.focus)
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(body, color = p.muted, textAlign = TextAlign.Center)
        }
    }
}

/** A film or series before it opens: its poster, details, Play (or View episodes) and the heart. */
@Composable
internal fun DetailDialog(entry: PlaylistEntry, marks: EntryMarks, onOpen: () -> Unit, onFavourite: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val p = cinemaPalette()
    CinemaDialog(titleOf(entry), onDismiss, width = 600.dp, actions = {
        if (marks.canMark) CinemaButton(if (marks.favourite) Words.removeFavourite() else Words.addFavourite(), { onFavourite(!marks.favourite) }, Modifier.testTag("detail_favourite"),
            icon = if (marks.favourite) CinemaSymbol.FAVOURITE_FILLED else CinemaSymbol.FAVOURITE)
        Spacer(Modifier.weight(1f))
        CinemaButton(Words.close(), onDismiss, Modifier.testTag("detail_close"))
        CinemaButton(if (isSeries(entry)) Words.viewEpisodes() else Words.play(), onOpen, Modifier.testTag("detail_play"), icon = CinemaSymbol.PLAY, primary = true)
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Artwork(entry, Modifier.width(180.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Metadata(entry) }
                groupOf(entry)?.let { Text(it, color = p.muted) }
                marks.detail?.let { Text(it, color = p.focus, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** A thin bar in the theme's colours. */
@Composable
internal fun cinemaScrollbar(): ScrollbarStyle = cinemaPalette().let { p ->
    ScrollbarStyle(minimalHeight = 40.dp, thickness = 6.dp, shape = CircleShape, hoverDurationMillis = 200, unhoverColor = p.outline.copy(alpha = .4f), hoverColor = p.focus)
}

/** Lets the mouse wheel move a row sideways while the pointer is on it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.wheelSideways(state: ScrollableState): Modifier = onPointerEvent(PointerEventType.Scroll) { event ->
    val change = event.changes.firstOrNull() ?: return@onPointerEvent
    if (change.scrollDelta.y != 0f && state.dispatchRawDelta(change.scrollDelta.y * 60f) != 0f) change.consume()
}

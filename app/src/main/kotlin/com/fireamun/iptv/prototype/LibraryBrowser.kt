package com.fireamun.iptv.prototype

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.fireamun.iptv.core.designsystem.*
import com.fireamun.iptv.core.model.*
import com.fireamun.iptv.core.data.ProgressReference
import com.fireamun.iptv.ui.mobile.CinemaTheme
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

internal fun LibraryTab.tag() = "nav_" + when (this) {
    LibraryTab.HOME -> "home"
    LibraryTab.LIVE -> "live"; LibraryTab.MOVIES -> "movies"; LibraryTab.SERIES -> "series"
    LibraryTab.SETTINGS -> "settings"; LibraryTab.FAVOURITES -> "favourites"; LibraryTab.SEARCH -> "search"
}
internal val LoadedCatalogueItems = SemanticsPropertyKey<Int>("LoadedCatalogueItems")
internal val ArtworkLoaded = SemanticsPropertyKey<Boolean>("ArtworkLoaded")
internal val LocalBrowserTv = staticCompositionLocalOf { false }
// Foundation clickable uses touch-mode-dependent focus. TV targets must always accept remote focus.
@Composable private fun Modifier.tvFocus(): Modifier = if (LocalBrowserTv.current) focusProperties { canFocus = true } else this
internal fun LibraryTab.label() = when (this) {
    LibraryTab.HOME -> R.string.nav_home
    LibraryTab.LIVE -> R.string.nav_live; LibraryTab.MOVIES -> R.string.nav_movies; LibraryTab.SERIES -> R.string.nav_series
    LibraryTab.SETTINGS -> R.string.nav_settings; LibraryTab.FAVOURITES -> R.string.nav_favourites; LibraryTab.SEARCH -> R.string.nav_search
}

@Composable
internal fun LibraryBrowser(state: LibraryState, items: LazyPagingItems<Channel>, television: Boolean, imageLoader: ImageLoader,
    onTab: (LibraryTab) -> Unit, onQuery: (String) -> Unit, onCategory: (String?) -> Unit, onPlay: (Int) -> Unit,
    onFavourite: (Channel) -> Unit, onBack: () -> Unit, onCloseSearch: () -> Unit,
    watch: ContinueWatchingState = ContinueWatchingState(), onRecent: (ProgressReference) -> Unit = {}, onSearchIn: (ContentKind?) -> Unit = {}, settings: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBrowserTv provides television) {
      CinemaTheme {
        val p = cinemaPalette()
        val pages = rememberSaveableStateHolder()
        val navigationFocus = remember { LibraryTab.entries.associateWith { FocusRequester() } }
        val wideTv = television && LocalConfiguration.current.screenWidthDp >= 600
        var navigationFocused by remember { mutableStateOf(false) }
        var topBarFocused by remember { mutableStateOf(false) }
        var externalFocusEpoch by remember { mutableLongStateOf(0) }
        BackHandler(enabled = television && !state.canGoBack && state.tab != LibraryTab.SETTINGS && !navigationFocused && !topBarFocused) { navigationFocus.getValue(state.tab).requestFocus() }
        Surface(Modifier.fillMaxSize(), color = p.background, contentColor = p.text) {
         Column(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.safeDrawingPadding().consumeWindowInsets(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().onFocusChanged { topBarFocused = it.hasFocus }.padding(horizontal = if (television) 36.dp else 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.tab == LibraryTab.SEARCH && !state.canGoBack) {
                    val back = stringResource(R.string.browse_back)
                    BrowserTarget(onCloseSearch, Modifier.size(48.dp).testTag("search_back").semantics { contentDescription = back }, quiet = true) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CinemaIcon(CinemaSymbol.BACK, tint = p.text) }
                    }
                }
                Box(Modifier.weight(1f)) { AmarWordmark(p.text, Modifier.testTag("app_brand"), 20.sp) }
                val searchLabel = stringResource(R.string.nav_search)
                BrowserTarget({ onTab(LibraryTab.SEARCH) }, Modifier.size(48.dp).focusRequester(navigationFocus.getValue(LibraryTab.SEARCH)).testTag("nav_search")
                    .semantics { selected = state.tab == LibraryTab.SEARCH; contentDescription = searchLabel }, selected = state.tab == LibraryTab.SEARCH, onFocused = { externalFocusEpoch++ }, quiet = true) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { NavIcon(LibraryTab.SEARCH, Modifier.size(24.dp), state.tab == LibraryTab.SEARCH) }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (state.tab == LibraryTab.SETTINGS) settings()
                else pages.FreshPage("${state.activeSourceId}:${state.catalogueGeneration}:${state.tab}:${state.canGoBack}") {
                    if (state.tab == LibraryTab.HOME && !state.canGoBack) HomePage(state, watch, imageLoader, onTab, onRecent)
                    else ContentBrowser(state, items, television, imageLoader, onTab, onQuery, onCategory, onPlay, onFavourite, onBack, watch, onRecent, externalFocusEpoch, onSearchIn)
                }
            }
            HorizontalDivider(color = p.outline.copy(alpha = .2f))
            Row(Modifier.fillMaxWidth().onFocusChanged { navigationFocused = it.hasFocus }.background(p.panel).padding(horizontal = if (television) 32.dp else 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(if (television) 8.dp else 2.dp)) {
                (listOf(LibraryTab.LIVE, LibraryTab.MOVIES, LibraryTab.SERIES, LibraryTab.FAVOURITES, LibraryTab.SETTINGS).let { if (television) it else listOf(LibraryTab.HOME) + it }).forEach { tab ->
                    val selected = state.tab == tab
                    val label = stringResource(tab.label())
                    BrowserTarget(onClick = { onTab(tab) }, modifier = Modifier.weight(1f).focusRequester(navigationFocus.getValue(tab)).testTag(tab.tag()).semantics { this.selected = selected }, onFocused = { externalFocusEpoch++ }, quiet = true) {
                        Column(Modifier.fillMaxWidth().heightIn(min = if (television) 52.dp else 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.height(3.dp).width(22.dp).clip(RoundedCornerShape(3.dp)).background(if (selected) p.focus else androidx.compose.ui.graphics.Color.Transparent))
                            if (wideTv) Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NavIcon(tab, Modifier.size(22.dp), selected)
                                Text(label, color = if (selected) p.focus else p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            } else Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                NavIcon(tab, Modifier.size(22.dp), selected)
                                Text(label, color = if (selected) p.focus else p.muted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = if (television) 2 else 1,
                                    // Six names share a narrow phone: a long one shrinks a little rather than breaking in the middle.
                                    autoSize = if (television) null else TextAutoSize.StepBased(7.sp, 11.sp, .25.sp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                }
            }
         }
        }
      }
    }
}

/**
 * Shows [content] as [page], keeping its saved state, with new nodes for each page.
 *
 * `SaveableStateProvider` alone reuses the previous page's nodes when the page changes (it is `ReusableContent`):
 * each node is reset, detached and attached again. On TV, focus comes back to the channel row it left when a dialog
 * closes, and adding a playlist from the phone switches the page in that same frame. The row's focusable had just
 * launched its bring-into-view; the reset cancels that coroutine, and Compose's test clock still resumes it on the
 * reattached row, so the list queues a request from a cancelled caller. Foundation (1.11, 1.12) then throws
 * `IllegalStateException: uncancelled requests present` the next time that list's scroll animation is cancelled.
 * With new nodes the old row is detached for good and its late request does nothing.
 */
@Composable
internal fun SaveableStateHolder.FreshPage(page: String, content: @Composable () -> Unit) {
    key(page) { SaveableStateProvider(page, content) }
}

@Composable
private fun ContentBrowser(state: LibraryState, items: LazyPagingItems<Channel>, television: Boolean, imageLoader: ImageLoader,
    onTab: (LibraryTab) -> Unit, onQuery: (String) -> Unit, onCategory: (String?) -> Unit, onPlay: (Int) -> Unit, onFavourite: (Channel) -> Unit, onBack: () -> Unit,
    watch: ContinueWatchingState, onRecent: (ProgressReference) -> Unit, externalFocusEpoch: Long, onSearchIn: (ContentKind?) -> Unit) {
    val p = cinemaPalette()
    val lockedCategories = LocalLockedCategories.current
    var detail by remember { mutableStateOf<Channel?>(null) }
    var scheduleFor by remember { mutableStateOf<Channel?>(null) }
    val scheduleAvailable = LocalGuideSchedule.current != null
    var lastFocusedId by rememberSaveable { mutableStateOf<Int?>(null) }
    var searchHasFocus by remember { mutableStateOf(false) }
    var choosingCategory by remember { mutableStateOf(false) }
    var restoreCategoryFocus by remember { mutableStateOf(false) }
    var categoryRowHasFocus by remember { mutableStateOf(false) }
    var lastRecentDigest by rememberSaveable { mutableStateOf<String?>(null) }
    var lastRecentIndex by rememberSaveable { mutableIntStateOf(0) }
    var restorePending by remember { mutableStateOf(true) }
    var initialExternalEpoch by remember { mutableLongStateOf(externalFocusEpoch) }
    val latestExternalEpoch by rememberUpdatedState(externalFocusEpoch)
    var focusBaselineReady by remember { mutableStateOf(!television) }
    var userMoved by remember { mutableStateOf(false) }
    val padding = if (television) 36.dp else 20.dp
    val grid = rememberLazyGridState()
    val list = rememberLazyListState()
    val recentList = rememberLazyListState()
    val recentFocus = remember { FocusRequester() }
    val entryFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val categoryFocus = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    val keyboard = LocalSoftwareKeyboardController.current
    // Search opened from Movies or Series shows its films and series as posters, as on their own tabs.
    val searchingPosters = state.tab == LibraryTab.SEARCH && state.searchKind in setOf(ContentKind.MOVIE, ContentKind.SERIES)
    val posters = !state.canGoBack && (state.tab in setOf(LibraryTab.MOVIES, LibraryTab.SERIES, LibraryTab.FAVOURITES) || searchingPosters)
    val display = LocalDisplayChoices.current
    val liveGrid = !state.canGoBack && state.tab == LibraryTab.LIVE && display.liveLayout == LiveLayout.GRID
    val useGrid = posters || liveGrid
    val historyKind = when (state.tab) { LibraryTab.MOVIES -> ContentKind.MOVIE; LibraryTab.SERIES -> ContentKind.EPISODE; else -> null }
    val historyContext = historyKind != null && !state.canGoBack && state.query.isEmpty() && state.category == null && state.activeSourceId != null
    val recentItems = if (historyContext && watch.sourceId == state.activeSourceId && watch.kind == historyKind)
        watch.items.filter { it.reference.sourceId == state.activeSourceId && it.kind == historyKind }.take(20) else emptyList()
    val headerCount = if (recentItems.isNotEmpty()) 1 else 0
    val visibleStart = if (useGrid) (grid.firstVisibleItemIndex - headerCount).coerceAtLeast(0) else list.firstVisibleItemIndex
    val selectedIndex = items.itemSnapshotList.items.indexOfFirst { it.id == (lastFocusedId ?: state.selectedId) }
    val targetIndex = if (selectedIndex >= 0) selectedIndex else visibleStart.coerceAtMost((items.itemCount - 1).coerceAtLeast(0))
    val recentTarget = recentItems.indexOfFirst { it.reference.refDigest == lastRecentDigest }.takeIf { it >= 0 }
        ?: lastRecentIndex.coerceIn(0, (recentItems.size - 1).coerceAtLeast(0))
    val focusKind = if (state.canGoBack) ContentKind.EPISODE else when (state.tab) {
        LibraryTab.LIVE -> ContentKind.LIVE
        LibraryTab.MOVIES -> ContentKind.MOVIE
        LibraryTab.SERIES -> ContentKind.SERIES
        else -> null
    }
    fun catalogueReadyForFocus(): Boolean {
        val loaded = items.itemSnapshotList.items
        return loaded.isNotEmpty() && loaded.all { matchesKind(it.kind, focusKind) }
    }
    LaunchedEffect(window.isWindowFocused) {
        if (television && window.isWindowFocused && !focusBaselineReady) {
            // Removing Settings can give native fallback focus to navigation during layout.
            // Establish ownership after that frame; later navigation still cancels restoration.
            withFrameNanos { }
            initialExternalEpoch = latestExternalEpoch
            focusBaselineReady = true
        }
    }
    LaunchedEffect(historyContext, watch.sourceId, watch.loading, headerCount) {
        if (!television && restorePending) {
            if (historyContext && (watch.sourceId != state.activeSourceId || watch.loading)) return@LaunchedEffect
            restorePending = false
            // Stable catalogue keys otherwise keep the old first poster above a newly inserted header.
            // Only reveal initial history at the top, or return to the row that launched playback.
            if (headerCount == 1 && (lastRecentDigest != null || (lastFocusedId == null &&
                    grid.firstVisibleItemIndex <= 1 && grid.firstVisibleItemScrollOffset == 0 && !grid.isScrollInProgress))) {
                grid.scrollToItem(0)
                recentList.scrollToItem(recentTarget)
            }
        }
    }
    LaunchedEffect(state.tab, state.activeSourceId, state.canGoBack, window.isWindowFocused, items.loadState.refresh, items.itemSnapshotList.items.firstOrNull()?.id,
        choosingCategory, watch.loading, recentItems.map { it.reference.refDigest }, externalFocusEpoch, focusBaselineReady) {
        // Each wait for a frame is followed by ensureActive(): a new playlist or tab can cancel this effect in the
        // frame that ends the wait, and a focus request from a cancelled effect leaves a dead bring-into-view request
        // behind (see bringIntoViewAfterFrame).
        if (television && window.isWindowFocused && focusBaselineReady && !choosingCategory && !categoryRowHasFocus) {
            if (restoreCategoryFocus && state.categories.isNotEmpty() && !state.canGoBack) {
                withFrameNanos { }; ensureActive()
                if (!categoryRowHasFocus) categoryFocus.requestFocus()
            }
            else if (!restorePending || userMoved || externalFocusEpoch != initialExternalEpoch) { restorePending = false }
            else if (state.tab == LibraryTab.SEARCH && !state.canGoBack && (lastFocusedId == null || searchHasFocus)) {
                withFrameNanos { }; ensureActive()
                if (!categoryRowHasFocus && !userMoved && externalFocusEpoch == initialExternalEpoch) { restorePending = false; searchFocus.requestFocus() }
            }
            else if (historyContext && (watch.sourceId != state.activeSourceId || watch.loading)) { /* Wait for current source history, without stealing later user focus. */ }
            else if (recentItems.isNotEmpty() && (lastRecentDigest != null || lastFocusedId == null)) {
                grid.scrollToItem(0)
                recentList.scrollToItem(recentTarget)
                withFrameNanos { }; ensureActive()
                if (!categoryRowHasFocus && !userMoved && externalFocusEpoch == initialExternalEpoch) { restorePending = false; recentFocus.requestFocus() }
            }
            else if (state.entryCount > 0) {
                // Paging can retain the outgoing tab's snapshot until the new page arrives.
                // Do not spend this context's one restoration on that incompatible content.
                snapshotFlow { catalogueReadyForFocus() || items.loadState.refresh is LoadState.Error }.first { it }
                if (categoryRowHasFocus || userMoved || externalFocusEpoch != initialExternalEpoch) { restorePending = false; return@LaunchedEffect }
                if (catalogueReadyForFocus()) {
                    val index = items.itemSnapshotList.items.indexOfFirst { it.id == (lastFocusedId ?: state.selectedId) }.takeIf { it >= 0 }
                        ?: visibleStart.coerceAtMost(items.itemCount - 1)
                    if (useGrid) grid.scrollToItem(index + headerCount) else list.scrollToItem(index)
                }
                withFrameNanos { }; ensureActive()
                if (catalogueReadyForFocus() && !categoryRowHasFocus && !userMoved && externalFocusEpoch == initialExternalEpoch) { restorePending = false; entryFocus.requestFocus() }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = padding, end = padding, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.canGoBack) TextButton(onClick = onBack, modifier = Modifier.tvFocus().testTag("library_back")) { Text(stringResource(R.string.browse_back), color = p.focus) }
            Text(state.collectionTitle ?: stringResource(state.tab.label()), fontSize = if (television) 32.sp else 28.sp, lineHeight = if (television) 40.sp else 36.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!state.canGoBack) Text(stringResource(when (state.tab) {
                LibraryTab.LIVE -> R.string.browse_live_caption; LibraryTab.MOVIES -> R.string.browse_movies_caption
                LibraryTab.SERIES -> R.string.browse_series_caption; LibraryTab.FAVOURITES -> R.string.browse_favourites_caption; else -> R.string.browse_search_caption
            }), color = p.muted, fontSize = 14.sp, lineHeight = 21.sp)
            if (state.tab == LibraryTab.SEARCH && !state.canGoBack) OutlinedTextField(state.query, onQuery, singleLine = true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).focusRequester(searchFocus).onFocusChanged { searchHasFocus = it.isFocused; if (it.isFocused) restoreCategoryFocus = false }.remoteTyping(state.query, onQuery).testTag("catalogue_search"),
                placeholder = { Text(stringResource(R.string.browse_search_hint)) }, leadingIcon = { CinemaIcon(CinemaSymbol.SEARCH, tint = p.muted) }, shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = p.panel, unfocusedContainerColor = p.panel, focusedBorderColor = p.focus, unfocusedBorderColor = p.outline.copy(alpha = .45f), cursorColor = p.focus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }))
            // Opened from Movies, Search looks through films; Everything or another kind widens or moves it.
            if (state.tab == LibraryTab.SEARCH && !state.canGoBack) LazyRow(Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) { userMoved = true; restoreCategoryFocus = false } }.testTag("search_kinds"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(null, ContentKind.LIVE, ContentKind.MOVIE, ContentKind.SERIES), key = { it?.name ?: "ALL" }) { kind ->
                    FilterChip(selected = state.searchKind == kind, onClick = { onSearchIn(kind) }, modifier = Modifier.tvFocus().testTag("search_in_${kind?.name?.lowercase() ?: "all"}"),
                        label = { Text(stringResource(when (kind) { null -> R.string.browse_search_everything; ContentKind.LIVE -> R.string.nav_live; ContentKind.MOVIE -> R.string.nav_movies; else -> R.string.nav_series })) })
                }
            }
            if (state.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.error != null) Text(stringResource(R.string.browse_failed), color = p.error, modifier = Modifier.testTag("import_error"))
        }
        // Paging/window updates may finish after the user has moved to a chip.
        // Preserve that deliberate focus instead of replaying an earlier restoration.
        if (state.categories.isNotEmpty() && !state.canGoBack) Row(Modifier.fillMaxWidth().onFocusChanged { categoryRowHasFocus = it.hasFocus; if (it.hasFocus) userMoved = true }.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f).testTag("category_list"), contentPadding = PaddingValues(start = padding, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = state.category == null, onClick = { restoreCategoryFocus = false; onCategory(null) }, label = { Text(stringResource(R.string.browse_all_categories)) }, modifier = Modifier.tvFocus().testTag("category_all")) }
                items(state.categories, key = { it }) { category -> FilterChip(selected = state.category == category, onClick = { restoreCategoryFocus = false; onCategory(category) }, modifier = Modifier.tvFocus(), label = { Text(if (category in lockedCategories) "$category · ${stringResource(com.fireamun.iptv.core.designsystem.R.string.parental_locked)}" else category, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) }) }
            }
            val categoryLabel = stringResource(R.string.browse_categories)
            BrowserTarget({ keyboard?.hide(); restoreCategoryFocus = false; choosingCategory = true }, Modifier.padding(end = padding).size(48.dp).focusRequester(categoryFocus).testTag("browse_categories").semantics { contentDescription = categoryLabel }) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CinemaIcon(CinemaSymbol.CATEGORIES, tint = p.focus) }
            }
        }
        if (items.itemCount == 0 && headerCount == 0) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(Modifier.padding(padding).widthIn(max = 440.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (items.loadState.refresh is LoadState.Loading) { CircularProgressIndicator(); Text(stringResource(R.string.browse_loading)) }
                    else {
                        NavIcon(if (state.tab == LibraryTab.FAVOURITES) LibraryTab.FAVOURITES else state.tab, Modifier.size(52.dp), true)
                        Text(stringResource(if (state.entryCount == 0) R.string.browse_no_source else if (state.tab == LibraryTab.FAVOURITES) R.string.browse_no_favourites else R.string.browse_empty), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(if (state.entryCount == 0) R.string.browse_no_source_body else if (state.tab == LibraryTab.FAVOURITES) R.string.browse_no_favourites_body else R.string.browse_empty_body), color = p.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        if (items.loadState.refresh is LoadState.Error) Button(onClick = { items.retry() }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.browse_retry)) }
                        if (state.entryCount == 0) Button(onClick = { onTab(LibraryTab.SETTINGS) }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.nav_settings)) }
                    }
                }
            }
        } else if (useGrid) {
            LazyVerticalGrid(columns = GridCells.Adaptive(if (liveGrid) (if (television) 180.dp else 150.dp) else if (television) 128.dp else 145.dp), state = grid, modifier = Modifier.weight(1f).testTag("catalogue_grid").semantics { this[LoadedCatalogueItems] = items.itemCount },
                contentPadding = PaddingValues(start = padding, end = padding, bottom = 20.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (headerCount == 1) item(key = "continue_watching_header", span = { GridItemSpan(maxLineSpan) }) {
                    ContinueWatchingRow(recentItems, watch.loading, imageLoader, recentList, recentTarget, recentFocus,
                        onPlay = { item -> lastRecentDigest = item.reference.refDigest; lastFocusedId = item.rootItemId; onRecent(item.reference) },
                        onFocused = { item, index -> restoreCategoryFocus = false; lastRecentDigest = item.reference.refDigest; lastRecentIndex = index; lastFocusedId = item.rootItemId })
                }
                items(items.itemCount, key = items.itemKey { it.id }) { index -> items[index]?.let { channel ->
                    if (liveGrid) LiveTile(channel, state, imageLoader, display.liveLogos, Modifier.then(if (index == targetIndex) Modifier.focusRequester(entryFocus) else Modifier),
                        onClick = { keyboard?.hide(); lastFocusedId = channel.id; onPlay(channel.id) }, onFavourite = { restoreCategoryFocus = false; onFavourite(channel) },
                        onFocused = { userMoved = true; restoreCategoryFocus = false; lastFocusedId = channel.id })
                    else PosterCard(channel, state, imageLoader, Modifier.then(if (index == targetIndex) Modifier.focusRequester(entryFocus) else Modifier),
                        onClick = { keyboard?.hide(); lastRecentDigest = null; lastFocusedId = channel.id; if (channel.kind in setOf(ContentKind.MOVIE, ContentKind.SERIES)) detail = channel else onPlay(channel.id) }, onFavourite = { restoreCategoryFocus = false; onFavourite(channel) }, onFocused = { userMoved = true; restoreCategoryFocus = false; lastRecentDigest = null; lastFocusedId = channel.id })
                } }
                if (items.loadState.append is LoadState.Error) item(span = { GridItemSpan(maxLineSpan) }) { TextButton(onClick = { items.retry() }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.browse_retry)) } }
            }
        } else {
            LazyColumn(state = list, modifier = Modifier.weight(1f).testTag("catalogue_list"), contentPadding = PaddingValues(start = padding, end = padding, bottom = 20.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items.itemCount, key = items.itemKey { it.id }) { index -> items[index]?.let { channel ->
                    BrowserTarget({ keyboard?.hide(); lastFocusedId = channel.id; if (!state.canGoBack && channel.kind in setOf(ContentKind.MOVIE, ContentKind.SERIES)) detail = channel else onPlay(channel.id) }, Modifier.fillMaxWidth().then(if (index == targetIndex) Modifier.focusRequester(entryFocus) else Modifier).testTag("channel_${channel.id}"), onFocused = { userMoved = true; restoreCategoryFocus = false; lastFocusedId = channel.id }, quiet = true) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (display.liveLogos || channel.kind !in setOf(ContentKind.LIVE, ContentKind.UNKNOWN)) Artwork(channel, state, imageLoader, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(channel.title ?: stringResource(R.string.browse_entry, channel.id + 1), fontSize = if (television) 17.sp else 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                                channel.group?.let { Text(it, color = p.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                channel.guide?.let { GuideLines(it, channel.id) }
                                if (state.tab == LibraryTab.SEARCH && !state.canGoBack && state.searchKind == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(when (channel.kind) { ContentKind.MOVIE -> R.string.nav_movies; ContentKind.SERIES -> R.string.nav_series; else -> R.string.nav_live }), color = p.focus, style = MaterialTheme.typography.labelSmall)
                                    Metadata(channel)
                                }
                                if (channel.kind == ContentKind.EPISODE && channel.season != null && channel.episode != null) Text(stringResource(R.string.browse_episode, channel.season!!, channel.episode!!), color = p.muted, style = MaterialTheme.typography.bodySmall)
                            }
                            if (channel.guide != null && scheduleAvailable) GuideButton(channel, onClick = { keyboard?.hide(); lastFocusedId = channel.id; scheduleFor = channel },
                                onFocused = { userMoved = true; restoreCategoryFocus = false; lastFocusedId = channel.id })
                            if (!state.canGoBack) FavouriteButton(channel, onClick = { restoreCategoryFocus = false; onFavourite(channel) }, onFocused = { userMoved = true; restoreCategoryFocus = false; lastFocusedId = channel.id })
                        }
                    }
                    HorizontalDivider(color = p.outline.copy(alpha = .18f))
                } }
                if (items.loadState.append is LoadState.Error) item { TextButton(onClick = { items.retry() }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.browse_retry)) } }
            }
        }
    }
    if (choosingCategory) CategoryPicker(state.categories, state.category, television,
        onSelect = { category -> choosingCategory = false; restoreCategoryFocus = true; onCategory(category) },
        onDismiss = { choosingCategory = false; restoreCategoryFocus = true }, locked = lockedCategories)
    scheduleFor?.let { channel ->
        ScheduleDialog(channel, television, onPlay = { scheduleFor = null; onPlay(channel.id) }, onDismiss = { scheduleFor = null })
    }
    detail?.let { channel ->
        val playFocus = remember { FocusRequester() }
        Dialog(onDismissRequest = { detail = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val dialogWindow = LocalWindowInfo.current
            BoxWithConstraints(Modifier.fillMaxWidth().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.Center) {
                Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = minOf(maxHeight, 620.dp)), shape = RoundedCornerShape(22.dp), color = p.panel, contentColor = p.text) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(channel.title ?: stringResource(R.string.browse_entry, channel.id + 1), Modifier.weight(1f), fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, maxLines = 3)
                            val closeLabel = stringResource(R.string.browse_close)
                            IconButton(onClick = { detail = null }, modifier = Modifier.size(48.dp).tvFocus().semantics { contentDescription = closeLabel }) { CinemaIcon(CinemaSymbol.CLOSE, tint = p.muted) }
                        }
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Artwork(channel, state, imageLoader, Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)))
                            Metadata(channel)
                            channel.group?.let { Text(it, color = p.muted) }
                        }
                        Button(onClick = { detail = null; onPlay(channel.id) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).tvFocus().focusRequester(playFocus).testTag("detail_play")) { Text(stringResource(if (channel.kind == ContentKind.SERIES) R.string.browse_episodes else R.string.browse_play), fontWeight = FontWeight.Bold) }
                        OutlinedButton(onClick = { detail = null; restoreCategoryFocus = false; onFavourite(channel) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).tvFocus().testTag("detail_favourite")) {
                            CinemaIcon(if (channel.favourite) CinemaSymbol.FAVOURITE_FILLED else CinemaSymbol.FAVOURITE, Modifier.size(20.dp), p.focus)
                            Spacer(Modifier.width(8.dp)); Text(stringResource(if (channel.favourite) R.string.browse_remove_favourite else R.string.browse_add_favourite), color = p.text)
                        }
                    }
                }
            }
            LaunchedEffect(dialogWindow.isWindowFocused) { if (television && dialogWindow.isWindowFocused) { withFrameNanos { }; playFocus.requestFocus() } }
        }
    }
}

@Composable
internal fun BrowserTarget(onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, onFocused: () -> Unit = {}, quiet: Boolean = false, enabled: Boolean = true, content: @Composable () -> Unit) {
    val p = cinemaPalette()
    var focused by remember { mutableStateOf(false) }
    Box(modifier.tvFocus().onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }.clip(RoundedCornerShape(14.dp))
        .background(if (focused) p.raised else if (selected) p.focus.copy(alpha = .10f) else if (quiet) androidx.compose.ui.graphics.Color.Transparent else p.panel)
        .border(if (focused) 2.dp else if (quiet) 0.dp else 1.dp, if (focused) p.focus else if (quiet) androidx.compose.ui.graphics.Color.Transparent else p.outline.copy(alpha = .2f), RoundedCornerShape(14.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)) { content() }
}
@Composable
private fun PosterCard(channel: Channel, state: LibraryState, imageLoader: ImageLoader, modifier: Modifier, onClick: () -> Unit, onFavourite: () -> Unit, onFocused: () -> Unit) {
    val p = cinemaPalette()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            BrowserTarget(onClick, modifier.fillMaxSize().testTag("channel_${channel.id}"), onFocused = onFocused) {
                Artwork(channel, state, imageLoader, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(74.dp).background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, Cinema.Night.copy(alpha = .88f)))))
                Text(channel.title ?: stringResource(R.string.browse_entry, channel.id + 1), Modifier.align(Alignment.BottomStart).padding(12.dp), color = Cinema.Cream, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(24.dp)).background(Cinema.Night.copy(alpha = .72f))) { FavouriteButton(channel, onFavourite, onArtwork = true, onFocused = onFocused) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Metadata(channel)
            if (state.tab == LibraryTab.FAVOURITES) Text(stringResource(when (channel.kind) { ContentKind.MOVIE -> R.string.nav_movies; ContentKind.SERIES -> R.string.nav_series; else -> R.string.nav_live }), color = p.muted, fontSize = 12.sp, maxLines = 1)
        }
    }
}
/** A live channel in the grid: its logo (unless logos are hidden), name and category. */
@Composable
private fun LiveTile(channel: Channel, state: LibraryState, imageLoader: ImageLoader, logos: Boolean, modifier: Modifier, onClick: () -> Unit, onFavourite: () -> Unit, onFocused: () -> Unit) {
    val p = cinemaPalette()
    val television = LocalBrowserTv.current
    Box(Modifier.fillMaxWidth()) {
        BrowserTarget(onClick, modifier.fillMaxWidth().testTag("channel_${channel.id}"), onFocused = onFocused) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (logos) Artwork(channel, state, imageLoader, Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(10.dp)))
                Text(channel.title ?: stringResource(R.string.browse_entry, channel.id + 1), Modifier.padding(end = if (logos) 0.dp else 44.dp),
                    fontSize = if (television) 16.sp else 14.sp, lineHeight = if (television) 21.sp else 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                channel.group?.let { Text(it, color = p.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(24.dp)).background(Cinema.Night.copy(alpha = .72f))) { FavouriteButton(channel, onFavourite, onArtwork = true, onFocused = onFocused) }
    }
}
@Composable private fun Metadata(channel: Channel) {
    val p = cinemaPalette()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        channel.year?.let { Text(it.toString(), color = p.muted, fontSize = 12.sp) }
        channel.rating?.let { rating -> val value = String.format(java.util.Locale.ROOT, "%.1f", rating); val label = stringResource(R.string.browse_rating, value); Text("★ $value", color = p.focus, fontSize = 12.sp, modifier = Modifier.clearAndSetSemantics { contentDescription = label }) }
    }
}
@Composable private fun FavouriteButton(channel: Channel, onClick: () -> Unit, onArtwork: Boolean = false, onFocused: () -> Unit = {}) {
    val p = cinemaPalette()
    val label = stringResource(if (channel.favourite) R.string.browse_remove_favourite else R.string.browse_add_favourite)
    TextButton(onClick = onClick, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).tvFocus().onFocusChanged { if (it.isFocused) onFocused() }.testTag("favourite_${channel.id}").semantics { contentDescription = label }, contentPadding = PaddingValues(8.dp)) {
        CinemaIcon(if (channel.favourite) CinemaSymbol.FAVOURITE_FILLED else CinemaSymbol.FAVOURITE, tint = if (channel.favourite) { if (onArtwork) cinemaAccent() else p.focus } else if (onArtwork) Cinema.Cream else p.muted)
    }
}
@Composable private fun Artwork(channel: Channel, state: LibraryState, imageLoader: ImageLoader, modifier: Modifier) {
    val p = cinemaPalette()
    var loaded by remember(channel.id, state.activeSourceId, state.catalogueGeneration) { mutableStateOf(false) }
    Box(modifier.testTag("artwork_${channel.id}").semantics { this[ArtworkLoaded] = loaded }.background(Brush.linearGradient(listOf(p.raised, p.panel, p.raised))), contentAlignment = Alignment.Center) {
        NavIcon(when (channel.kind) { ContentKind.MOVIE -> LibraryTab.MOVIES; ContentKind.SERIES -> LibraryTab.SERIES; else -> LibraryTab.LIVE }, Modifier.size(32.dp), true)
        if (channel.hasArtwork && state.activeSourceId != null && state.catalogueGeneration != null) AsyncImage(
            model = LibraryArtwork(state.activeSourceId!!, channel.id, state.catalogueGeneration!!), imageLoader = imageLoader, contentDescription = null,
            modifier = Modifier.fillMaxSize(), onSuccess = { loaded = true }, contentScale = if (channel.kind in setOf(ContentKind.LIVE, ContentKind.UNKNOWN)) ContentScale.Fit else ContentScale.Crop)
    }
}
@Composable internal fun NavIcon(tab: LibraryTab, modifier: Modifier, selected: Boolean) {
    val p = cinemaPalette(); val color = if (selected) p.focus else p.muted
    CinemaIcon(when (tab) { LibraryTab.HOME -> CinemaSymbol.HOME; LibraryTab.LIVE -> CinemaSymbol.LIVE; LibraryTab.MOVIES -> CinemaSymbol.MOVIES; LibraryTab.SERIES -> CinemaSymbol.SERIES; LibraryTab.FAVOURITES -> CinemaSymbol.FAVOURITE; LibraryTab.SETTINGS -> CinemaSymbol.SETTINGS; LibraryTab.SEARCH -> CinemaSymbol.SEARCH }, modifier, color)
}

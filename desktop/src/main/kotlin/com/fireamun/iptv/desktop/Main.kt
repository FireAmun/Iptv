package com.fireamun.iptv.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.WatchProgress
import com.fireamun.iptv.core.designsystem.AmarStartupArt
import com.fireamun.iptv.core.designsystem.CinemaSymbol
import com.fireamun.iptv.core.designsystem.LiveLayout
import com.fireamun.iptv.core.designsystem.LocalAccent
import com.fireamun.iptv.core.designsystem.LocalDarkChoice
import com.fireamun.iptv.core.designsystem.StartPage
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.normalizeSourceName
import com.fireamun.iptv.ui.mobile.CinemaTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

fun main() {
    // Dialogs and menus as their own windows: VLC draws the video in a native window, which would cover anything
    // Compose draws inside the app's window over the video area.
    System.setProperty("compose.layers.type", "WINDOW")
    app()
}

private fun app() = application {
    val state = rememberWindowState(size = DpSize(1280.dp, 800.dp), position = WindowPosition(Alignment.Center))
    // Full screen remembers where the window was, to go back to it.
    var before by remember { mutableStateOf(WindowPlacement.Floating) }
    val fullScreen = state.placement == WindowPlacement.Fullscreen
    fun setFullScreen(on: Boolean) {
        if (on == fullScreen) return
        if (on) { before = state.placement; state.placement = WindowPlacement.Fullscreen } else state.placement = before
    }
    val shortcuts = remember { PlayerShortcuts() }
    val settings = remember { DesktopSettings() }
    // Keys reach the player before any button: Space pauses rather than pressing the button that has focus. Dialogs and
    // menus are windows of their own, so their keys never come here.
    Window(onCloseRequest = ::exitApplication, title = "Amar Iptv", state = state, icon = AppIcon, onPreviewKeyEvent = { event ->
        val down = event.type == KeyEventType.KeyDown
        if (event.type == KeyEventType.KeyUp) shortcuts.released(event.key)
        if (fullScreen && down && event.key == Key.Escape) { setFullScreen(false); true }
        else shortcuts.handle(event.key, down, event.isCtrlPressed, event.isAltPressed, event.isMetaPressed)
    }) {
        val dark = settings.choices.dark ?: isSystemInDarkTheme()
        LaunchedEffect(window, dark) { styleTitleBar(window, dark) }
        LaunchedEffect(window) { window.minimumSize = java.awt.Dimension(860, 600) }
        DesktopApp(settings = settings, openFile = {
            FileDialog(null as Frame?, "Choose a playlist", FileDialog.LOAD).apply { isVisible = true }
                .let { dialog -> dialog.file?.let { File(dialog.directory, it).path } }
        }, fullScreen = fullScreen, onFullScreen = ::setFullScreen, shortcuts = shortcuts, intro = true)
    }
}

/** The Android app's theme with the choices made in Settings: light or dark, highlight colour and text size. */
@Composable
internal fun DesktopTheme(choices: PlayerChoices, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDarkChoice provides choices.dark, LocalAccent provides choices.display.accent,
        LocalDensity provides Density(density.density, density.fontScale * choices.display.textSize.scale)) { CinemaTheme(content) }
}

/** The whole window. With [intro] the app's welcome shows while the saved library opens, as on Android. */
@Composable
fun DesktopApp(
    library: DesktopLibrary = remember { DesktopLibrary() },
    saved: SavedPlaylists = remember { SavedPlaylists() },
    settings: DesktopSettings = remember { DesktopSettings() },
    sleep: SleepTimer = remember { SleepTimer() },
    shortcuts: PlayerShortcuts = remember { PlayerShortcuts() },
    openFile: () -> String?,
    fullScreen: Boolean = false,
    onFullScreen: (Boolean) -> Unit = {},
    intro: Boolean = false,
    player: @Composable (PlaylistEntry, Modifier, Boolean, (Boolean) -> Unit) -> Unit =
        { entry, modifier, full, setFull -> PlayerPane(entry, modifier, full, setFull) },
) = DesktopTheme(settings.choices) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<PlaylistEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    // Until the saved library has been looked at (and the welcome has been seen once).
    var starting by remember { mutableStateOf(intro) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf(LibraryPage.LIVE) }
    // The page Search was opened from, to go back to.
    var beforeSearch by remember { mutableStateOf(LibraryPage.LIVE) }
    var group by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    // A film or series shown before it opens.
    var detail by remember { mutableStateOf<PlaylistEntry?>(null) }
    var selected by remember { mutableStateOf<PlaylistEntry?>(null) }
    // The list the playing channel was chosen from, shown beside the player, and its name.
    var queue by remember { mutableStateOf<Pair<String, List<PlaylistEntry>>?>(null) }
    var unencrypted by remember { mutableStateOf(false) }
    var licences by remember { mutableStateOf(false) }
    var playerOptions by remember { mutableStateOf(false) }
    var directory by remember { mutableStateOf(PlaylistDirectory()) }
    var renaming by remember { mutableStateOf<SavedPlaylist?>(null) }
    var removing by remember { mutableStateOf<SavedPlaylist?>(null) }
    // The saved library could not be read or written; the user may clear it and start again.
    var libraryBroken by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var loggingIn by remember { mutableStateOf(false) }
    // A saved server login being edited, and the saved playlist whose subscription is shown.
    var editingLogin by remember { mutableStateOf<Pair<String, LoginDraft>?>(null) }
    var subscription by remember { mutableStateOf<SavedPlaylist?>(null) }
    // Subscription checks by saved playlist id: in memory for this run only, as on Android.
    val accountChecks = remember { mutableStateMapOf<String, AccountCheck>() }
    val focus = LocalFocusManager.current
    // The open playlist's id in the saved library (null when it could not be saved), its favourites and history.
    var openId by remember { mutableStateOf<String?>(null) }
    var marks by remember { mutableStateOf(PlaylistMarks()) }
    // Whether the Favourites page shows what was watched recently instead.
    var recent by remember { mutableStateOf(false) }
    // Where the open playlist came from when it could not be saved (a saved one is asked from the library).
    var openOrigin by remember { mutableStateOf<PlaylistOrigin?>(null) }
    val keys by produceState(emptyMap(), entries) { value = withContext(Dispatchers.Default) { PlaylistMarks.keysOf(entries) } }
    // A series that is open shows its episodes, loaded from the server when it opens (kept while the playlist is open).
    var series by remember { mutableStateOf<PlaylistEntry?>(null) }
    var episodes by remember { mutableStateOf<List<PlaylistEntry>>(emptyList()) }
    var season by remember { mutableStateOf<Int?>(null) }
    val episodeCache = remember { HashMap<Long, List<PlaylistEntry>>() }
    val episodeKeys = remember(episodes) { PlaylistMarks.keysOf(episodes) }
    // Where the player starts the selected entry, and the entry waiting for "Continue or start over".
    var startAt by remember { mutableStateOf(0L) }
    var starts by remember { mutableStateOf(0) }
    var asking by remember { mutableStateOf<Resume?>(null) }
    // The series the playing episode was started from (its list decides the next episode), the entry that has just
    // ended, and whether its next-episode countdown was cancelled.
    var playingSeries by remember { mutableStateOf<PlaylistEntry?>(null) }
    var finished by remember { mutableStateOf<PlaylistEntry?>(null) }
    var upNextCancelled by remember { mutableStateOf(false) }
    val playingEpisodes = remember(playingSeries, episodes) { playingSeries?.seriesId?.let { episodeCache[it] }.orEmpty() }
    val playingKeys = remember(playingEpisodes) { PlaylistMarks.keysOf(playingEpisodes) }
    // A playlist with nothing for a page shows it empty, as on Android; categories follow the page.
    val sections = remember(entries) { DesktopLibrary.sections(entries) }
    val inPage = remember(entries, page) {
        page.section?.let { section -> if (sections.size == 1 && sections[0].first == section) entries else entries.filter { LibrarySection.of(it) == section } }.orEmpty()
    }
    val groupOrder = settings.choices.groupOrder
    val groups = remember(inPage, groupOrder) { DesktopLibrary.groups(inPage, groupOrder) }
    // Only the Favourites page follows the marks, which change every few seconds while something plays.
    val marked = if (page == LibraryPage.FAVOURITES) remember(entries, recent, marks, keys) { if (recent) recentIn(entries, keys, marks) else favouritesIn(entries, keys, marks) } else null
    val shown = marked ?: remember(entries, inPage, page, group, query) {
        when (page) {
            LibraryPage.FAVOURITES -> emptyList()
            LibraryPage.SEARCH -> DesktopLibrary.browse(entries, null, query)
            LibraryPage.SETTINGS -> emptyList()
            else -> DesktopLibrary.browse(inPage, group, "")
        }
    }
    // Each list keeps its place while the player or another page shows.
    val grids = remember(entries) { HashMap<Any, LazyGridState>() }
    val lists = remember(entries) { HashMap<Any, LazyListState>() }

    fun show(list: List<PlaylistEntry>, cleartext: Boolean, id: String? = null, kept: PlaylistMarks? = PlaylistMarks(), origin: PlaylistOrigin? = null) {
        // A playlist opens on the page chosen in Settings, as on Android; a section it lacks gives way to its first one.
        val start = settings.choices.startPage
        val held = DesktopLibrary.sections(list).map { it.first }
        val wanted = when (start) { StartPage.MOVIES -> LibrarySection.MOVIES; StartPage.SERIES -> LibrarySection.SERIES; else -> LibrarySection.LIVE }
        page = if (start == StartPage.FAVOURITES && list.isNotEmpty()) LibraryPage.FAVOURITES else LibraryPage.of(wanted.takeIf { it in held } ?: held.firstOrNull() ?: wanted)
        recent = false; detail = null; queue = null
        entries = list; group = null; query = ""; selected = null; unencrypted = cleartext
        openId = id; marks = kept ?: PlaylistMarks(); openOrigin = origin
        series = null; episodes = emptyList(); season = null; episodeCache.clear(); asking = null
        playingSeries = null; finished = null
        onFullScreen(false)
        if (kept == null) error = "The favourites and recently watched channels of this playlist could not be read. New ones are saved from now on."
    }
    fun show(loaded: LoadedPlaylist) = show(loaded.entries, loaded.playlist.unencrypted, loaded.playlist.id, loaded.marks)

    // Favourites and history change on screen at once and are written one after another, in the order they were made.
    val markWrites = remember { Channel<Pair<String, (PlaylistMarks) -> PlaylistMarks>>(Channel.UNLIMITED) }
    LaunchedEffect(saved) {
        for ((id, change) in markWrites) {
            try {
                saved.updateMarks(id, change)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "Favourites and recently watched could not be saved on this computer."
            }
        }
    }
    /** Changes the marks of playlist [id]: on screen when it is still the open one, and on disk. */
    fun mark(id: String?, change: (PlaylistMarks) -> PlaylistMarks) {
        if (id == openId) marks = change(marks)
        id?.let { markWrites.trySend(it to change) }
    }
    fun mark(change: (PlaylistMarks) -> PlaylistMarks) = mark(openId, change)
    fun keyOf(entry: PlaylistEntry): String? = keys[entry] ?: episodeKeys[entry] ?: playingKeys[entry]

    /** Plays [entry] from [at]; [root] is the series an episode belongs to, which goes into Recently watched. */
    fun start(entry: PlaylistEntry, at: Long, root: PlaylistEntry? = null) {
        // The keyboard goes to the player: a search box keeps no focus once something plays.
        focus.clearFocus()
        asking = null; startAt = at; selected = entry; starts++
        playingSeries = root?.takeIf(::isSeries); finished = null; upNextCancelled = false
        // The list beside the player opens on the season that plays.
        if (playingSeries != null) entry.channel.season?.let { season = it }
        keyOf(root ?: entry)?.let { key -> mark { it.watched(key) } }
    }
    /** A film or episode stopped part way asks first, as on Android: continue, or start over. */
    fun play(entry: PlaylistEntry, root: PlaylistEntry? = null) {
        val resume = if (tracksProgress(entry)) marks.resumeAt(keyOf(entry)) else null
        if (resume == null) start(entry, 0, root) else asking = Resume(entry, root, resume)
    }
    /** What the player reports about [entry]; kept against the playlist it was started from. */
    fun hooksFor(entry: PlaylistEntry, at: Long): PlaybackHooks {
        val id = openId
        val onEnd = { finished = entry }
        val key = keyOf(entry)?.takeIf { tracksProgress(entry) } ?: return PlaybackHooks(at, onEnd)
        return PlaybackHooks(at, onEnd) { position, length, ended ->
            // As on Android, a position under a second is not kept unless the video ended.
            if (ended || position >= 1_000) mark(id) { it.progressed(key, WatchProgress(position, length.takeIf { it > 0 }, ended, System.currentTimeMillis())) }
        }
    }

    /** The next episode starts where it stopped, if it was watched part way, without asking: the countdown was the question. */
    fun playNext(next: PlaylistEntry) = start(next, (if (tracksProgress(next)) marks.resumeAt(keyOf(next)) else null) ?: 0, playingSeries)

    suspend fun originOfOpen(): PlaylistOrigin = openOrigin ?: openId?.let { saved.origin(it) } ?: throw ImportFailure(ImportError.STORAGE)

    /** Runs [work] with the progress bar, turning failures into the message under the app's name. */
    fun busy(work: suspend () -> Unit) {
        loading = true; error = null
        scope.launch {
            try {
                work()
            } catch (failure: ImportFailure) {
                error = DesktopLibrary.message(failure.code)
            } catch (_: LoginInUse) {
                error = "Another saved playlist already uses this server and user name."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Anything unexpected stays in the window instead of closing the app.
                error = "The playlist could not be opened."
            } finally {
                loading = false
            }
        }
    }

    /**
     * Loads [origin] and saves it (as [name], if given; in place of saved playlist [replacing] when its login was
     * edited); if only the saving fails, the channels still show, with a message.
     */
    suspend fun loadAndSave(origin: PlaylistOrigin, name: String? = null, replacing: String? = null) {
        // An edited login that another saved playlist already has is refused before anything is downloaded.
        replacing?.let { saved.checkLoginFree(origin, it) }
        val list = library.load(origin)
        try {
            val kept = saved.save(origin, list, name, replacing)
            directory = saved.directory()
            libraryBroken = false
            show(kept)
        } catch (failure: ImportFailure) {
            show(list, origin.unencrypted, origin = origin)
            libraryBroken = failure.code == ImportError.STORAGE
            error = "The playlist opened, but it could not be saved on this computer."
        }
    }

    fun open(input: String) = busy { loadAndSave(DesktopLibrary.originOf(input)) }
    fun switchTo(id: String) = busy { show(saved.activate(id)); directory = saved.directory() }
    fun refresh(id: String) = busy { loadAndSave(saved.origin(id)) }
    /** Opens the login form filled in with saved playlist [playlist]'s login. */
    fun editLogin(playlist: SavedPlaylist) = busy {
        val origin = saved.origin(playlist.id) as? PlaylistOrigin.Server ?: throw ImportFailure(ImportError.STORAGE)
        editingLogin = playlist.id to LoginDraft(playlist.name, origin)
    }

    /** Asks saved playlist [id]'s provider for the subscription details; one check at a time per playlist. */
    fun checkAccount(id: String) {
        val before = accountChecks[id] ?: AccountCheck()
        if (before.checking) return
        val asking = before.copy(checking = true, refused = false, failed = false)
        accountChecks[id] = asking
        scope.launch {
            val result = try {
                AccountCheck(account = library.account(saved.origin(id)))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ImportFailure) {
                AccountCheck(refused = failure.code == ImportError.AUTH_FAILED, failed = failure.code != ImportError.AUTH_FAILED)
            } catch (_: Exception) {
                AccountCheck(failed = true)
            }
            // A playlist removed or edited meanwhile (which may have started a newer check) keeps no result from this one.
            if (accountChecks[id] === asking) accountChecks[id] = result.copy(checkedAtMs = System.currentTimeMillis())
        }
    }

    /** Opens a series: its episodes come from the server playlist's login, once per series while the playlist is open. */
    fun openSeries(entry: PlaylistEntry) {
        val seriesId = entry.seriesId ?: return
        series = entry; season = null; episodes = episodeCache[seriesId].orEmpty()
        if (episodeCache.containsKey(seriesId)) return
        loading = true; error = null
        scope.launch {
            try {
                val list = library.episodes(originOfOpen(), seriesId)
                episodeCache[seriesId] = list
                if (series === entry) episodes = list
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ImportFailure) {
                error = if (failure.code == ImportError.NO_CONTENT) "This series has no episodes to play." else DesktopLibrary.message(failure.code)
            } catch (_: Exception) {
                error = "The episodes could not be loaded."
            } finally {
                loading = false
            }
        }
    }
    /** Moves to [next], from its first category; a series that was open is closed. */
    fun go(next: LibraryPage) {
        if (next == LibraryPage.SEARCH && page != LibraryPage.SEARCH) beforeSearch = page
        if (next != page) { group = null; recent = false }
        page = next; series = null
    }
    /** Plays [entry]; the list it was chosen from stays beside the player, except for films. */
    fun playFrom(entry: PlaylistEntry, name: String?, list: List<PlaylistEntry>) {
        queue = name?.takeIf { entry.channel.kind != ContentKind.MOVIE }?.let { it to list.filter { each -> each.channel.kind != ContentKind.MOVIE && !isSeries(each) } }
        play(entry)
    }
    /** A film or series shows its details first, as on Android; anything else plays. */
    fun choose(entry: PlaylistEntry) {
        if (isSeries(entry) || entry.channel.kind == ContentKind.MOVIE) detail = entry
        else playFrom(entry, group ?: if (page == LibraryPage.FAVOURITES && recent) "Recently watched" else page.label, shown)
    }
    fun closePlayer() { selected = null; queue = null; onFullScreen(false) }
    fun marksOf(entry: PlaylistEntry): EntryMarks = keys[entry].let { key -> EntryMarks(key != null && key in marks.favourites, key != null, progressLabel(entry, key, marks)) }
    fun favourite(entry: PlaylistEntry, on: Boolean) { keys[entry]?.let { key -> mark { it.favourite(key, on) } } }

    // The playlist that was open last time comes back from disk, without the network.
    LaunchedEffect(saved) {
        busy {
            // Only an index (or key) that cannot be read offers clearing everything; one damaged playlist can be removed.
            try {
                directory = saved.directory()
            } catch (failure: ImportFailure) {
                libraryBroken = failure.code == ImportError.STORAGE
                throw failure
            }
            saved.restore()?.let(::show)
        }
    }
    // The welcome stays for one bounce of the logo, and for as long as the library takes to open.
    if (starting) LaunchedEffect(Unit) { delay(INTRO_MS); snapshotFlow { loading }.first { !it }; starting = false }

    // When the sleep timer runs out, playback stops and full screen ends, as on Android.
    LaunchedEffect(sleep.endsAt) {
        val left = sleep.remainingMillis() ?: return@LaunchedEffect
        delay(left)
        sleep.cancel()
        closePlayer()
    }
    // Closing the player turns the timer off; changing channel keeps it counting.
    val playing = selected != null
    LaunchedEffect(playing) { if (!playing) sleep.cancel() }

    // What stopped part way in the page's section, newest first; Series also offers the series watched lately.
    val watching = remember(page, group, inPage, marks, keys) {
        if (page.section == null || group != null || marks.recent.isEmpty() && marks.progress.isEmpty()) emptyList() else {
            val stopped = inPage.mapNotNull { entry -> keys[entry]?.takeIf { it in marks.progress && tracksProgress(entry) }?.let { key -> marks.resumeAt(key)?.let { Triple(entry, it, marks.progress.getValue(key)) } } }
                .sortedByDescending { it.third.watchedAtMs }.map { (entry, at, progress) ->
                    Watching(entry, entry.channel.title.orEmpty(), entry.channel.group, clock(at), progress.durationMs?.takeIf { it > 0 }?.let { (at.toFloat() / it).coerceIn(0f, 1f) }) { start(entry, at) }
                }
            val series = if (page != LibraryPage.SERIES) emptyList()
                else recentIn(inPage, keys, marks).filter(::isSeries).map { entry -> Watching(entry, entry.channel.title.orEmpty(), entry.channel.group, null, null) { openSeries(entry) } }
            (stopped + series).take(20)
        }
    }
    val addSource: @Composable () -> Unit = {
        AddSource(address, { address = it }, enabled = !loading, onOpen = { open(address) }, onFile = { openFile()?.let { address = it; open(it) } }, onLogin = { loggingIn = true },
            field = Modifier.typing(shortcuts, "address"))
    }

    val playingNow = selected
    if (playingNow != null) {
        val shownQueue = queue
        val onSeries = playingSeries?.takeIf { playingEpisodes.isNotEmpty() }
        // The list opens at what plays: in its season (after the season chips) or in the list it was chosen from.
        val sideState = remember(shownQueue, onSeries) {
            LazyListState((if (onSeries == null) shownQueue?.second?.indexOf(playingNow) ?: 0 else playingEpisodes.filter { it.channel.season == playingNow.channel.season }.indexOf(playingNow)).coerceAtLeast(0))
        }
        PlayerPage(playingNow,
            playingSeries?.let { listOfNotNull(it.channel.title, playingNow.channel.season?.let { number -> "Season $number" }).joinToString(" · ") } ?: playingNow.channel.group,
            fullScreen, marksOf(playingSeries ?: playingNow), if (onSeries != null) "Episodes" else shownQueue?.first, onBack = ::closePlayer, onFavourite = { favourite(playingSeries ?: playingNow, it) }, onOptions = { playerOptions = true },
            notice = {
                if (!fullScreen) error?.let { Text(it, Modifier.testTag("error"), color = cinemaPalette().error) }
                // At the end of an episode the next one in its series starts after a countdown, unless turned off
                // or cancelled. The card sits under the player: nothing can be drawn over VLC's video window.
                val upNext = playingNow.takeIf { it === finished && settings.choices.autoplayNext && !upNextCancelled }?.let { nextEpisode(playingEpisodes, it) }
                if (upNext != null) {
                    val seconds = rememberUpNextCountdown(upNext) { playNext(upNext) }
                    UpNextCard(upNext, seconds, onPlay = { playNext(upNext) }, onCancel = { upNextCancelled = true }, Modifier.fillMaxWidth())
                }
            },
            side = { place ->
                if (onSeries != null) EpisodeList(playingEpisodes, season, playingNow, marks, playingKeys, sideState, onSeason = { season = it }, onPlay = { play(it, onSeries) }, place, sidePadding = 8.dp)
                else if (shownQueue != null) CatalogueList(shownQueue.second, sideState, settings.choices.display.liveLogos, showKind = false, ::marksOf, onOpen = { play(it) }, onFavourite = ::favourite, place,
                    current = playingNow, sidePadding = 8.dp)
            }) { place ->
            CompositionLocalProvider(
                LocalPlayerSetup provides remember(settings, sleep, shortcuts) { PlayerSetup(settings, sleep, shortcuts) },
                LocalPlayback provides remember(playingNow, startAt, starts) { hooksFor(playingNow, startAt) },
            ) { player(playingNow, place, fullScreen, onFullScreen) }
        }
    } else Surface(Modifier.fillMaxSize(), color = cinemaPalette().background, contentColor = cinemaPalette().text) {
        if (starting) Welcoming()
        else Column(Modifier.fillMaxSize()) {
            LibraryTopBar(page, searchable = entries.isNotEmpty(), onSearch = { go(LibraryPage.SEARCH) }, onCloseSearch = { go(beforeSearch) })
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != null || libraryBroken) Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                error?.let { Text(it, Modifier.weight(1f, fill = false).testTag("error"), color = cinemaPalette().error) }
                if (libraryBroken) CinemaButton("Clear saved playlists", { clearing = true }, Modifier.testTag("library_reset"), enabled = !loading, danger = true)
            }
            val body = Modifier.fillMaxWidth().weight(1f)
            val openedSeries = series
            when {
                page == LibraryPage.SETTINGS -> SettingsPage(settings, directory, unencrypted, enabled = !loading, PlaylistActions(open = { switchTo(it.id) }, refresh = { refresh(it.id) }, rename = { renaming = it },
                    editLogin = { editLogin(it) }, subscription = { subscription = it }, remove = { removing = it }), addSource, onLicences = { licences = true }, body)
                entries.isEmpty() && directory.playlists.isEmpty() -> WelcomePage(body, addSource)
                openedSeries != null -> {
                    PageTitle(openedSeries.channel.title.orEmpty(), openedSeries.channel.group, Modifier.padding(bottom = 12.dp), onBack = { series = null }) {
                        val mark = marksOf(openedSeries)
                        if (mark.canMark) Heart(mark.favourite, onArtwork = false, { favourite(openedSeries, it) })
                    }
                    EpisodeList(episodes, season, null, marks, episodeKeys, lists.getOrPut("series" to openedSeries) { LazyListState() }, onSeason = { season = it }, onPlay = { play(it, openedSeries) }, body,
                        onContinue = { episode, at -> start(episode, at, openedSeries) })
                }
                else -> {
                    val watched = page == LibraryPage.FAVOURITES && recent
                    PageTitle(if (watched) "Recently watched" else page.label, if (watched) "Newest first." else page.caption, Modifier.padding(bottom = 10.dp)) {
                        if (watched && marks.recent.isNotEmpty()) CinemaButton("Clear recently watched", { mark(PlaylistMarks::forgetRecent) }, Modifier.testTag("forget_recent"))
                    }
                    if (page == LibraryPage.SEARCH) {
                        val ready = remember { FocusRequester() }
                        CinemaField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(bottom = 10.dp).focusRequester(ready).typing(shortcuts, "search").testTag("search"),
                            hint = "Search your library", icon = CinemaSymbol.SEARCH)
                        LaunchedEffect(Unit) { ready.requestFocus() }
                    }
                    if (page == LibraryPage.FAVOURITES) Row(Modifier.padding(horizontal = PagePadding).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaChip("Favourites", !recent, { recent = false }, Modifier.testTag("view_favourites"))
                        CinemaChip("Recently watched", recent, { recent = true }, Modifier.testTag("view_recent"))
                    }
                    if (page.section != null && groups.isNotEmpty()) { CategoryChips(groups, group) { group = it }; Spacer(Modifier.height(10.dp)) }
                    val display = settings.choices.display
                    when {
                        shown.isEmpty() && watched -> EmptyPage(CinemaSymbol.GUIDE, "Nothing watched yet", "What you watch from this playlist shows here, newest first.", body)
                        shown.isEmpty() && page == LibraryPage.FAVOURITES -> EmptyPage(CinemaSymbol.FAVOURITE, "Save something you love", "Use the heart on a channel, movie or series to find it here.", body)
                        shown.isEmpty() -> EmptyPage(page.symbol, "Nothing here yet", if (page == LibraryPage.SEARCH) "Try another search." else "Try another category or search. Add or refresh a playlist in Settings.", body)
                        page == LibraryPage.SEARCH || page == LibraryPage.LIVE && display.liveLayout == LiveLayout.LIST ->
                            CatalogueList(shown, lists.getOrPut(listOf(page, group, query.takeIf { page == LibraryPage.SEARCH })) { LazyListState() }, display.liveLogos, showKind = page == LibraryPage.SEARCH,
                                ::marksOf, ::choose, ::favourite, body)
                        else -> CatalogueGrid(shown, grids.getOrPut(listOf(page, group, recent)) { LazyGridState() }, tiles = page == LibraryPage.LIVE, display.liveLogos,
                            showKind = page == LibraryPage.FAVOURITES, watching, ::marksOf, ::choose, ::favourite, body)
                    }
                }
            }
            LibraryNavigation(page, ::go)
        }
    }
    detail?.let { entry ->
        DetailDialog(entry, marksOf(entry), onOpen = { detail = null; if (isSeries(entry)) openSeries(entry) else playFrom(entry, null, emptyList()) }, onFavourite = { favourite(entry, it) },
            onDismiss = { detail = null })
    }
    asking?.let { resume ->
        CinemaDialog(resume.entry.channel.title.orEmpty(), { asking = null }, actions = {
            CinemaButton("Cancel", { asking = null }, Modifier.testTag("resume_cancel"))
            CinemaButton("Start over", { start(resume.entry, 0, resume.root) }, Modifier.testTag("resume_start_over"))
            CinemaButton("Continue at ${clock(resume.atMs)}", { start(resume.entry, resume.atMs, resume.root) }, Modifier.testTag("resume_continue"), icon = CinemaSymbol.PLAY, primary = true)
        }) { Text("You stopped watching at ${clock(resume.atMs)}.", color = cinemaPalette().muted) }
    }
    // While a dialog is open its keys are its own, never the player's.
    val dialogOpen = asking != null || detail != null || licences || playerOptions || loggingIn || editingLogin != null || subscription != null ||
        renaming != null || clearing || removing != null
    DisposableEffect(shortcuts, dialogOpen) {
        shortcuts.typing("dialog", dialogOpen)
        onDispose { shortcuts.typing("dialog", false) }
    }
    if (licences) LicencesDialog { licences = false }
    if (playerOptions) PlayerTheme { PlayerOptionsDialog(settings) { playerOptions = false } }
    if (loggingIn) ServerLoginDialog(onConnect = { name, origin -> loggingIn = false; busy { loadAndSave(origin, name) } }, onDismiss = { loggingIn = false })
    editingLogin?.let { (id, draft) ->
        ServerLoginDialog(editing = draft, onDismiss = { editingLogin = null }, onConnect = { name, origin ->
            editingLogin = null
            // The old check no longer says anything about the new login.
            accountChecks.remove(id)
            busy { loadAndSave(origin, name, replacing = id) }
        })
    }
    subscription?.let { playlist ->
        SubscriptionDialog(playlist, accountChecks[playlist.id], onCheck = { checkAccount(playlist.id) }, onClose = { subscription = null })
    }
    renaming?.let { playlist ->
        RenameDialog(playlist, onDismiss = { renaming = null }) { name ->
            renaming = null
            busy { saved.rename(playlist.id, name); directory = saved.directory() }
        }
    }
    if (clearing) CinemaQuestion("Clear saved playlists?",
        "Every playlist saved on this computer is deleted, so the app can save again. Your playlists at your provider or in their files are not changed; open them again afterwards.",
        "Clear", "library_reset_confirm", danger = true, onDismiss = { clearing = false }, onAction = {
            clearing = false
            busy { saved.clear(); directory = PlaylistDirectory(); libraryBroken = false; openId = null }
        })
    removing?.let { playlist ->
        CinemaQuestion("Remove ${playlist.name}?",
            "Its saved channels, login, favourites and playback positions are deleted from this computer. The playlist itself, at your provider or in its file, is not changed.",
            "Remove", "remove_confirm", danger = true, onDismiss = { removing = null }, onAction = {
                removing = null
                busy {
                    val wasOpen = playlist.id == directory.activeId
                    val next = saved.remove(playlist.id)
                    accountChecks.remove(playlist.id)
                    directory = saved.directory()
                    if (wasOpen) next?.let(::show) ?: show(emptyList(), false)
                }
            })
    }
}

/** How long the welcome shows at least: one bounce of the logo. */
private const val INTRO_MS = 900L

@Composable
private fun Welcoming() {
    val phase by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(INTRO_MS.toInt(), easing = LinearEasing), RepeatMode.Restart))
    AmarStartupArt(phase, "Welcome to")
}

@Composable
private fun RenameDialog(playlist: SavedPlaylist, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(playlist.name) }
    val valid = normalizeSourceName(name) != null
    CinemaDialog("Rename playlist", onDismiss, actions = {
        CinemaButton("Cancel", onDismiss)
        CinemaButton("Save", { onSave(name) }, Modifier.testTag("rename_save"), enabled = valid, primary = true)
    }) { CinemaField(name, { name = it }, Modifier.fillMaxWidth().testTag("rename_field"), label = "Playlist name", error = !valid) }
}

// The Android app's wording (core:designsystem security.xml).
internal const val HTTP_NOTICE_TYPING = "This address starts with http://, so it is not encrypted. People on your network, or along the way to your provider, could see your provider login and what you watch. Use https:// if your provider offers it."
internal const val HTTP_NOTICE_SOURCE = "Not encrypted (http://): your provider login and what you watch can be seen on the network."

/** Tells [shortcuts] while this text field has focus (and that it no longer has when it leaves the screen). */
@Composable
private fun Modifier.typing(shortcuts: PlayerShortcuts, field: String): Modifier {
    DisposableEffect(shortcuts, field) { onDispose { shortcuts.typing(field, false) } }
    return onFocusChanged { shortcuts.typing(field, it.isFocused) }
}

/** True for a plain http:// address, as on Android; the app still accepts it. */
internal fun isUnencrypted(text: String): Boolean = text.trim().startsWith("http://", ignoreCase = true)

/** A film or episode waiting for "Continue or start over". */
private class Resume(val entry: PlaylistEntry, val root: PlaylistEntry?, val atMs: Long)

/** A series row from a server playlist: it has no address of its own, and opens its episodes. */
internal fun isSeries(entry: PlaylistEntry) = entry.channel.kind == ContentKind.SERIES && entry.address == null && entry.seriesId != null

/** "Stopped at 12:34" or "Watched" for a film or episode with kept progress. */
internal fun progressLabel(entry: PlaylistEntry, key: String?, marks: PlaylistMarks): String? {
    val progress = key?.let { marks.progress[it] }?.takeIf { tracksProgress(entry) } ?: return null
    return if (progress.completed) "Watched" else if (progress.positionMs >= 1_000) "Stopped at ${clock(progress.positionMs)}" else null
}

/** "S1 E2 · Title", as the Android episode list names them. */
internal fun episodeName(episode: PlaylistEntry): String {
    val channel = episode.channel
    val number = listOfNotNull(channel.season?.let { "S$it" }, channel.episode?.let { "E$it" }).joinToString(" ")
    return listOf(number, channel.title.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
}

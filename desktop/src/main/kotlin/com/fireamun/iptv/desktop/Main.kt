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
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.WatchProgress
import com.fireamun.iptv.core.designsystem.AmarStartupArt
import com.fireamun.iptv.core.designsystem.CinemaSymbol
import com.fireamun.iptv.core.designsystem.LegalDocument
import com.fireamun.iptv.core.designsystem.LiveLayout
import com.fireamun.iptv.core.designsystem.LocalArabic
import com.fireamun.iptv.core.designsystem.LocalAccent
import com.fireamun.iptv.core.designsystem.LocalDarkChoice
import com.fireamun.iptv.core.designsystem.StartPage
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.designsystem.RemoteTyping
import com.fireamun.iptv.core.remote.RemoteActions
import com.fireamun.iptv.core.remote.RemoteKey
import com.fireamun.iptv.core.remote.RemoteRefusal
import com.fireamun.iptv.core.remote.SentSource
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.MediaAddress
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
    val shape = remember { WindowShape() }
    val shortcuts = remember { PlayerShortcuts() }
    val settings = remember { DesktopSettings() }
    // A paired phone's remote; it stops listening when the app closes.
    val remote = remember { DesktopRemoteHost() }
    DisposableEffect(remote) { onDispose { remote.close() } }
    // Keys reach the player before any button: Space pauses rather than pressing the button that has focus. Dialogs and
    // menus are windows of their own, so their keys never come here.
    // A player still stopping in the background finishes first: the window it draws into goes with the app.
    Window(onCloseRequest = { PlayerClosing.beforeAppCloses(); exitApplication() }, title = "Amar Iptv", state = state, icon = AppIcon, onPreviewKeyEvent = { event ->
        val down = event.type == KeyEventType.KeyDown
        if (event.type == KeyEventType.KeyUp) shortcuts.released(event.key)
        if ((shape.small || shape.fullScreen) && down && event.key == Key.Escape) { shape.leave(); true }
        else shortcuts.handle(event.key, down, event.isCtrlPressed, event.isAltPressed, event.isMetaPressed)
    }) {
        val dark = settings.choices.dark ?: isSystemInDarkTheme()
        LaunchedEffect(window, dark) { styleTitleBar(window, dark) }
        LaunchedEffect(window) { window.minimumSize = SMALLEST_WINDOW }
        DisposableEffect(window) { onDispose(shape.attach(window)) }
        TermsGate(settings, onDecline = ::exitApplication) { DesktopApp(settings = settings, openFile = {
            FileDialog(null as Frame?, Words.choosePlaylist(), FileDialog.LOAD).apply { isVisible = true }
                .let { dialog -> dialog.file?.let { File(dialog.directory, it).path } }
        }, fullScreen = shape.fullScreen, onFullScreen = { on -> if (on) shape.enterFullScreen() else if (shape.fullScreen) shape.leave() }, shortcuts = shortcuts, shape = shape, intro = true, remote = remote) }
    }
}

/** The Android app's theme with the choices made in Settings: language (and its direction), light or dark, highlight colour and text size. */
@Composable
internal fun DesktopTheme(choices: PlayerChoices, content: @Composable () -> Unit) {
    remember { popupKeys }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalArabic provides AppLanguage.arabic, LocalDarkChoice provides choices.dark, LocalAccent provides choices.display.accent,
        LocalDensity provides Density(density.density, density.fontScale * choices.display.textSize.scale)) { AppDirection { CinemaTheme(content) } }
}

/** The whole window. With [intro] the app's welcome shows while the saved library opens, as on Android. */
@Composable
fun DesktopApp(
    library: DesktopLibrary = remember { DesktopLibrary() },
    saved: SavedPlaylists = remember { SavedPlaylists() },
    settings: DesktopSettings = remember { DesktopSettings() },
    sleep: SleepTimer = remember { SleepTimer() },
    shortcuts: PlayerShortcuts = remember { PlayerShortcuts() },
    shape: WindowShape = remember { WindowShape() },
    openFile: () -> String?,
    fullScreen: Boolean = false,
    onFullScreen: (Boolean) -> Unit = {},
    intro: Boolean = false,
    remote: DesktopRemoteHost? = null,
    player: @Composable (PlaylistEntry, Modifier, Boolean, (Boolean) -> Unit) -> Unit =
        { entry, modifier, full, setFull -> PlayerPane(entry, modifier, full, setFull) },
) {
    AppLanguage.Follow(settings)
    DesktopTheme(settings.choices) { Library(library, saved, settings, sleep, shortcuts, shape, remote, openFile, fullScreen, onFullScreen, intro, player) }
}

@Composable
private fun Library(library: DesktopLibrary, saved: SavedPlaylists, settings: DesktopSettings, sleep: SleepTimer, shortcuts: PlayerShortcuts, shape: WindowShape, remote: DesktopRemoteHost?, openFile: () -> String?, fullScreen: Boolean,
    onFullScreen: (Boolean) -> Unit, intro: Boolean, player: @Composable (PlaylistEntry, Modifier, Boolean, (Boolean) -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<PlaylistEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    // Until the saved library has been looked at (and the welcome has been seen once).
    var starting by remember { mutableStateOf(intro) }
    var error by remember { mutableStateOf<Phrase?>(null) }
    var page by remember { mutableStateOf(LibraryPage.LIVE) }
    // The page Search was opened from, to go back to.
    var beforeSearch by remember { mutableStateOf(LibraryPage.LIVE) }
    // What Search looks through: Movies or Series when opened there, otherwise everything (Live TV is the first page).
    var searchIn by remember { mutableStateOf<LibrarySection?>(null) }
    var group by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    // A film or series shown before it opens.
    var detail by remember { mutableStateOf<PlaylistEntry?>(null) }
    var selected by remember { mutableStateOf<PlaylistEntry?>(null) }
    // The list the playing channel was chosen from, shown beside the player, and its name.
    var queue by remember { mutableStateOf<Pair<String, List<PlaylistEntry>>?>(null) }
    var unencrypted by remember { mutableStateOf(false) }
    // The Terms, Privacy Policy or notices being read.
    var reading by remember { mutableStateOf<LegalDocument?>(null) }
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
    // A playlist a paired phone sent, waiting for Add or Don't add.
    var incoming by remember { mutableStateOf<IncomingSource?>(null) }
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
    // Each entry's key, and each key's entry, worked out away from the screen: a playlist can hold 70,000 entries.
    val keyed by produceState(emptyMap<PlaylistEntry, String>() to emptyMap<String, PlaylistEntry>(), entries) {
        value = withContext(Dispatchers.Default) { PlaylistMarks.keysOf(entries).let { it to entriesByKey(it) } }
    }
    // Read through state, so that actions set up before the keys were ready use them once they are.
    val keys by remember { derivedStateOf { keyed.first } }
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
    // Hidden categories are left out of every list; channels keep their keys, which number repeats over the whole playlist.
    val visible = remember(entries, marks.hidden) { DesktopLibrary.withoutHidden(entries, marks.hidden) }
    val sections = remember(visible) { DesktopLibrary.sections(visible) }
    // Another playlist may not have the section Search was opened from: it then looks through everything.
    if (searchIn != null && sections.none { it.first == searchIn }) searchIn = null
    val inPage = remember(visible, page) {
        page.section?.let { section -> if (sections.size == 1 && sections[0].first == section) visible else visible.filter { LibrarySection.of(it) == section } }.orEmpty()
    }
    // The page has items, but every one is in a hidden category.
    val allHidden = remember(entries, inPage, page) { inPage.isEmpty() && page.section?.let { section -> entries.any { LibrarySection.of(it) == section } } == true }
    val groupOrder = settings.choices.groupOrder
    val groups = remember(inPage, groupOrder) { DesktopLibrary.groups(inPage, groupOrder) }
    // Only the Favourites page follows the marks, which change every few seconds while something plays.
    val marked = if (page == LibraryPage.FAVOURITES) remember(visible, recent, marks, keys) { if (recent) recentIn(visible, keys, marks) else favouritesIn(visible, keys, marks) } else null
    val shown = marked ?: remember(visible, inPage, page, group, query, searchIn) {
        when (page) {
            LibraryPage.FAVOURITES -> emptyList()
            LibraryPage.SEARCH -> DesktopLibrary.browse(searchIn?.let { section -> visible.filter { LibrarySection.of(it) == section } } ?: visible, null, query)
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
        val held = DesktopLibrary.sections(DesktopLibrary.withoutHidden(list, kept?.hidden ?: CategoryLocks())).map { it.first }
        val wanted = when (start) { StartPage.MOVIES -> LibrarySection.MOVIES; StartPage.SERIES -> LibrarySection.SERIES; else -> LibrarySection.LIVE }
        page = if (start == StartPage.FAVOURITES && list.isNotEmpty()) LibraryPage.FAVOURITES else LibraryPage.of(wanted.takeIf { it in held } ?: held.firstOrNull() ?: wanted)
        recent = false; detail = null; queue = null
        entries = list; group = null; query = ""; selected = null; unencrypted = cleartext
        openId = id; marks = kept ?: PlaylistMarks(); openOrigin = origin
        series = null; episodes = emptyList(); season = null; episodeCache.clear(); asking = null
        playingSeries = null; finished = null
        onFullScreen(false)
        if (kept == null) error = Words.marksUnread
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
                error = Words.marksUnsaved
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
        // A server episode keeps its series and number, so a paired phone can find the same episode.
        val episode = entry.providerKey?.takeIf { it.startsWith("EPISODE:") }?.let { number ->
            playingSeries?.let(::keyOf)?.let { series -> EpisodeRef(series, number, entry.channel.title, entry.channel.season, entry.channel.episode) }
        }
        return PlaybackHooks(at, onEnd) { position, length, ended ->
            // As on Android, a position under a second is not kept unless the video ended.
            if (ended || position >= 1_000) mark(id) { it.progressed(key, WatchProgress(position, length.takeIf { it > 0 }, ended, System.currentTimeMillis()), episode) }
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
                error = Words.loginInUse
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Anything unexpected stays in the window instead of closing the app.
                error = Words.openFailed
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
            error = Words.openedUnsaved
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
                error = if (failure.code == ImportError.NO_CONTENT) Words.noEpisodes else DesktopLibrary.message(failure.code)
            } catch (_: Exception) {
                error = Words.episodesFailed
            } finally {
                loading = false
            }
        }
    }
    /** Moves to [next], from its first category; a series that was open is closed. */
    fun go(next: LibraryPage) {
        if (next == LibraryPage.SEARCH && page != LibraryPage.SEARCH) { beforeSearch = page; searchIn = page.section?.takeIf { it != LibrarySection.LIVE && sections.size > 1 } }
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
        else playFrom(entry, group?.let(::named) ?: if (page == LibraryPage.FAVOURITES && recent) Words.recentlyWatched() else page.label(), shown)
    }
    /** Closing the small player leaves the app in the taskbar, as on Android: other work is in front. */
    fun closePlayer() { selected = null; queue = null; if (shape.small) shape.leave(minimise = true) else onFullScreen(false) }
    // A paired phone's Back: out of full screen or the small player, then out of the player, a series or Search.
    fun back() {
        when {
            shape.small || shape.fullScreen -> shape.leave()
            fullScreen -> onFullScreen(false)
            selected != null -> closePlayer()
            series != null -> series = null
            page == LibraryPage.SEARCH -> go(beforeSearch)
        }
    }
    // In the player a phone's arrows seek and change the volume, as the keyboard's do, and OK pauses.
    fun playerKey(key: RemoteKey): Boolean {
        if (selected == null) return false
        shortcuts.run(when (key) {
            RemoteKey.UP -> PlayerCommand.LOUDER
            RemoteKey.DOWN -> PlayerCommand.QUIETER
            RemoteKey.LEFT -> PlayerCommand.BACK
            RemoteKey.RIGHT -> PlayerCommand.FORWARD
            RemoteKey.OK -> PlayerCommand.PLAY_PAUSE
            else -> return false
        })
        return true
    }
    // Channel up and down move through the list the live channel was chosen from, as on the Android TV.
    fun switchChannel(step: Int): Boolean {
        val now = selected ?: return false
        if (now.channel.kind != ContentKind.LIVE && now.channel.kind != ContentKind.UNKNOWN) return false
        val list = queue?.second ?: return false
        val index = list.indexOf(now).takeIf { it >= 0 } ?: return false
        play(list.getOrNull(index + step) ?: return false)
        return true
    }
    fun playbackKey(key: RemoteKey): RemoteRefusal? = when (key) {
        RemoteKey.PLAY_PAUSE -> if (selected != null && shortcuts.run(PlayerCommand.PLAY_PAUSE)) null else RemoteRefusal.NO_PLAYBACK
        RemoteKey.CHANNEL_UP, RemoteKey.CHANNEL_DOWN -> if (switchChannel(if (key == RemoteKey.CHANNEL_UP) 1 else -1)) null else RemoteRefusal.NO_PLAYBACK
        else -> null
    }
    // A playlist sent from a paired phone is added only after the person at the PC chooses Add.
    suspend fun receiveSource(phone: String, source: SentSource): RemoteRefusal? {
        val host = usableSourceHost(source) ?: return RemoteRefusal.BAD_SOURCE
        if (loading || incoming != null || shape.small) return RemoteRefusal.BUSY
        val question = IncomingSource(phone, host, source)
        incoming = question
        try {
            if (!question.answer.await()) return RemoteRefusal.DENIED
            incoming = null
            if (loading) return RemoteRefusal.BUSY
            when (source) {
                // Only ever a web address: a phone never makes the PC open one of its files.
                is SentSource.Playlist -> {
                    val address = MediaAddress.parse(source.link) ?: return RemoteRefusal.BAD_SOURCE
                    busy { loadAndSave(PlaylistOrigin.Web(address)) }
                }
                is SentSource.ServerLogin -> {
                    val origin = PlaylistOrigin.Server.create(source.server, source.username, source.password) ?: return RemoteRefusal.BAD_SOURCE
                    busy { loadAndSave(origin, source.name) }
                }
            }
            return null
        } finally {
            if (incoming === question) incoming = null
        }
    }
    if (remote != null) {
        val receiving by rememberUpdatedState<suspend (String, SentSource) -> RemoteRefusal?> { phone, source -> receiveSource(phone, source) }
        val actions = remember {
            object : RemoteActions {
                override suspend fun perform(key: RemoteKey): RemoteRefusal? = RemoteKeys.perform(key)
                /** Typed text goes to the app's text box that has the keyboard. */
                override suspend fun type(erase: Int, text: String): RemoteRefusal? = withContext(Dispatchers.Main) {
                    if (RemoteTyping.type(erase, text)) null else RemoteRefusal.NO_FIELD
                }
                override suspend fun receiveSource(phone: String, source: SentSource): RemoteRefusal? = withContext(Dispatchers.Main) { receiving(phone, source) }
            }
        }
        // A phone's favourites and positions change the screen and the disk the way a click here does.
        val marking by rememberUpdatedState<(String, (PlaylistMarks) -> PlaylistMarks) -> Unit> { id, change -> mark(id, change) }
        val sync = remember(saved) { DesktopSync(saved) }
        sync.apply = { id, change -> withContext(Dispatchers.Main) { marking(id, change) } }
        DisposableEffect(remote, sync) { remote.attach(actions, sync); onDispose { remote.detach(actions) } }
    }
    RemoteRoot(back = ::back, keys = ::playerKey, playback = ::playbackKey)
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
    LaunchedEffect(playing) { if (!playing) { sleep.cancel(); shape.leave() } }

    // What stopped part way in the page's section, newest first; Series also offers the series watched lately.
    // Found from the marks, which are few, rather than by going through the page: the marks change every few seconds
    // while something plays.
    val watching = remember(page, group, marks, keyed) {
        val section = page.section
        if (section == null || group != null || marks.recent.isEmpty() && marks.progress.isEmpty()) emptyList() else {
            val byKey = keyed.second
            val onPage = { entry: PlaylistEntry -> LibrarySection.of(entry) == section && !marks.hidden.blocks(entry.channel.kind, entry.channel.group?.trim()) }
            val stopped = marks.progress.mapNotNull { (key, progress) ->
                byKey[key]?.takeIf { tracksProgress(it) && onPage(it) }?.let { entry -> marks.resumeAt(key)?.let { Triple(entry, it, progress) } }
            }.sortedByDescending { it.third.watchedAtMs }.map { (entry, at, progress) ->
                Watching(entry, titleOf(entry), groupOf(entry), clock(at), progress.durationMs?.takeIf { it > 0 }?.let { (at.toFloat() / it).coerceIn(0f, 1f) }) { start(entry, at) }
            }
            val series = if (page != LibraryPage.SERIES) emptyList()
                else marks.recent.mapNotNull(byKey::get).filter { isSeries(it) && onPage(it) }.map { entry -> Watching(entry, titleOf(entry), groupOf(entry), null, null) { openSeries(entry) } }
            (stopped + series).take(20)
        }
    }
    val addSource: @Composable () -> Unit = {
        AddSource(address, { address = it }, enabled = !loading, onOpen = { open(address) }, onFile = { openFile()?.let { address = it; open(it) } }, onLogin = { loggingIn = true },
            field = Modifier.typing(shortcuts, "address"))
    }

    val playingNow = selected
    // Only the player shows, without the rest of its page.
    val bare = fullScreen || shape.small
    val closing by rememberUpdatedState(::closePlayer)
    if (playingNow != null) {
        val shownQueue = queue
        val onSeries = playingSeries?.takeIf { playingEpisodes.isNotEmpty() }
        // The list opens at what plays: in its season (after the season chips) or in the list it was chosen from.
        val sideState = remember(shownQueue, onSeries) {
            LazyListState((if (onSeries == null) shownQueue?.second?.indexOf(playingNow) ?: 0 else playingEpisodes.filter { it.channel.season == playingNow.channel.season }.indexOf(playingNow)).coerceAtLeast(0))
        }
        PlayerPage(playingNow,
            playingSeries?.let { listOfNotNull(titleOf(it), playingNow.channel.season?.let { number -> Words.season(number) }).joinToString(" · ") } ?: groupOf(playingNow),
            bare, marksOf(playingSeries ?: playingNow), if (onSeries != null) Words.episodes() else shownQueue?.first, onBack = ::closePlayer, onFavourite = { favourite(playingSeries ?: playingNow, it) }, onOptions = { playerOptions = true },
            notice = {
                if (!bare) error?.let { Text(it(), Modifier.testTag("error"), color = cinemaPalette().error) }
                // At the end of an episode the next one in its series starts after a countdown, unless turned off
                // or cancelled. The card sits under the player, or floats over it with the controls.
                val upNext = playingNow.takeIf { it === finished && settings.choices.autoplayNext && !upNextCancelled }?.let { nextEpisode(playingEpisodes, it) }
                if (upNext != null) {
                    val seconds = rememberUpNextCountdown(upNext) { playNext(upNext) }
                    UpNextCard(upNext, seconds, onPlay = { playNext(upNext) }, onCancel = { upNextCancelled = true }, Modifier.fillMaxWidth(), small = shape.small)
                }
            },
            side = { place ->
                if (onSeries != null) EpisodeList(playingEpisodes, season, playingNow, marks, playingKeys, sideState, onSeason = { season = it }, onPlay = { play(it, onSeries) }, place, sidePadding = 8.dp)
                else if (shownQueue != null) CatalogueList(shownQueue.second, sideState, settings.choices.display.liveLogos, showKind = false, ::marksOf, onOpen = { play(it) }, onFavourite = ::favourite, place,
                    current = playingNow, sidePadding = 8.dp)
            }) { place ->
            CompositionLocalProvider(
                LocalPlayerSetup provides remember(settings, sleep, shortcuts, shape) { PlayerSetup(settings, sleep, shortcuts, shape, onClose = { closing() }) },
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
                error?.let { Text(it(), Modifier.weight(1f, fill = false).testTag("error"), color = cinemaPalette().error) }
                if (libraryBroken) CinemaButton(Words.clearSaved(), { clearing = true }, Modifier.testTag("library_reset"), enabled = !loading, danger = true)
            }
            val body = Modifier.fillMaxWidth().weight(1f)
            val openedSeries = series
            when {
                page == LibraryPage.SETTINGS -> SettingsPage(settings, directory, unencrypted, enabled = !loading, PlaylistActions(open = { switchTo(it.id) }, refresh = { refresh(it.id) }, rename = { renaming = it },
                    editLogin = { editLogin(it) }, subscription = { subscription = it }, remove = { removing = it }),
                    remember(entries, groupOrder) { DesktopLibrary.categories(entries, groupOrder) }.takeIf { entries.isNotEmpty() }?.let { categories ->
                        CategoryHiding(categories, marks.hidden) { section, name, on -> mark { it.hide(section, name, on) } }
                    }, addSource, onRead = { reading = it }, body, remote = remote?.let { host -> { RemoteSettings(host) } })
                entries.isEmpty() && directory.playlists.isEmpty() -> WelcomePage(settings, body, addSource)
                openedSeries != null -> {
                    PageTitle(titleOf(openedSeries), groupOf(openedSeries), Modifier.padding(bottom = 12.dp), onBack = { series = null }) {
                        val mark = marksOf(openedSeries)
                        if (mark.canMark) Heart(mark.favourite, onArtwork = false, { favourite(openedSeries, it) })
                    }
                    EpisodeList(episodes, season, null, marks, episodeKeys, lists.getOrPut("series" to openedSeries) { LazyListState() }, onSeason = { season = it }, onPlay = { play(it, openedSeries) }, body,
                        onContinue = { episode, at -> start(episode, at, openedSeries) })
                }
                else -> {
                    val watched = page == LibraryPage.FAVOURITES && recent
                    PageTitle(if (watched) Words.recentlyWatched() else page.label(), if (watched) Words.newestFirst() else page.caption(), Modifier.padding(bottom = 10.dp)) {
                        if (watched && marks.recent.isNotEmpty()) CinemaButton(Words.clearRecent(), { mark(PlaylistMarks::forgetRecent) }, Modifier.testTag("forget_recent"))
                    }
                    if (page == LibraryPage.SEARCH) {
                        val ready = remember { FocusRequester() }
                        CinemaField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(bottom = 10.dp).focusRequester(ready).typing(shortcuts, "search").testTag("search"),
                            hint = Words.searchLibrary(), icon = CinemaSymbol.SEARCH)
                        LaunchedEffect(Unit) { ready.requestFocus() }
                        // Opened from Movies it looks through films first; a chip widens it to everything or another section.
                        if (sections.size > 1) Row(Modifier.padding(horizontal = PagePadding).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CinemaChip(Words.everything(), searchIn == null, { searchIn = null }, Modifier.testTag("search_in_all"))
                            sections.forEach { (section, _) ->
                                val named = LibraryPage.of(section)
                                CinemaChip(named.label(), searchIn == section, { searchIn = section }, Modifier.testTag("search_in_${named.name.lowercase()}"))
                            }
                        }
                    }
                    if (page == LibraryPage.FAVOURITES) Row(Modifier.padding(horizontal = PagePadding).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaChip(Words.favourites(), !recent, { recent = false }, Modifier.testTag("view_favourites"))
                        CinemaChip(Words.recentlyWatched(), recent, { recent = true }, Modifier.testTag("view_recent"))
                    }
                    if (page.section != null && groups.isNotEmpty()) { CategoryChips(groups, group) { group = it }; Spacer(Modifier.height(10.dp)) }
                    val display = settings.choices.display
                    when {
                        shown.isEmpty() && watched -> EmptyPage(CinemaSymbol.GUIDE, Words.nothingWatched(), Words.nothingWatchedBody(), body)
                        shown.isEmpty() && page == LibraryPage.FAVOURITES -> EmptyPage(CinemaSymbol.FAVOURITE, Words.noFavourites(), Words.noFavouritesBody(), body)
                        allHidden ->
                            EmptyPage(page.symbol, Words.allHidden(), Words.allHiddenBody(), body)
                        shown.isEmpty() -> EmptyPage(page.symbol, Words.nothingHere(), if (page == LibraryPage.SEARCH) Words.tryAnotherSearch() else Words.nothingHereBody(), body)
                        // Films and series show as posters, as on their own pages.
                        page == LibraryPage.SEARCH && (searchIn == LibrarySection.MOVIES || searchIn == LibrarySection.SERIES) ->
                            CatalogueGrid(shown, grids.getOrPut(listOf(page, searchIn, query)) { LazyGridState() }, tiles = false, display.liveLogos,
                                showKind = false, watching, ::marksOf, ::choose, ::favourite, body)
                        page == LibraryPage.SEARCH || page == LibraryPage.LIVE && display.liveLayout == LiveLayout.LIST ->
                            CatalogueList(shown, lists.getOrPut(listOf(page, group, query.takeIf { page == LibraryPage.SEARCH }, searchIn)) { LazyListState() }, display.liveLogos, showKind = page == LibraryPage.SEARCH && searchIn == null,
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
        CinemaDialog(titleOf(resume.entry), { asking = null }, actions = {
            CinemaButton(Words.cancel(), { asking = null }, Modifier.testTag("resume_cancel"))
            CinemaButton(Words.startOver(), { start(resume.entry, 0, resume.root) }, Modifier.testTag("resume_start_over"))
            CinemaButton(Words.continueAt(clock(resume.atMs)), { start(resume.entry, resume.atMs, resume.root) }, Modifier.testTag("resume_continue"), icon = CinemaSymbol.PLAY, primary = true)
        }) { Text(Words.youStoppedAt(clock(resume.atMs)), color = cinemaPalette().muted) }
    }
    // While a dialog is open its keys are its own, never the player's.
    val dialogOpen = asking != null || detail != null || reading != null || playerOptions || loggingIn || editingLogin != null || subscription != null ||
        renaming != null || clearing || removing != null || incoming != null
    DisposableEffect(shortcuts, dialogOpen) {
        shortcuts.typing("dialog", dialogOpen)
        onDispose { shortcuts.typing("dialog", false) }
    }
    reading?.let { LegalDialog(it) { reading = null } }
    incoming?.let { SourceRequestDialog(it) }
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
    if (clearing) CinemaQuestion(Words.clearSavedTitle(), Words.clearSavedBody(), Words.clear(), "library_reset_confirm", danger = true, onDismiss = { clearing = false }, onAction = {
            clearing = false
            busy { saved.clear(); directory = PlaylistDirectory(); libraryBroken = false; openId = null }
        })
    removing?.let { playlist ->
        CinemaQuestion(Words.removeNamed(playlist.name), Words.removeBody(), Words.remove(), "remove_confirm", danger = true, onDismiss = { removing = null }, onAction = {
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
    AmarStartupArt(phase, Words.welcomeTo())
}

@Composable
private fun RenameDialog(playlist: SavedPlaylist, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(playlist.name) }
    val valid = normalizeSourceName(name) != null
    CinemaDialog(Words.renamePlaylist(), onDismiss, actions = {
        CinemaButton(Words.cancel(), onDismiss)
        CinemaButton(Words.save(), { onSave(name) }, Modifier.testTag("rename_save"), enabled = valid, primary = true)
    }) { CinemaField(name, { name = it }, Modifier.fillMaxWidth().testTag("rename_field"), label = Words.playlistName(), error = !valid) }
}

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
    return if (progress.completed) Words.watched() else if (progress.positionMs >= 1_000) Words.stoppedAt(clock(progress.positionMs)) else null
}

/** "S1 E2 · Title"; in Arabic, which has no such short form, "Season 1 · Episode 2 · Title" in full. */
internal fun episodeName(episode: PlaylistEntry): String {
    val channel = episode.channel
    val number = listOfNotNull(channel.season?.let { Words.seasonShort(it) }, channel.episode?.let { Words.episodeShort(it) }).joinToString(if (AppLanguage.arabic) " · " else " ")
    return listOf(number, titleOf(episode)).filter(String::isNotBlank).joinToString(" · ")
}

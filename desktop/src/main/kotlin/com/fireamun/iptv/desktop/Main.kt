package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.SourceKind
import com.fireamun.iptv.core.model.normalizeSourceName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

// The Android app's dark palette (core:designsystem Cinema), repeated here because that module is Android-only.
internal val Night = Color(0xFF0B0B0B)
internal val Panel = Color(0xFF181A18)
internal val Cream = Color(0xFFF2ECDD)
internal val Saffron = Color(0xFFF5CB5C)
internal val Sand = Color(0xFFE3D5BB)

fun main() {
    // Dialogs and menus as their own windows: VLC draws the video in a native window, which would cover anything
    // Compose draws inside the app's window over the video area.
    System.setProperty("compose.layers.type", "WINDOW")
    app()
}

private fun app() = application {
    val state = rememberWindowState(width = 1100.dp, height = 720.dp)
    // Full screen remembers where the window was, to go back to it.
    var before by remember { mutableStateOf(WindowPlacement.Floating) }
    val fullScreen = state.placement == WindowPlacement.Fullscreen
    fun setFullScreen(on: Boolean) {
        if (on == fullScreen) return
        if (on) { before = state.placement; state.placement = WindowPlacement.Fullscreen } else state.placement = before
    }
    Window(onCloseRequest = ::exitApplication, title = "Amar Iptv", state = state, onPreviewKeyEvent = { event ->
        val leave = fullScreen && event.type == KeyEventType.KeyDown && event.key == Key.Escape
        if (leave) setFullScreen(false)
        leave
    }) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Saffron, onPrimary = Night, background = Night, surface = Panel, onSurface = Cream, onBackground = Cream)) {
            DesktopApp(openFile = {
                FileDialog(null as Frame?, "Choose a playlist", FileDialog.LOAD).apply { isVisible = true }
                    .let { dialog -> dialog.file?.let { File(dialog.directory, it).path } }
            }, fullScreen = fullScreen, onFullScreen = ::setFullScreen)
        }
    }
}

@Composable
fun DesktopApp(
    library: DesktopLibrary = remember { DesktopLibrary() },
    saved: SavedPlaylists = remember { SavedPlaylists() },
    settings: DesktopSettings = remember { DesktopSettings() },
    sleep: SleepTimer = remember { SleepTimer() },
    openFile: () -> String?,
    fullScreen: Boolean = false,
    onFullScreen: (Boolean) -> Unit = {},
    player: @Composable (PlaylistEntry, Modifier, Boolean, (Boolean) -> Unit) -> Unit =
        { entry, modifier, full, setFull -> PlayerPane(entry, modifier, full, setFull) },
) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<PlaylistEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var group by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<PlaylistEntry?>(null) }
    var unencrypted by remember { mutableStateOf(false) }
    var licences by remember { mutableStateOf(false) }
    var directory by remember { mutableStateOf(PlaylistDirectory()) }
    var renaming by remember { mutableStateOf<SavedPlaylist?>(null) }
    var removing by remember { mutableStateOf<SavedPlaylist?>(null) }
    // The saved library could not be read or written; the user may clear it and start again.
    var libraryBroken by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    // The open playlist's id in the saved library (null when it could not be saved), its favourites and history.
    var openId by remember { mutableStateOf<String?>(null) }
    var marks by remember { mutableStateOf(PlaylistMarks()) }
    var view by remember { mutableStateOf<ChannelView?>(null) }
    val keys by produceState(emptyMap(), entries) { value = withContext(Dispatchers.Default) { PlaylistMarks.keysOf(entries) } }
    val groups = remember(entries) { DesktopLibrary.groups(entries) }
    val favouriteCount = remember(entries, keys, marks) { favouritesIn(entries, keys, marks).size }
    val shown = remember(entries, group, query, view, marks, keys) {
        when (view) {
            null -> DesktopLibrary.browse(entries, group, query)
            ChannelView.FAVOURITES -> DesktopLibrary.browse(favouritesIn(entries, keys, marks), null, query)
            ChannelView.RECENT -> DesktopLibrary.browse(recentIn(entries, keys, marks), null, query)
        }
    }

    fun show(list: List<PlaylistEntry>, cleartext: Boolean, id: String? = null, kept: PlaylistMarks? = PlaylistMarks()) {
        entries = list; group = null; query = ""; selected = null; unencrypted = cleartext
        openId = id; marks = kept ?: PlaylistMarks(); view = null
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
    fun mark(change: (PlaylistMarks) -> PlaylistMarks) {
        marks = change(marks)
        openId?.let { markWrites.trySend(it to change) }
    }
    fun play(entry: PlaylistEntry) {
        selected = entry
        keys[entry]?.let { key -> mark { it.watched(key) } }
    }

    /** Runs [work] with the progress bar, turning failures into the message under the address field. */
    fun busy(work: suspend () -> Unit) {
        loading = true; error = null
        scope.launch {
            try {
                work()
            } catch (failure: ImportFailure) {
                error = DesktopLibrary.message(failure.code)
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

    /** Loads [origin] and saves it; if only the saving fails, the channels still show, with a message. */
    suspend fun loadAndSave(origin: PlaylistOrigin) {
        val list = library.load(origin)
        try {
            val kept = saved.save(origin, list)
            directory = saved.directory()
            libraryBroken = false
            show(kept)
        } catch (failure: ImportFailure) {
            show(list, origin.unencrypted)
            libraryBroken = failure.code == ImportError.STORAGE
            error = "The playlist opened, but it could not be saved on this computer."
        }
    }

    fun open(input: String) = busy { loadAndSave(DesktopLibrary.originOf(input)) }
    fun switchTo(id: String) = busy { show(saved.activate(id)); directory = saved.directory() }
    fun refresh(id: String) = busy { loadAndSave(saved.origin(id)) }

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

    // When the sleep timer runs out, playback stops and full screen ends, as on Android.
    LaunchedEffect(sleep.endsAt) {
        val left = sleep.remainingMillis() ?: return@LaunchedEffect
        delay(left)
        sleep.cancel()
        selected = null
        onFullScreen(false)
    }
    // Closing the player turns the timer off; changing channel keeps it counting.
    val playing = selected != null
    LaunchedEffect(playing) { if (!playing) sleep.cancel() }

    // Full screen hides everything but the player. Each hidden part sits in its own `if`, so the player keeps its
    // place in the composition and carries on playing instead of starting again.
    val full = fullScreen && selected != null
    Surface(Modifier.fillMaxSize(), color = Night) {
        Column(Modifier.padding(if (full) 0.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(if (full) 0.dp else 16.dp)) {
            if (!full) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Amar Iptv", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, color = Saffron, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { settingsOpen = true }, Modifier.testTag("settings")) { Text("Settings") }
                    TextButton(onClick = { licences = true }, Modifier.testTag("licences")) { Text("About and licences") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(address, { address = it }, Modifier.weight(1f).testTag("address"), singleLine = true,
                        label = { Text("Playlist web address or file") })
                    Button(onClick = { open(address) }, Modifier.testTag("open"), enabled = !loading) { Text("Open") }
                    OutlinedButton(onClick = { openFile()?.let { address = it; open(it) } }, Modifier.testTag("choose_file"), enabled = !loading) { Text("Choose file") }
                }
                if (isUnencrypted(address)) Text(HTTP_NOTICE_TYPING, Modifier.testTag("http_notice"), color = Sand, style = MaterialTheme.typography.bodySmall)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, Modifier.testTag("error"), color = MaterialTheme.colorScheme.error) }
                if (libraryBroken) TextButton(onClick = { clearing = true }, Modifier.testTag("library_reset"), enabled = !loading) { Text("Clear saved playlists") }
            }
            if (entries.isNotEmpty() || directory.playlists.isNotEmpty()) {
                if (!full) {
                    if (unencrypted) Text(HTTP_NOTICE_SOURCE, Modifier.testTag("http_source_notice"), color = Sand, style = MaterialTheme.typography.bodySmall)
                    if (entries.isNotEmpty()) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("search"), singleLine = true, label = { Text("Search ${entries.size} channels") })
                }
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (full) 0.dp else 16.dp)) {
                    if (!full) {
                        LazyColumn(Modifier.width(260.dp).fillMaxHeight().background(Panel)) {
                            if (directory.playlists.isNotEmpty()) {
                                item { SectionTitle("Playlists") }
                                items(directory.playlists, key = { it.id }) { playlist ->
                                    PlaylistRow(playlist, playlist.id == directory.activeId, enabled = !loading, onOpen = { switchTo(playlist.id) },
                                        onRefresh = { refresh(playlist.id) }, onRename = { renaming = playlist }, onRemove = { removing = playlist })
                                }
                            }
                            if (entries.isNotEmpty()) {
                                item { SectionTitle("Channels") }
                                item { GroupRow("Favourites · $favouriteCount", view == ChannelView.FAVOURITES, "view_favourites") { view = ChannelView.FAVOURITES; group = null } }
                                item { GroupRow("Recently watched", view == ChannelView.RECENT, "view_recent") { view = ChannelView.RECENT; group = null } }
                                item { SectionTitle("Groups") }
                                item { GroupRow("All", view == null && group == null) { view = null; group = null } }
                                items(groups) { name -> GroupRow(name, view == null && group == name) { view = null; group = name } }
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        selected?.let { entry ->
                            CompositionLocalProvider(LocalPlayerSetup provides remember(settings, sleep) { PlayerSetup(settings, sleep) }) {
                                player(entry, Modifier.fillMaxWidth().weight(if (full) 1f else 0.6f), full, onFullScreen)
                            }
                        }
                        if (!full) LazyColumn(Modifier.fillMaxWidth().weight(0.4f)) {
                            if (view == ChannelView.RECENT && marks.recent.isNotEmpty()) item {
                                TextButton(onClick = { mark(PlaylistMarks::forgetRecent) }, Modifier.testTag("forget_recent")) { Text("Clear recently watched") }
                            }
                            items(shown) { entry ->
                                val key = keys[entry]
                                ChannelRow(entry, entry == selected, favourite = key != null && key in marks.favourites, canMark = key != null,
                                    onPlay = { play(entry) }, onFavourite = { on -> key?.let { k -> mark { it.favourite(k, on) } } })
                            }
                            if (shown.isEmpty() && view != null && query.isBlank()) item {
                                Text(if (view == ChannelView.FAVOURITES) "No favourites yet. Choose ☆ next to a channel to add it here."
                                    else "Channels you watch from this playlist show here, newest first.",
                                    Modifier.padding(8.dp).testTag("empty_view"), color = Sand)
                            }
                        }
                    }
                }
            }
        }
    }
    if (licences) LicencesDialog { licences = false }
    if (settingsOpen) SettingsDialog(settings) { settingsOpen = false }
    renaming?.let { playlist ->
        RenameDialog(playlist, onDismiss = { renaming = null }) { name ->
            renaming = null
            busy { saved.rename(playlist.id, name); directory = saved.directory() }
        }
    }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Clear saved playlists?") },
            text = { Text("Every playlist saved on this computer is deleted, so the app can save again. Your playlists at your provider or in their files are not changed; open them again afterwards.") },
            confirmButton = {
                Button(onClick = {
                    clearing = false
                    busy { saved.clear(); directory = PlaylistDirectory(); libraryBroken = false; openId = null }
                }, Modifier.testTag("library_reset_confirm")) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } },
        )
    }
    removing?.let { playlist ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${playlist.name}?") },
            text = { Text("Its saved channels are deleted from this computer. The playlist itself, at your provider or in its file, is not changed.") },
            confirmButton = {
                Button(onClick = {
                    removing = null
                    busy {
                        val wasOpen = playlist.id == directory.activeId
                        val next = saved.remove(playlist.id)
                        directory = saved.directory()
                        if (wasOpen) next?.let(::show) ?: show(emptyList(), false)
                    }
                }, Modifier.testTag("remove_confirm")) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp), color = Sand, style = MaterialTheme.typography.labelLarge)
}

/** A saved playlist: its name opens it; the menu refreshes, renames or removes it. */
@Composable
private fun PlaylistRow(playlist: SavedPlaylist, current: Boolean, enabled: Boolean, onOpen: () -> Unit, onRefresh: () -> Unit, onRename: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().testTag("saved_playlist"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(enabled = enabled, onClick = onOpen).padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
            Text(playlist.name, color = if (current) Saffron else Cream, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${playlist.count} channels", color = Sand, style = MaterialTheme.typography.bodySmall)
        }
        Box {
            TextButton(onClick = { menu = true }, Modifier.testTag("saved_menu"), enabled = enabled) { Text("⋮") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (playlist.kind == SourceKind.FILE) "Read the file again" else "Refresh") }, onClick = { menu = false; onRefresh() }, modifier = Modifier.testTag("saved_refresh"))
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() }, modifier = Modifier.testTag("saved_rename"))
                DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onRemove() }, modifier = Modifier.testTag("saved_remove"))
            }
        }
    }
}

@Composable
private fun RenameDialog(playlist: SavedPlaylist, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(playlist.name) }
    val valid = normalizeSourceName(name) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename playlist") },
        text = { OutlinedTextField(name, { name = it }, Modifier.testTag("rename_field"), singleLine = true, label = { Text("Name") }, isError = !valid) },
        confirmButton = { Button(onClick = { onSave(name) }, Modifier.testTag("rename_save"), enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// The Android app's wording (core:designsystem security.xml).
internal const val HTTP_NOTICE_TYPING = "This address starts with http://, so it is not encrypted. People on your network, or along the way to your provider, could see your provider login and what you watch. Use https:// if your provider offers it."
internal const val HTTP_NOTICE_SOURCE = "Not encrypted (http://): your provider login and what you watch can be seen on the network."

/** True for a plain http:// address, as on Android; the app still accepts it. */
internal fun isUnencrypted(text: String): Boolean = text.trim().startsWith("http://", ignoreCase = true)

/** What the channel list shows besides a group: the open playlist's favourites or recently watched. */
enum class ChannelView { FAVOURITES, RECENT }

/** A channel: its name plays it; the star adds it to or removes it from favourites. */
@Composable
private fun ChannelRow(entry: PlaylistEntry, current: Boolean, favourite: Boolean, canMark: Boolean, onPlay: () -> Unit, onFavourite: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("channel").clickable(onClick = onPlay), verticalAlignment = Alignment.CenterVertically) {
        Text(entry.channel.title.orEmpty(), Modifier.weight(1f).padding(vertical = 10.dp, horizontal = 8.dp),
            color = if (current) Saffron else Cream, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (canMark) {
            val label = if (favourite) "Remove from favourites" else "Add to favourites"
            TextButton(onClick = { onFavourite(!favourite) }, Modifier.testTag("favourite_toggle").semantics { contentDescription = label }) {
                Text(if (favourite) "★" else "☆", color = if (favourite) Saffron else Sand, fontSize = 20.sp)
            }
        }
    }
}

@Composable
private fun GroupRow(name: String, current: Boolean, tag: String = "group", onClick: () -> Unit) {
    Text(name, Modifier.fillMaxWidth().testTag(tag).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        color = if (current) Saffron else Cream, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

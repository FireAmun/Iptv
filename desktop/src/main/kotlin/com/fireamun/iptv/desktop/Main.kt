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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.PlaylistEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

// The Android app's dark palette (core:designsystem Cinema), repeated here because that module is Android-only.
internal val Night = Color(0xFF0B0B0B)
internal val Panel = Color(0xFF181A18)
internal val Cream = Color(0xFFF2ECDD)
internal val Saffron = Color(0xFFF5CB5C)
internal val Sand = Color(0xFFE3D5BB)

fun main() = application {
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
    var source by remember { mutableStateOf("") }
    var licences by remember { mutableStateOf(false) }
    val groups = remember(entries) { DesktopLibrary.groups(entries) }
    val shown = remember(entries, group, query) { DesktopLibrary.browse(entries, group, query) }

    fun open(input: String) {
        loading = true; error = null
        scope.launch {
            try {
                entries = library.open(input); group = null; query = ""; selected = null; source = input
                onFullScreen(false)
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

    // Full screen hides everything but the player. Each hidden part sits in its own `if`, so the player keeps its
    // place in the composition and carries on playing instead of starting again.
    val full = fullScreen && selected != null
    Surface(Modifier.fillMaxSize(), color = Night) {
        Column(Modifier.padding(if (full) 0.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(if (full) 0.dp else 16.dp)) {
            if (!full) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Amar Iptv", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, color = Saffron, fontWeight = FontWeight.SemiBold)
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
            }
            if (entries.isNotEmpty()) {
                if (!full) {
                    if (isUnencrypted(source)) Text(HTTP_NOTICE_SOURCE, Modifier.testTag("http_source_notice"), color = Sand, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("search"), singleLine = true, label = { Text("Search ${entries.size} channels") })
                }
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (full) 0.dp else 16.dp)) {
                    if (!full) {
                        LazyColumn(Modifier.width(240.dp).fillMaxHeight().background(Panel)) {
                            item { GroupRow("All", group == null) { group = null } }
                            items(groups) { name -> GroupRow(name, group == name) { group = name } }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        selected?.let { player(it, Modifier.fillMaxWidth().weight(if (full) 1f else 0.6f), full, onFullScreen) }
                        if (!full) LazyColumn(Modifier.fillMaxWidth().weight(0.4f)) {
                            items(shown) { entry ->
                                Text(entry.channel.title.orEmpty(), Modifier.fillMaxWidth().testTag("channel").clickable { selected = entry }.padding(vertical = 10.dp, horizontal = 8.dp),
                                    color = if (entry == selected) Saffron else Cream, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
    if (licences) LicencesDialog { licences = false }
}

// The Android app's wording (core:designsystem security.xml).
internal const val HTTP_NOTICE_TYPING = "This address starts with http://, so it is not encrypted. People on your network, or along the way to your provider, could see your provider login and what you watch. Use https:// if your provider offers it."
internal const val HTTP_NOTICE_SOURCE = "Not encrypted (http://): your provider login and what you watch can be seen on the network."

/** True for a plain http:// address, as on Android; the app still accepts it. */
internal fun isUnencrypted(text: String): Boolean = text.trim().startsWith("http://", ignoreCase = true)

@Composable
private fun GroupRow(name: String, current: Boolean, onClick: () -> Unit) {
    Text(name, Modifier.fillMaxWidth().testTag("group").clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        color = if (current) Saffron else Cream, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

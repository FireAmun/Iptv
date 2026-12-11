package com.fireamun.iptv.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fireamun.iptv.core.designsystem.*
import com.fireamun.iptv.core.model.SourceKind
import java.util.Locale

/** What can be done with a saved playlist. */
internal class PlaylistActions(val open: (SavedPlaylist) -> Unit, val refresh: (SavedPlaylist) -> Unit, val rename: (SavedPlaylist) -> Unit, val editLogin: (SavedPlaylist) -> Unit,
    val subscription: (SavedPlaylist) -> Unit, val remove: (SavedPlaylist) -> Unit)

/**
 * The Android app's Settings page: the saved playlists and the ways to add one, how the app looks and opens, the player,
 * its keyboard shortcuts, and the app's details. Wide windows show it in two columns. Choices apply at once and are kept.
 */
@Composable
internal fun SettingsPage(settings: DesktopSettings, directory: PlaylistDirectory, unencrypted: Boolean, enabled: Boolean, actions: PlaylistActions, addSource: @Composable () -> Unit, onLicences: () -> Unit,
    modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    Box(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 900.dp
            Column(Modifier.fillMaxSize().verticalScroll(scroll).testTag("settings_page").padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PageTitle(LibraryPage.SETTINGS.label, LibraryPage.SETTINGS.caption) { AppearanceSwitch(settings) }
                val sources: @Composable ColumnScope.() -> Unit = {
                    if (directory.playlists.isNotEmpty()) PlaylistsCard(directory, unencrypted, enabled, actions)
                    CinemaCard("Add a playlist") { addSource() }
                    CinemaCard("Keyboard") { KeyboardHelp() }
                    AboutCard(onLicences)
                }
                val choices: @Composable ColumnScope.() -> Unit = {
                    CinemaCard("Display") { DisplaySettings(settings) }
                    CinemaCard("Player") { PlayerSettings(settings) }
                }
                if (wide) Row(Modifier.padding(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp), content = sources)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp), content = choices)
                } else Column(Modifier.padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(16.dp)) { sources(); choices() }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(4.dp), style = cinemaScrollbar())
    }
}

/** Light or dark, showing the one in use. Until it is pressed the app follows Windows. */
@Composable
private fun AppearanceSwitch(settings: DesktopSettings) {
    val dark = cinemaDark()
    AmarSwitch("Appearance",
        AmarSwitchSide("Light mode", "appearance_light") { CinemaIcon(CinemaSymbol.SUN, Modifier.size(22.dp), it) },
        AmarSwitchSide("Dark mode", "appearance_dark") { CinemaIcon(CinemaSymbol.MOON, Modifier.size(22.dp), it) },
        secondChosen = dark, onFlip = { settings.setDark(!dark) }, modifier = Modifier.testTag("appearance_switch"))
}

/** The saved playlists: pressing one opens it, and its menu refreshes, renames or removes it. */
@Composable
private fun PlaylistsCard(directory: PlaylistDirectory, unencrypted: Boolean, enabled: Boolean, actions: PlaylistActions) {
    val p = cinemaPalette()
    CinemaCard("Your library") {
        directory.playlists.forEach { playlist -> PlaylistRow(playlist, playlist.id == directory.activeId, enabled, actions) }
        if (unencrypted) Text(HTTP_NOTICE_SOURCE, Modifier.testTag("http_source_notice"), color = p.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PlaylistRow(playlist: SavedPlaylist, active: Boolean, enabled: Boolean, actions: PlaylistActions) {
    val p = cinemaPalette()
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().testTag("saved_playlist"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CinemaTarget({ actions.open(playlist) }, Modifier.weight(1f).testTag("saved_open"), selected = active, quiet = false, enabled = enabled) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CinemaIcon(when (playlist.kind) { SourceKind.FILE -> CinemaSymbol.FILE; SourceKind.XTREAM -> CinemaSymbol.SERVER; else -> CinemaSymbol.LINK }, tint = if (active) p.focus else p.muted)
                Column(Modifier.weight(1f)) {
                    Text(playlist.name, color = if (active) p.focus else p.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${playlist.count} entries", color = p.muted, style = MaterialTheme.typography.bodySmall)
                }
                if (active) Text("Active", color = p.focus, style = MaterialTheme.typography.labelMedium)
            }
        }
        Box {
            CinemaIconButton(CinemaSymbol.MORE, "More for ${playlist.name}", { menu = true }, Modifier.testTag("saved_menu"), enabled = enabled)
            CinemaMenu(menu, { menu = false }) {
                fun pick(action: (SavedPlaylist) -> Unit): () -> Unit = { menu = false; action(playlist) }
                CinemaMenuItem(if (playlist.kind == SourceKind.FILE) "Read the file again" else "Refresh", "saved_refresh", CinemaSymbol.REFRESH, onClick = pick(actions.refresh))
                CinemaMenuItem("Rename", "saved_rename", onClick = pick(actions.rename))
                if (playlist.kind == SourceKind.XTREAM) CinemaMenuItem("Edit login", "saved_edit_login", onClick = pick(actions.editLogin))
                if (playlist.account) CinemaMenuItem("Subscription", "saved_subscription", onClick = pick(actions.subscription))
                CinemaMenuItem("Remove", "saved_remove", danger = true, onClick = pick(actions.remove))
            }
        }
    }
}

/** The three ways to add a playlist: a server login, a web address, or a file. */
@Composable
internal fun AddSource(address: String, onAddress: (String) -> Unit, enabled: Boolean, onOpen: () -> Unit, onFile: () -> Unit, onLogin: () -> Unit, field: Modifier = Modifier) {
    val p = cinemaPalette()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CinemaButton("Server login", onLogin, Modifier.fillMaxWidth().testTag("server_login"), icon = CinemaSymbol.SERVER, enabled = enabled, primary = true)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CinemaField(address, onAddress, Modifier.weight(1f).then(field).testTag("address"), hint = "M3U web address", icon = CinemaSymbol.LINK)
            CinemaButton("Open", onOpen, Modifier.testTag("open"), enabled = enabled)
        }
        if (isUnencrypted(address)) Text(HTTP_NOTICE_TYPING, Modifier.testTag("http_notice"), color = p.muted, style = MaterialTheme.typography.bodySmall)
        CinemaButton("Choose file", onFile, Modifier.fillMaxWidth().testTag("choose_file"), icon = CinemaSymbol.FILE, enabled = enabled)
    }
}

/** The first screen, before there is a playlist: what the app is, and the ways to add one. */
@Composable
internal fun WelcomePage(modifier: Modifier = Modifier, addSource: @Composable () -> Unit) {
    val p = cinemaPalette()
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(Modifier.verticalScroll(rememberScrollState()).padding(PagePadding).widthIn(max = 1000.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CinemaIllustration(Modifier.fillMaxWidth().height(220.dp))
                Text("Your library, your screen", fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold)
                Text("Bring your own compatible sources. This player does not provide channels or content subscriptions.", color = p.muted)
            }
            CinemaCard("Add a playlist", Modifier.weight(1f)) { addSource() }
        }
    }
}

/** How the app looks and opens, as the Android app's Display section. */
@Composable
private fun DisplaySettings(settings: DesktopSettings) {
    val p = cinemaPalette()
    val choices = settings.choices
    val dark = cinemaDark()
    Labelled("Text size") {
        Choices("display_text", listOf(TextSize.SMALL to "Small", TextSize.NORMAL to "Normal", TextSize.LARGE to "Large", TextSize.EXTRA_LARGE to "Extra large"), choices.display.textSize) { size -> settings.setDisplay { it.copy(textSize = size) } }
    }
    Labelled("Highlight colour") {
        AmarChoices(AccentColour.entries.map { AmarChoice(it, it.name.lowercase(Locale.ROOT).replaceFirstChar(Char::uppercase), "display_accent_${it.name.lowercase(Locale.ROOT)}", if (dark) it.bright else it.deep) },
            choices.display.accent, { accent -> settings.setDisplay { it.copy(accent = accent) } })
    }
    Labelled("Open on") {
        Choices("settings_start", listOf(StartPage.LIVE to "Live TV", StartPage.MOVIES to "Movies", StartPage.SERIES to "Series", StartPage.FAVOURITES to "Favourites"), choices.startPage) { settings.setStartPage(it) }
        Text("A playlist without that page opens on its first one.", color = p.muted, style = MaterialTheme.typography.bodySmall)
    }
    Labelled("Live channels") {
        Choices("display_live", listOf(LiveLayout.GRID to "Grid", LiveLayout.LIST to "List"), choices.display.liveLayout) { layout -> settings.setDisplay { it.copy(liveLayout = layout) } }
    }
    Labelled("Channel logos") {
        AmarChoices(listOf(AmarChoice(true, "Show", "display_logos_show"), AmarChoice(false, "Hide", "display_logos_hide")), choices.display.liveLogos, { show -> settings.setDisplay { it.copy(liveLogos = show) } })
    }
    Labelled("Category order") {
        Choices("settings_groups", listOf(GroupOrder.A_TO_Z to "A to Z", GroupOrder.PLAYLIST to "Playlist order"), choices.groupOrder) { settings.setGroupOrder(it) }
    }
}

/** The Android app's Player settings: picture size, remembered languages, how subtitles look and the next episode. */
@Composable
internal fun PlayerSettings(settings: DesktopSettings) {
    val p = cinemaPalette()
    val choices = settings.choices
    Column(Modifier.fillMaxWidth().testTag("player_settings"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Labelled("Picture") {
            Choices("settings_picture", listOf(PictureMode.FIT to "Fit", PictureMode.FILL to "Fill", PictureMode.STRETCH to "Stretch"), choices.picture) { settings.setPicture(it) }
            Text(when (choices.picture) {
                PictureMode.FIT -> "The whole picture, with black bars when shapes differ."
                PictureMode.FILL -> "Fills the player and crops the edges."
                PictureMode.STRETCH -> "Fills the player and may distort the picture."
            }, color = p.muted, style = MaterialTheme.typography.bodySmall)
        }
        Labelled("When an episode ends") {
            AmarChoices(listOf(AmarChoice(true, "Play the next one", "settings_autoplay_on"), AmarChoice(false, "Stop", "settings_autoplay_off")), choices.autoplayNext, settings::setAutoplayNext)
        }
        Labelled("Languages") {
            Text("The player remembers the audio and subtitle languages you pick and uses them for the next videos.", color = p.muted, style = MaterialTheme.typography.bodySmall)
            Text("Audio: ${languageName(choices.audioLanguage)}", Modifier.testTag("settings_audio_language"))
            Text("Subtitles: ${if (choices.subtitlesOff) "Off" else languageName(choices.subtitleLanguage)}", Modifier.testTag("settings_subtitle_language"))
            CinemaButton("Forget languages", settings::forgetLanguages, Modifier.testTag("settings_forget_languages"), enabled = choices.remembersLanguages)
        }
        SubtitleStyleSettings(choices.subtitleStyle, settings::setSubtitleStyle)
    }
}

/** The player's settings over the player, so a look can be changed without stopping the video. */
@Composable
internal fun PlayerOptionsDialog(settings: DesktopSettings, onClose: () -> Unit) =
    CinemaDialog("Player", onClose, width = 600.dp, actions = { CinemaButton("Done", onClose, Modifier.testTag("settings_close"), primary = true) }) { PlayerSettings(settings) }

private fun languageName(tag: String?): String =
    tag?.let { Locale.forLanguageTag(it).getDisplayName(Locale.ENGLISH).takeIf(String::isNotBlank) } ?: "Automatic"

@Composable
private fun KeyboardHelp() {
    val p = cinemaPalette()
    Column(Modifier.testTag("settings_shortcuts"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SHORTCUT_HELP.forEach { (keys, action) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(96.dp)) {
                    Text(keys, Modifier.background(p.raised, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Text(action, color = p.muted)
            }
        }
        Text("They work while a video shows.", color = p.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AboutCard(onLicences: () -> Unit) {
    val p = cinemaPalette()
    CinemaCard("About") {
        AmarWordmark(p.text, fontSize = 20.sp)
        Text("Amar Iptv for Windows (preview). It is free and does not provide channels; it plays the playlists you add.", color = p.muted)
        CinemaButton("About and licences", onLicences, Modifier.testTag("licences"))
    }
}

/** Choices tagged `<tag>_<value>`, such as `subtitle_size_large`. */
@Composable
private fun <T : Enum<T>> Choices(tag: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) =
    AmarChoices(options.map { (value, label) -> AmarChoice(value, label, "${tag}_${value.name.lowercase(Locale.ROOT)}") }, selected, onSelect)

@Composable
private fun SubtitleStyleSettings(style: SubtitleStyle, onChange: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    val p = cinemaPalette()
    Column(Modifier.fillMaxWidth().testTag("subtitle_style"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Labelled("Subtitle look") {
            AmarChoices(listOf(AmarChoice(true, "Standard", "subtitle_style_standard"), AmarChoice(false, "Custom", "subtitle_style_custom")), style.standard, { standard -> onChange { it.copy(standard = standard) } })
        }
        if (!style.standard) {
            Labelled("Size") {
                Choices("subtitle_size", listOf(SubtitleSize.SMALL to "Small", SubtitleSize.NORMAL to "Normal", SubtitleSize.LARGE to "Large", SubtitleSize.EXTRA_LARGE to "Extra large"), style.size) { size -> onChange { it.copy(size = size) } }
            }
            Labelled("Colour") {
                Choices("subtitle_colour", listOf(SubtitleColour.WHITE to "White", SubtitleColour.YELLOW to "Yellow"), style.colour) { colour -> onChange { it.copy(colour = colour) } }
            }
            Labelled("Background") {
                Choices("subtitle_background", listOf(SubtitleBackground.NONE to "None", SubtitleBackground.OUTLINE to "Outline", SubtitleBackground.BOX to "Box"), style.background) { background -> onChange { it.copy(background = background) } }
            }
            Labelled("Position") {
                Choices("subtitle_position", listOf(SubtitlePosition.NORMAL to "Normal", SubtitlePosition.RAISED to "Raised"), style.position) { position -> onChange { it.copy(position = position) } }
            }
        }
        SubtitlePreview(style)
        Text("A new look restarts the video that is playing, from the same place. It applies to text subtitles; picture-based subtitles are shown as they come.",
            color = p.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Labelled(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(title, color = cinemaPalette().muted, style = MaterialTheme.typography.labelLarge)
    content()
}

/** A sample line on a dark picture, drawn as the player will draw it. */
@Composable
private fun SubtitlePreview(style: SubtitleStyle) {
    val custom = !style.standard
    val colour = if (custom) Color(0xFF000000 or style.colour.rgb.toLong()) else Color.White
    val outline = !custom || style.background == SubtitleBackground.OUTLINE
    val text = TextStyle(color = colour, fontSize = (18 * (if (custom) style.size.percent / 100f else 1f)).sp, fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center, shadow = if (outline) Shadow(Color.Black, Offset(2f, 2f), 3f) else null)
    Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Cinema.Jet, Cinema.DarkPanel, Cinema.Night)), RoundedCornerShape(12.dp))
        .testTag("subtitle_preview"), contentAlignment = Alignment.BottomCenter) {
        Text("Subtitles will look like this.", style = text, modifier = Modifier
            .padding(bottom = if (custom && style.position == SubtitlePosition.RAISED) 36.dp else 12.dp, start = 12.dp, end = 12.dp)
            .then(if (custom && style.background == SubtitleBackground.BOX) Modifier.background(Color.Black.copy(alpha = .8f), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier))
    }
}

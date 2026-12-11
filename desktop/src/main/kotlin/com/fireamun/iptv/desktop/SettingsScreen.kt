package com.fireamun.iptv.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fireamun.iptv.core.designsystem.*
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.SourceKind
import java.util.Locale

/** What can be done with a saved playlist. */
internal class PlaylistActions(val open: (SavedPlaylist) -> Unit, val refresh: (SavedPlaylist) -> Unit, val rename: (SavedPlaylist) -> Unit, val editLogin: (SavedPlaylist) -> Unit,
    val subscription: (SavedPlaylist) -> Unit, val remove: (SavedPlaylist) -> Unit)

/** The open playlist's [categories], which of them are [hidden], and how to change that. */
internal class CategoryHiding(val categories: Map<LibrarySection, List<String>>, val hidden: CategoryLocks, val change: (LibrarySection, String, Boolean) -> Unit)

/**
 * The Android app's Settings page: the saved playlists and the ways to add one, how the app looks and opens, the player,
 * its keyboard shortcuts, and the app's details. Wide windows show it in two columns. Choices apply at once and are kept.
 */
@Composable
internal fun SettingsPage(settings: DesktopSettings, directory: PlaylistDirectory, unencrypted: Boolean, enabled: Boolean, actions: PlaylistActions, hiding: CategoryHiding?, addSource: @Composable () -> Unit, onRead: (LegalDocument) -> Unit,
    modifier: Modifier = Modifier, remote: (@Composable () -> Unit)? = null) {
    val scroll = rememberScrollState()
    Box(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 900.dp
            Column(Modifier.fillMaxSize().verticalScroll(scroll).testTag("settings_page").padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PageTitle(LibraryPage.SETTINGS.label(), LibraryPage.SETTINGS.caption()) { LanguageSwitch(settings); AppearanceSwitch(settings) }
                val sources: @Composable ColumnScope.() -> Unit = {
                    if (directory.playlists.isNotEmpty()) PlaylistsCard(directory, unencrypted, enabled, actions)
                    CinemaCard(Words.addPlaylist()) { addSource() }
                    remote?.let { CinemaCard(Words.phoneRemote()) { it() } }
                    CinemaCard(Words.keyboard()) { KeyboardHelp() }
                    AboutCard(onRead)
                }
                val choices: @Composable ColumnScope.() -> Unit = {
                    CinemaCard(Words.display()) { DisplaySettings(settings); HiddenCategories(hiding) }
                    CinemaCard(Words.player()) { PlayerSettings(settings) }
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

/** Arabic or English, showing the one in use. Until it is pressed the app follows Windows. */
@Composable
internal fun LanguageSwitch(settings: DesktopSettings) {
    val arabic = AppLanguage.arabic
    val style = TextStyle(fontFamily = cinemaFont(), fontWeight = FontWeight.Bold, fontSize = 16.sp)
    AmarSwitch(Words.language(),
        AmarSwitchSide("العربية", "language_ar") { Text("ع", style = style.copy(color = it, fontSize = 18.sp)) },
        AmarSwitchSide("English", "language_en") { Text("EN", style = style.copy(color = it)) },
        secondChosen = !arabic, onFlip = { settings.setArabic(!arabic) }, modifier = Modifier.testTag("language_switch"))
}

/** Light or dark, showing the one in use. Until it is pressed the app follows Windows. */
@Composable
private fun AppearanceSwitch(settings: DesktopSettings) {
    val dark = cinemaDark()
    AmarSwitch(Words.appearance(),
        AmarSwitchSide(Words.lightMode(), "appearance_light") { CinemaIcon(CinemaSymbol.SUN, Modifier.size(22.dp), it) },
        AmarSwitchSide(Words.darkMode(), "appearance_dark") { CinemaIcon(CinemaSymbol.MOON, Modifier.size(22.dp), it) },
        secondChosen = dark, onFlip = { settings.setDark(!dark) }, modifier = Modifier.testTag("appearance_switch"))
}

/** The saved playlists: pressing one opens it, and its menu refreshes, renames or removes it. */
@Composable
private fun PlaylistsCard(directory: PlaylistDirectory, unencrypted: Boolean, enabled: Boolean, actions: PlaylistActions) {
    val p = cinemaPalette()
    CinemaCard(Words.yourLibrary()) {
        directory.playlists.forEach { playlist -> PlaylistRow(playlist, playlist.id == directory.activeId, enabled, actions) }
        if (unencrypted) Text(Words.httpSource(), Modifier.testTag("http_source_notice"), color = p.muted, style = MaterialTheme.typography.bodySmall)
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
                    Text(named(playlist.name), color = if (active) p.focus else p.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Words.entries(playlist.count), color = p.muted, style = MaterialTheme.typography.bodySmall)
                }
                if (active) Text(Words.active(), color = p.focus, style = MaterialTheme.typography.labelMedium)
            }
        }
        Box {
            CinemaIconButton(CinemaSymbol.MORE, Words.moreFor(playlist.name), { menu = true }, Modifier.testTag("saved_menu"), enabled = enabled)
            CinemaMenu(menu, { menu = false }) {
                fun pick(action: (SavedPlaylist) -> Unit): () -> Unit = { menu = false; action(playlist) }
                CinemaMenuItem(if (playlist.kind == SourceKind.FILE) Words.readAgain() else Words.refresh(), "saved_refresh", CinemaSymbol.REFRESH, onClick = pick(actions.refresh))
                CinemaMenuItem(Words.rename(), "saved_rename", onClick = pick(actions.rename))
                if (playlist.kind == SourceKind.XTREAM) CinemaMenuItem(Words.editLogin(), "saved_edit_login", onClick = pick(actions.editLogin))
                if (playlist.account) CinemaMenuItem(Words.subscription(), "saved_subscription", onClick = pick(actions.subscription))
                CinemaMenuItem(Words.remove(), "saved_remove", danger = true, onClick = pick(actions.remove))
            }
        }
    }
}

/** The three ways to add a playlist: a server login, a web address, or a file. */
@Composable
internal fun AddSource(address: String, onAddress: (String) -> Unit, enabled: Boolean, onOpen: () -> Unit, onFile: () -> Unit, onLogin: () -> Unit, field: Modifier = Modifier) {
    val p = cinemaPalette()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CinemaButton(Words.serverLogin(), onLogin, Modifier.fillMaxWidth().testTag("server_login"), icon = CinemaSymbol.SERVER, enabled = enabled, primary = true)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CinemaField(address, onAddress, Modifier.weight(1f).then(field).testTag("address"), hint = Words.webAddress(), icon = CinemaSymbol.LINK, address = true)
            CinemaButton(Words.open(), onOpen, Modifier.testTag("open"), enabled = enabled)
        }
        if (isUnencrypted(address)) Text(Words.httpTyping(), Modifier.testTag("http_notice"), color = p.muted, style = MaterialTheme.typography.bodySmall)
        CinemaButton(Words.chooseFile(), onFile, Modifier.fillMaxWidth().testTag("choose_file"), icon = CinemaSymbol.FILE, enabled = enabled)
    }
}

/** The first screen, before there is a playlist: what the app is, and the ways to add one. */
@Composable
internal fun WelcomePage(settings: DesktopSettings, modifier: Modifier = Modifier, addSource: @Composable () -> Unit) {
    val p = cinemaPalette()
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(Modifier.verticalScroll(rememberScrollState()).padding(PagePadding).widthIn(max = 1000.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LanguageSwitch(settings)
                CinemaIllustration(Modifier.fillMaxWidth().height(220.dp))
                Text(Words.welcomeTitle(), fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold)
                Text(Words.welcomeBody(), color = p.muted)
            }
            CinemaCard(Words.addPlaylist(), Modifier.weight(1f)) { addSource() }
        }
    }
}

/** How the app looks and opens, as the Android app's Display section. */
@Composable
private fun DisplaySettings(settings: DesktopSettings) {
    val p = cinemaPalette()
    val choices = settings.choices
    val dark = cinemaDark()
    Labelled(Words.textSize()) {
        Choices("display_text", listOf(TextSize.SMALL to Words.small, TextSize.NORMAL to Words.normal, TextSize.LARGE to Words.large, TextSize.EXTRA_LARGE to Words.extraLarge), choices.display.textSize) { size -> settings.setDisplay { it.copy(textSize = size) } }
    }
    Labelled(Words.highlight()) {
        AmarChoices(AccentColour.entries.map { AmarChoice(it, accentName(it)(), "display_accent_${it.name.lowercase(Locale.ROOT)}", if (dark) it.bright else it.deep) },
            choices.display.accent, { accent -> settings.setDisplay { it.copy(accent = accent) } })
    }
    Labelled(Words.openOn()) {
        Choices("settings_start", listOf(StartPage.LIVE to Words.live, StartPage.MOVIES to Words.movies, StartPage.SERIES to Words.series, StartPage.FAVOURITES to Words.favourites), choices.startPage) { settings.setStartPage(it) }
        Text(Words.openOnDetail(), color = p.muted, style = MaterialTheme.typography.bodySmall)
    }
    Labelled(Words.liveChannels()) {
        Choices("display_live", listOf(LiveLayout.GRID to Words.grid, LiveLayout.LIST to Words.list), choices.display.liveLayout) { layout -> settings.setDisplay { it.copy(liveLayout = layout) } }
    }
    Labelled(Words.channelLogos()) {
        AmarChoices(listOf(AmarChoice(true, Words.show(), "display_logos_show"), AmarChoice(false, Words.hide(), "display_logos_hide")), choices.display.liveLogos, { show -> settings.setDisplay { it.copy(liveLogos = show) } })
    }
    Labelled(Words.categoryOrder()) {
        Choices("settings_groups", listOf(GroupOrder.A_TO_Z to Words.aToZ, GroupOrder.PLAYLIST to Words.playlistOrder), choices.groupOrder) { settings.setGroupOrder(it) }
    }
}

/** One button for each kind of item, which opens its categories to tick the ones to hide. [hiding] is null while no playlist is open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HiddenCategories(hiding: CategoryHiding?) {
    val p = cinemaPalette()
    var choosing by remember { mutableStateOf<LibrarySection?>(null) }
    Labelled(Words.hiddenCategories()) {
        Text(if (hiding == null) Words.hiddenNoPlaylist() else Words.hiddenCategoriesDetail(), Modifier.testTag("hidden_detail"), color = p.muted, style = MaterialTheme.typography.bodySmall)
        if (hiding != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LibrarySection.entries.forEach { section ->
                val names = hiding.categories.getValue(section)
                // Only the ones the playlist still has, so the number matches the ticks in the list.
                val count = hiding.hidden.labels(section.kind).let { hidden -> names.count { it in hidden } }
                CinemaButton(Words.hiddenCount(section.label(), count), { choosing = section }, Modifier.testTag("hide_${section.name.lowercase(Locale.ROOT)}"), enabled = names.isNotEmpty())
            }
        }
    }
    val section = choosing
    if (hiding != null && section != null) {
        val hidden = hiding.hidden.labels(section.kind)
        CategoryPicker(hiding.categories.getValue(section), null, title = Words.categoriesToHide(), checked = hidden, onDismiss = { choosing = null },
            onSelect = { name -> if (name != null) hiding.change(section, name, name !in hidden) })
    }
}

private fun accentName(accent: AccentColour): Phrase = when (accent) {
    AccentColour.SAFFRON -> Words.saffron; AccentColour.TEAL -> Words.teal; AccentColour.CORAL -> Words.coral
    AccentColour.VIOLET -> Words.violet; AccentColour.SKY -> Words.sky
}

/** The Android app's Player settings: picture size, remembered languages, how subtitles look and the next episode. */
@Composable
internal fun PlayerSettings(settings: DesktopSettings) {
    val p = cinemaPalette()
    val choices = settings.choices
    Column(Modifier.fillMaxWidth().testTag("player_settings"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Labelled(Words.picture()) {
            Choices("settings_picture", listOf(PictureMode.FIT to Words.fit, PictureMode.FILL to Words.fill, PictureMode.STRETCH to Words.stretch), choices.picture) { settings.setPicture(it) }
            Text(when (choices.picture) {
                PictureMode.FIT -> Words.fitDetail()
                PictureMode.FILL -> Words.fillDetail()
                PictureMode.STRETCH -> Words.stretchDetail()
            }, color = p.muted, style = MaterialTheme.typography.bodySmall)
        }
        Labelled(Words.whenEpisodeEnds()) {
            AmarChoices(listOf(AmarChoice(true, Words.playNextOne(), "settings_autoplay_on"), AmarChoice(false, Words.stop(), "settings_autoplay_off")), choices.autoplayNext, settings::setAutoplayNext)
        }
        Labelled(Words.languages()) {
            Text(Words.languagesDetail(), color = p.muted, style = MaterialTheme.typography.bodySmall)
            Text(Words.audioIs(languageName(choices.audioLanguage)), Modifier.testTag("settings_audio_language"))
            Text(Words.subtitlesAre(if (choices.subtitlesOff) Words.off() else languageName(choices.subtitleLanguage)), Modifier.testTag("settings_subtitle_language"))
            CinemaButton(Words.forgetLanguages(), settings::forgetLanguages, Modifier.testTag("settings_forget_languages"), enabled = choices.remembersLanguages)
        }
        SubtitleStyleSettings(choices.subtitleStyle, settings::setSubtitleStyle)
    }
}

/** The player's settings over the player, so a look can be changed without stopping the video. */
@Composable
internal fun PlayerOptionsDialog(settings: DesktopSettings, onClose: () -> Unit) =
    CinemaDialog(Words.player(), onClose, width = 600.dp, actions = { CinemaButton(Words.done(), onClose, Modifier.testTag("settings_close"), primary = true) }) { PlayerSettings(settings) }

/** Streams often name a language with three letters ("ara"); Java has Arabic names only for the two-letter form ("ar"). */
internal fun languageName(tag: String?): String {
    val stated = Locale.forLanguageTag(tag ?: return Words.automatic())
    val short = Locale.getISOLanguages().firstOrNull { it != stated.language && Locale.forLanguageTag(it).isO3Language == stated.language }
    val language = if (short == null) stated else Locale.Builder().setLocale(stated).setLanguage(short).build()
    return language.getDisplayName(AppLanguage.locale).ifBlank { Words.automatic() }
}

@Composable
private fun KeyboardHelp() {
    val p = cinemaPalette()
    Column(Modifier.testTag("settings_shortcuts"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SHORTCUT_HELP.forEach { (keys, action) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(96.dp)) {
                    // "← →" keeps its order in Arabic, as the keys sit on the keyboard.
                    Text(keys, Modifier.background(p.raised, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Ltr), fontWeight = FontWeight.Bold)
                }
                Text(action(), color = p.muted)
            }
        }
        Text(Words.keyboardDetail(), color = p.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AboutCard(onRead: (LegalDocument) -> Unit) {
    val p = cinemaPalette()
    CinemaCard(Words.about()) {
        AmarWordmark(p.text, fontSize = 20.sp)
        Text(Words.aboutBody(), color = p.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CinemaButton(Words.terms(), { onRead(LegalDocument.TERMS) }, Modifier.testTag("about_terms"))
            CinemaButton(Words.privacy(), { onRead(LegalDocument.PRIVACY) }, Modifier.testTag("about_privacy"))
            CinemaButton(Words.notices(), { onRead(LegalDocument.NOTICES) }, Modifier.testTag("licences"))
        }
        // Selectable, to copy the address.
        SelectionContainer { Text(Words.support(AmarLegal.SUPPORT_EMAIL), Modifier.testTag("about_support"), color = p.muted) }
        APP_VERSION?.let { Text(Words.version(it), Modifier.testTag("about_version"), color = p.muted, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Set by the installed app's launcher; null when it runs from the source code. */
private val APP_VERSION: String? = System.getProperty("jpackage.app-version")

/** Choices tagged `<tag>_<value>`, such as `subtitle_size_large`. */
@Composable
private fun <T : Enum<T>> Choices(tag: String, options: List<Pair<T, Phrase>>, selected: T, onSelect: (T) -> Unit) =
    AmarChoices(options.map { (value, label) -> AmarChoice(value, label(), "${tag}_${value.name.lowercase(Locale.ROOT)}") }, selected, onSelect)

@Composable
private fun SubtitleStyleSettings(style: SubtitleStyle, onChange: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    val p = cinemaPalette()
    Column(Modifier.fillMaxWidth().testTag("subtitle_style"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Labelled(Words.subtitleLook()) {
            AmarChoices(listOf(AmarChoice(true, Words.standard(), "subtitle_style_standard"), AmarChoice(false, Words.custom(), "subtitle_style_custom")), style.standard, { standard -> onChange { it.copy(standard = standard) } })
        }
        if (!style.standard) {
            Labelled(Words.size()) {
                Choices("subtitle_size", listOf(SubtitleSize.SMALL to Words.small, SubtitleSize.NORMAL to Words.normal, SubtitleSize.LARGE to Words.large, SubtitleSize.EXTRA_LARGE to Words.extraLarge), style.size) { size -> onChange { it.copy(size = size) } }
            }
            Labelled(Words.colour()) {
                Choices("subtitle_colour", listOf(SubtitleColour.WHITE to Words.white, SubtitleColour.YELLOW to Words.yellow), style.colour) { colour -> onChange { it.copy(colour = colour) } }
            }
            Labelled(Words.background()) {
                Choices("subtitle_background", listOf(SubtitleBackground.NONE to Words.none, SubtitleBackground.OUTLINE to Words.outline, SubtitleBackground.BOX to Words.box), style.background) { background -> onChange { it.copy(background = background) } }
            }
            Labelled(Words.position()) {
                Choices("subtitle_position", listOf(SubtitlePosition.NORMAL to Words.normal, SubtitlePosition.RAISED to Words.raised), style.position) { position -> onChange { it.copy(position = position) } }
            }
        }
        SubtitlePreview(style)
        Text(Words.subtitleDetail(),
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
        Text(Words.subtitleSample(), style = text, modifier = Modifier
            .padding(bottom = if (custom && style.position == SubtitlePosition.RAISED) 36.dp else 12.dp, start = 12.dp, end = 12.dp)
            .then(if (custom && style.background == SubtitleBackground.BOX) Modifier.background(Color.Black.copy(alpha = .8f), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier))
    }
}

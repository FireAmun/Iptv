package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * The Android app's Display and Player settings for Windows: the page a playlist opens on and the group order, picture
 * size for every video, the languages the player remembers, how subtitles look and whether the next episode starts by
 * itself, with the player's keyboard shortcuts. Changes apply at once and are kept for the next launch.
 */
@Composable
fun SettingsDialog(settings: DesktopSettings, onClose: () -> Unit) {
    val choices = settings.choices
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Settings") },
        text = {
            Column(Modifier.widthIn(min = 520.dp).verticalScroll(rememberScrollState()).testTag("player_settings"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Used for every playlist and video on this computer.", color = Sand, style = MaterialTheme.typography.bodyMedium)

                Heading("Library")
                Labelled("Open on") {
                    Chips("settings_start", listOf(StartPage.LIVE to "Live TV", StartPage.MOVIES to "Movies", StartPage.SERIES to "Series",
                        StartPage.FAVOURITES to "Favourites"), choices.startPage, settings::setStartPage)
                }
                Text("A playlist without that section opens on its first one.", color = Sand, style = MaterialTheme.typography.bodySmall)
                Labelled("Groups") {
                    Chips("settings_groups", listOf(GroupOrder.A_TO_Z to "A to Z", GroupOrder.PLAYLIST to "Playlist order"), choices.groupOrder, settings::setGroupOrder)
                }

                Heading("Picture")
                PictureMode.entries.forEach { mode ->
                    val (label, detail) = when (mode) {
                        PictureMode.FIT -> "Fit" to "The whole picture, with black bars when shapes differ."
                        PictureMode.FILL -> "Fill" to "Fills the player and crops the edges."
                        PictureMode.STRETCH -> "Stretch" to "Fills the player and may distort the picture."
                    }
                    OptionRow(label, detail, choices.picture == mode, "settings_picture_${mode.name.lowercase(Locale.ROOT)}") { settings.setPicture(mode) }
                }

                Heading("Languages")
                Text("The player remembers the audio and subtitle languages you pick and uses them for the next videos.", color = Sand, style = MaterialTheme.typography.bodySmall)
                Text("Audio: ${languageName(choices.audioLanguage)}", Modifier.testTag("settings_audio_language"), color = Cream)
                Text("Subtitles: ${if (choices.subtitlesOff) "Off" else languageName(choices.subtitleLanguage)}", Modifier.testTag("settings_subtitle_language"), color = Cream)
                OutlinedButton(onClick = settings::forgetLanguages, Modifier.testTag("settings_forget_languages"), enabled = choices.remembersLanguages) {
                    Text("Forget languages")
                }

                SubtitleStyleSettings(choices.subtitleStyle, settings::setSubtitleStyle)

                Heading("Next episode")
                OptionRow("Play it automatically", "When an episode ends, the next one in its series starts after 10 seconds.",
                    choices.autoplayNext, "settings_autoplay_on") { settings.setAutoplayNext(true) }
                OptionRow("Stop at the end", null, !choices.autoplayNext, "settings_autoplay_off") { settings.setAutoplayNext(false) }

                Heading("Keyboard")
                Column(Modifier.testTag("settings_shortcuts"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SHORTCUT_HELP.forEach { (keys, action) ->
                        Row {
                            Text(keys, Modifier.width(96.dp), color = Cream, fontWeight = FontWeight.SemiBold)
                            Text(action, color = Sand)
                        }
                    }
                    Text("They work while a video shows, unless you are typing in the address or search.", color = Sand, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = onClose, Modifier.testTag("settings_close")) { Text("Done") } },
    )
}

private fun languageName(tag: String?): String =
    tag?.let { Locale.forLanguageTag(it).getDisplayName(Locale.ENGLISH).takeIf(String::isNotBlank) } ?: "Automatic"

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 8.dp), color = Saffron, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun OptionRow(label: String, detail: String?, selected: Boolean, tag: String, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).testTag(tag).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(label, color = Cream)
            detail?.let { Text(it, color = Sand, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Choices tagged `<tag>_<value>`, such as `subtitle_size_large`. */
@Composable
private fun <T : Enum<T>> Chips(tag: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(value == selected, onClick = { onSelect(value) }, label = { Text(label) },
                modifier = Modifier.testTag("${tag}_${value.name.lowercase(Locale.ROOT)}"))
        }
    }
}

@Composable
private fun SubtitleStyleSettings(style: SubtitleStyle, onChange: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("subtitle_style"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading("Subtitle look")
        OptionRow("Standard", "VLC's own look, keeping a stream's own colours.", style.standard, "subtitle_style_standard") { onChange { it.copy(standard = true) } }
        OptionRow("Custom", null, !style.standard, "subtitle_style_custom") { onChange { it.copy(standard = false) } }
        if (!style.standard) {
            Labelled("Size") {
                Chips("subtitle_size", listOf(SubtitleSize.SMALL to "Small", SubtitleSize.NORMAL to "Normal", SubtitleSize.LARGE to "Large", SubtitleSize.EXTRA_LARGE to "Extra large"), style.size) { size -> onChange { it.copy(size = size) } }
            }
            Labelled("Colour") {
                Chips("subtitle_colour", listOf(SubtitleColour.WHITE to "White", SubtitleColour.YELLOW to "Yellow"), style.colour) { colour -> onChange { it.copy(colour = colour) } }
            }
            Labelled("Background") {
                Chips("subtitle_background", listOf(SubtitleBackground.NONE to "None", SubtitleBackground.OUTLINE to "Outline", SubtitleBackground.BOX to "Box"), style.background) { background -> onChange { it.copy(background = background) } }
            }
            Labelled("Position") {
                Chips("subtitle_position", listOf(SubtitlePosition.NORMAL to "Normal", SubtitlePosition.RAISED to "Raised"), style.position) { position -> onChange { it.copy(position = position) } }
            }
        }
        SubtitlePreview(style)
        Text("A new look restarts the video that is playing, from the same place. It applies to text subtitles; picture-based subtitles are shown as they come.",
            color = Sand, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Labelled(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, color = Sand, style = MaterialTheme.typography.labelLarge)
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
    Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color(0xFF1B1B1B), Panel, Night)), RoundedCornerShape(12.dp))
        .testTag("subtitle_preview"), contentAlignment = Alignment.BottomCenter) {
        Text("Subtitles will look like this.", style = text, modifier = Modifier
            .padding(bottom = if (custom && style.position == SubtitlePosition.RAISED) 36.dp else 12.dp, start = 12.dp, end = 12.dp)
            .then(if (custom && style.background == SubtitleBackground.BOX) Modifier.background(Color.Black.copy(alpha = .8f), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier))
    }
}

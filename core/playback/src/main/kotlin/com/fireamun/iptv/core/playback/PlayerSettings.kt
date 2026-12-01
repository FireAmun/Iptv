package com.fireamun.iptv.core.playback

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.designsystem.AmarChoice
import com.fireamun.iptv.core.designsystem.AmarChoices
import com.fireamun.iptv.core.designsystem.cinemaPalette
import java.util.Locale
import com.fireamun.iptv.core.designsystem.R as DR

/**
 * The Player section of Settings: picture size for every video, the languages the player remembers, the subtitle style
 * and whether the next episode plays by itself.
 */
@Composable
fun PlayerSettings() {
    val p = cinemaPalette()
    val preferences = PlayerPreferences.get(LocalContext.current)
    val choices by preferences.choices.collectAsState()
    val locale = LocalLocale.current.platformLocale
    val automatic = stringResource(R.string.player_settings_automatic)
    fun languageName(tag: String?) = tag?.let { Locale.forLanguageTag(it).getDisplayName(locale).takeIf(String::isNotBlank) } ?: automatic
    Column(Modifier.fillMaxWidth().testTag("player_settings"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(DR.string.player_settings_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.player_settings_description), color = p.muted, style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.player_picture), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PictureMode.entries.forEach { mode ->
                TrackRow(stringResource(pictureLabel(mode)), choices.picture == mode, Modifier.testTag("settings_picture_${mode.name.lowercase(Locale.ROOT)}"),
                    stringResource(pictureDetail(mode))) { preferences.setPicture(mode) }
            }
        }
        Text(stringResource(R.string.player_settings_audio, languageName(choices.audioLanguage)), modifier = Modifier.testTag("settings_audio_language"))
        Text(stringResource(R.string.player_settings_subtitles,
            if (choices.subtitlesOff) stringResource(R.string.player_track_off) else languageName(choices.subtitleLanguage)),
            modifier = Modifier.testTag("settings_subtitle_language"))
        // Always shown and enabled (forgetting nothing is harmless) so a TV remote keeps its focus after pressing it.
        OutlinedButton(onClick = preferences::forgetLanguages,
            modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = true }.testTag("settings_forget_languages")) {
            Text(stringResource(R.string.player_settings_forget), color = if (choices.remembersLanguages) p.text else p.muted)
        }
        SubtitleStyleSettings(choices.subtitleStyle, preferences::setSubtitleStyle)
        Text(stringResource(R.string.player_next_episode), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        AmarChoices(listOf(AmarChoice(true, stringResource(R.string.player_next_episode_on), "settings_autoplay_on"),
            AmarChoice(false, stringResource(R.string.player_next_episode_off), "settings_autoplay_off")), choices.autoplayNext, preferences::setAutoplayNext)
        Text(stringResource(R.string.player_next_episode_detail), color = p.muted, style = MaterialTheme.typography.bodySmall)
    }
}

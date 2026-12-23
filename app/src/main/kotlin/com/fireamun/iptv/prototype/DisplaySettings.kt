package com.fireamun.iptv.prototype

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.designsystem.*
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.LibraryTab
import kotlinx.coroutines.launch
import java.util.Locale
import com.fireamun.iptv.core.designsystem.R as DR

/** The saved display choices, provided at the root of the library screens. */
internal val LocalDisplayChoices = staticCompositionLocalOf { DisplayChoices() }

internal fun StartPage.tab(television: Boolean) = when (this) {
    StartPage.HOME -> if (television) LibraryTab.LIVE else LibraryTab.HOME
    StartPage.LIVE -> LibraryTab.LIVE
    StartPage.MOVIES -> LibraryTab.MOVIES
    StartPage.SERIES -> LibraryTab.SERIES
    StartPage.FAVOURITES -> LibraryTab.FAVOURITES
}

/** The Display section of Settings, shared by phone and TV. Every choice applies at once and stays on this device. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DisplaySettings(television: Boolean, sourceId: String?, hidden: HiddenCategories, loadCategories: suspend (ContentKind) -> List<String>) {
    val p = cinemaPalette()
    val preferences = DisplayPreferences.get(LocalContext.current)
    val choices by preferences.choices.collectAsState()
    val revision by hidden.revision.collectAsState()
    val hiddenLabels = remember(revision, sourceId) { hidden.labels(sourceId) }
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf<Pair<ContentKind, List<String>>?>(null) }
    val dark = isSystemInDarkTheme()
    fun change(update: (DisplayChoices) -> DisplayChoices) = preferences.update(update)
    Column(Modifier.fillMaxWidth().testTag("display_settings"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(DR.string.display_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(DR.string.display_description), color = p.muted, style = MaterialTheme.typography.bodyMedium)

        Labelled(DR.string.display_text_size) {
            AmarChoices(TextSize.entries.map { AmarChoice(it, stringResource(textSizeLabel(it)), "display_text_${it.tagName()}") }, choices.textSize, { size -> change { it.copy(textSize = size) } })
            Text(stringResource(DR.string.display_text_detail), color = p.muted, style = MaterialTheme.typography.bodySmall)
        }
        Labelled(DR.string.display_accent) {
            AmarChoices(AccentColour.entries.map { AmarChoice(it, stringResource(accentLabel(it)), "display_accent_${it.tagName()}", if (dark) it.bright else it.deep) },
                choices.accent, { accent -> change { it.copy(accent = accent) } })
        }
        Labelled(DR.string.display_start_page) {
            val pages = StartPage.entries.filterNot { television && it == StartPage.HOME }
            AmarChoices(pages.map { AmarChoice(it, stringResource(startLabel(it)), "display_start_${it.tagName()}") }, choices.startPage.takeIf { it in pages } ?: StartPage.LIVE, { page -> change { it.copy(startPage = page) } })
        }
        Labelled(DR.string.display_live_layout) {
            AmarChoices(listOf(AmarChoice(LiveLayout.LIST, stringResource(DR.string.display_live_list), "display_live_list"),
                AmarChoice(LiveLayout.GRID, stringResource(DR.string.display_live_grid), "display_live_grid")), choices.liveLayout, { layout -> change { it.copy(liveLayout = layout) } })
        }
        Labelled(DR.string.display_live_logos) {
            AmarChoices(listOf(AmarChoice(true, stringResource(DR.string.display_logos_show), "display_logos_show"),
                AmarChoice(false, stringResource(DR.string.display_logos_hide), "display_logos_hide")), choices.liveLogos, { show -> change { it.copy(liveLogos = show) } })
        }

        Text(stringResource(DR.string.display_hidden), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(DR.string.display_hidden_detail), color = p.muted, style = MaterialTheme.typography.bodySmall)
        if (sourceId == null) Text(stringResource(DR.string.display_hidden_no_source), color = p.muted)
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(ContentKind.LIVE to R.string.nav_live, ContentKind.MOVIE to R.string.nav_movies, ContentKind.SERIES to R.string.nav_series).forEach { (kind, label) ->
                OutlinedButton(onClick = { scope.launch { choosing = kind to loadCategories(kind) } },
                    modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = true }.testTag("display_hide_${kind.name.lowercase(Locale.ROOT)}")) {
                    Text(stringResource(DR.string.display_hidden_count, stringResource(label), hiddenLabels.labels(kind).size), color = p.text)
                }
            }
        }
    }
    choosing?.let { (kind, categories) ->
        val id = sourceId
        if (id == null) { choosing = null; return@let }
        if (categories.isEmpty()) AlertDialog(onDismissRequest = { choosing = null }, text = { Text(stringResource(DR.string.display_hidden_empty)) },
            confirmButton = { TextButton(onClick = { choosing = null }) { Text(stringResource(DR.string.display_done)) } })
        else CategoryPicker(categories, null, television, title = stringResource(DR.string.display_hidden_choose),
            checked = hiddenLabels.labels(kind), onDismiss = { choosing = null },
            onSelect = { label -> if (label != null) hidden.set(id, kind, label, label !in hidden.labels(id).labels(kind)) })
    }
}

@Composable
private fun Labelled(title: Int, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(title), color = cinemaPalette().muted, style = MaterialTheme.typography.labelLarge)
    content()
}

private fun Enum<*>.tagName() = name.lowercase(Locale.ROOT)

private fun textSizeLabel(size: TextSize) = when (size) {
    TextSize.SMALL -> DR.string.display_text_small
    TextSize.NORMAL -> DR.string.display_text_normal
    TextSize.LARGE -> DR.string.display_text_large
    TextSize.EXTRA_LARGE -> DR.string.display_text_extra_large
}
private fun accentLabel(accent: AccentColour) = when (accent) {
    AccentColour.SAFFRON -> DR.string.display_accent_saffron
    AccentColour.TEAL -> DR.string.display_accent_teal
    AccentColour.CORAL -> DR.string.display_accent_coral
    AccentColour.VIOLET -> DR.string.display_accent_violet
    AccentColour.SKY -> DR.string.display_accent_sky
}
private fun startLabel(page: StartPage) = when (page) {
    StartPage.HOME -> R.string.nav_home
    StartPage.LIVE -> R.string.nav_live
    StartPage.MOVIES -> R.string.nav_movies
    StartPage.SERIES -> R.string.nav_series
    StartPage.FAVOURITES -> R.string.nav_favourites
}

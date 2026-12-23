package com.fireamun.iptv.core.playback

import kotlinx.coroutines.delay
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTrackNameProvider
import com.fireamun.iptv.core.designsystem.Cinema
import com.fireamun.iptv.core.designsystem.CinemaIcon
import com.fireamun.iptv.core.designsystem.CinemaSymbol
import com.fireamun.iptv.core.designsystem.cinemaFont
import com.fireamun.iptv.core.designsystem.cinemaPalette
import java.util.Locale

@OptIn(UnstableApi::class)
private data class TrackChoice(val group: TrackGroup, val index: Int, val format: Format)
@OptIn(UnstableApi::class)
private data class TrackSnapshot(val tracks: Tracks, val parameters: TrackSelectionParameters, val canSelect: Boolean)

@OptIn(UnstableApi::class)
private fun Player.trackSnapshot() = TrackSnapshot(
    if (isCommandAvailable(Player.COMMAND_GET_TRACKS)) currentTracks else Tracks.EMPTY,
    trackSelectionParameters,
    isCommandAvailable(Player.COMMAND_GET_TRACKS) &&
        isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS) && playerError == null,
)

@OptIn(UnstableApi::class)
private fun supportedChoices(tracks: Tracks, type: Int): List<TrackChoice> =
    tracks.groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
            TrackChoice(group.mediaTrackGroup, index, group.getTrackFormat(index))
        }
    }

/** Changes only the active player's selected track type; no media replacement or seek. */
@OptIn(UnstableApi::class)
@Composable
internal fun PlayerTrackControls(
    player: Player?,
    television: Boolean,
    modifier: Modifier = Modifier,
    onMinimize: (() -> Unit)? = null,
    visible: Boolean = true,
) {
    val latestPlayer by rememberUpdatedState(player)
    key(player) {
        PlayerTrackControlsContent(player, { latestPlayer === player }, television, modifier, onMinimize, visible)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerTrackControlsContent(
    player: Player?,
    isCurrent: () -> Boolean,
    television: Boolean,
    modifier: Modifier,
    onMinimize: (() -> Unit)?,
    visible: Boolean,
) {
    var snapshot by remember(player) { mutableStateOf(player?.trackSnapshot()) }
    var attached by remember { mutableStateOf(false) }
    var requestedType by remember { mutableStateOf<Int?>(null) }
    var restoreType by remember { mutableStateOf<Int?>(null) }
    val parentWindow = LocalWindowInfo.current
    val audioFocus = remember { FocusRequester() }
    val textFocus = remember { FocusRequester() }
    val videoFocus = remember { FocusRequester() }
    val pictureFocus = remember { FocusRequester() }
    val context = LocalContext.current
    val preferences = PlayerPreferences.get(context)
    val defaults = remember { TrackSelectionParameters.getDefaults(context) }
    val choices by preferences.choices.collectAsState()
    var choosingPicture by remember { mutableStateOf(false) }
    var restorePicture by remember { mutableStateOf(false) }
    val sleepFocus = remember { FocusRequester() }
    val sleepTimer = SleepTimer.instance
    val sleepEnd by sleepTimer.endsAt.collectAsState()
    var sleepMinutes by remember { mutableStateOf<Int?>(null) }
    var choosingSleep by remember { mutableStateOf(false) }
    var restoreSleep by remember { mutableStateOf(false) }
    LaunchedEffect(sleepEnd) {
        while (true) {
            sleepMinutes = sleepTimer.minutesLeft()
            if (sleepMinutes == null) break
            delay(15_000)
        }
    }
    fun origin(type: Int) = when (type) {
        C.TRACK_TYPE_AUDIO -> audioFocus
        C.TRACK_TYPE_TEXT -> textFocus
        else -> videoFocus
    }
    fun dismiss() {
        restoreType = requestedType
        requestedType = null
    }
    DisposableEffect(player) {
        attached = true
        fun refresh() {
            if (attached && isCurrent()) snapshot = player?.trackSnapshot()
        }
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (!attached || !isCurrent()) return
                val oldGroups = snapshot?.tracks?.groups?.map { it.mediaTrackGroup }
                if (oldGroups != tracks.groups.map { it.mediaTrackGroup }) dismiss()
                refresh()
            }
            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) = refresh()
            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) = refresh()
            override fun onPlayerError(error: PlaybackException) { dismiss(); refresh() }
        }
        player?.addListener(listener)
        refresh()
        onDispose { attached = false; player?.removeListener(listener) }
    }
    LaunchedEffect(restorePicture, parentWindow.isWindowFocused) {
        if (television && restorePicture && parentWindow.isWindowFocused) {
            withFrameNanos { }
            pictureFocus.requestFocus()
            restorePicture = false
        }
    }
    LaunchedEffect(restoreSleep, parentWindow.isWindowFocused) {
        if (television && restoreSleep && parentWindow.isWindowFocused) {
            withFrameNanos { }
            sleepFocus.requestFocus()
            restoreSleep = false
        }
    }
    LaunchedEffect(restoreType, parentWindow.isWindowFocused) {
        val type = restoreType
        if (television && type != null && parentWindow.isWindowFocused && isCurrent()) {
            withFrameNanos { }
            origin(type).requestFocus()
            restoreType = null
        }
    }
    val canSelect = snapshot?.canSelect == true
    // An open list stays when the buttons behind it leave.
    if (visible) Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(if (television) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PlayerButton(CinemaSymbol.AUDIO, stringResource(R.string.player_audio), television, Modifier.focusRequester(audioFocus).testTag("player_audio"), canSelect) {
            requestedType = C.TRACK_TYPE_AUDIO
        }
        PlayerButton(CinemaSymbol.SUBTITLES, stringResource(R.string.player_subtitles), television, Modifier.focusRequester(textFocus).testTag("player_subtitles"), canSelect) {
            requestedType = C.TRACK_TYPE_TEXT
        }
        PlayerButton(CinemaSymbol.QUALITY, stringResource(R.string.player_quality), television, Modifier.focusRequester(videoFocus).testTag("player_quality"), canSelect) {
            requestedType = C.TRACK_TYPE_VIDEO
        }
        PlayerButton(CinemaSymbol.PICTURE, stringResource(R.string.player_picture), television, Modifier.focusRequester(pictureFocus).testTag("player_picture"), true) {
            choosingPicture = true
        }
        if (!television && onMinimize != null) {
            PlayerButton(CinemaSymbol.SMALL_PLAYER, stringResource(R.string.player_minimize), false, Modifier.testTag("player_pip"), true, onClick = onMinimize)
        }
        val sleepLabel = sleepMinutes?.let { stringResource(R.string.player_sleep_left, it) } ?: stringResource(R.string.player_sleep)
        PlayerButton(CinemaSymbol.MOON, sleepLabel, television, Modifier.focusRequester(sleepFocus).testTag("player_sleep"), true, sleepMinutes?.toString()) {
            choosingSleep = true
        }
    }
    val type = requestedType
    val current = snapshot
    if (type != null && player != null && current != null) {
        TrackDialog(type, current, television, onDismiss = ::dismiss) { choice, disabled ->
            // A dialog action can outlive a source update or the concrete lifecycle player.
            if (attached && isCurrent() && player.isCommandAvailable(Player.COMMAND_GET_TRACKS) &&
                player.currentTracks.groups.map { it.mediaTrackGroup } == current.tracks.groups.map { it.mediaTrackGroup } &&
                player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS) && player.playerError == null) {
                val validChoice = choice == null || supportedChoices(player.currentTracks, type).any {
                    it.group == choice.group && it.index == choice.index
                }
                if (validChoice) {
                    val builder = player.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(type).setTrackTypeDisabled(type, disabled)
                    if (choice != null) builder.setOverrideForType(TrackSelectionOverride(choice.group, choice.index))
                    // Auto also swaps a remembered language this video started with for the player's own default.
                    else if (!disabled && type == C.TRACK_TYPE_AUDIO) builder.setPreferredAudioLanguages(*defaults.preferredAudioLanguages.toTypedArray())
                    else if (!disabled && type == C.TRACK_TYPE_TEXT) builder.setPreferredTextLanguages(*defaults.preferredTextLanguages.toTypedArray())
                    player.trackSelectionParameters = builder.build()
                    // The language is kept for the next videos; the exact track only for this one.
                    when (type) {
                        C.TRACK_TYPE_AUDIO -> preferences.audioChosen(choice?.format?.language, automatic = choice == null)
                        C.TRACK_TYPE_TEXT -> preferences.subtitlesChosen(choice?.format?.language, automatic = choice == null && !disabled, off = disabled)
                    }
                }
            }
            dismiss()
        }
    }
    if (choosingSleep) {
        SleepDialog(sleepMinutes, television, onDismiss = { choosingSleep = false; restoreSleep = true }) { minutes ->
            if (minutes == null) sleepTimer.cancel() else sleepTimer.start(minutes)
            choosingSleep = false
            restoreSleep = true
        }
    }
    if (choosingPicture) {
        PictureDialog(choices.picture, television, onDismiss = { choosingPicture = false; restorePicture = true }) {
            preferences.setPicture(it)
            choosingPicture = false
            restorePicture = true
        }
    }
}

@Composable
private fun SleepDialog(running: Int?, television: Boolean, onDismiss: () -> Unit, onSelect: (Int?) -> Unit) {
    val p = cinemaPalette()
    val initialFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        val window = LocalWindowInfo.current
        var initialFocusAssigned by remember { mutableStateOf(false) }
        Surface(Modifier.widthIn(max = 560.dp).heightIn(max = 520.dp).testTag("player_sleep_dialog"),
            shape = RoundedCornerShape(20.dp), color = p.panel, contentColor = p.text, border = BorderStroke(1.dp, p.outline)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.player_sleep_title), style = MaterialTheme.typography.titleLarge, fontFamily = cinemaFont(), fontWeight = FontWeight.Bold)
                if (running != null) Text(stringResource(R.string.player_sleep_running, running), Modifier.testTag("sleep_running"), color = p.muted,
                    fontFamily = cinemaFont(), style = MaterialTheme.typography.bodySmall)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrackRow(stringResource(R.string.player_sleep_off), running == null,
                        Modifier.testTag("sleep_off").focusRequester(initialFocus)) { onSelect(null) }
                    SleepTimer.CHOICES.forEach { minutes ->
                        TrackRow(stringResource(R.string.player_sleep_minutes, minutes), false, Modifier.testTag("sleep_$minutes")) { onSelect(minutes) }
                    }
                }
                TrackButton(stringResource(R.string.player_track_close), Modifier.align(Alignment.End), true, onDismiss)
            }
        }
        LaunchedEffect(window.isWindowFocused) {
            if (television && window.isWindowFocused && !initialFocusAssigned) {
                withFrameNanos { }
                initialFocus.requestFocus()
                initialFocusAssigned = true
            }
        }
    }
}

@Composable
private fun PictureDialog(current: PictureMode, television: Boolean, onDismiss: () -> Unit, onSelect: (PictureMode) -> Unit) {
    val p = cinemaPalette()
    val initialFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        val window = LocalWindowInfo.current
        var initialFocusAssigned by remember { mutableStateOf(false) }
        Surface(Modifier.widthIn(max = 560.dp).heightIn(max = 480.dp).testTag("player_picture_dialog"),
            shape = RoundedCornerShape(20.dp), color = p.panel, contentColor = p.text, border = BorderStroke(1.dp, p.outline)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.player_picture), style = MaterialTheme.typography.titleLarge, fontFamily = cinemaFont(), fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PictureMode.entries.forEach { mode ->
                        TrackRow(stringResource(pictureLabel(mode)), mode == current,
                            Modifier.testTag("picture_${mode.name.lowercase()}").then(if (mode == current) Modifier.focusRequester(initialFocus) else Modifier),
                            detail = stringResource(pictureDetail(mode))) { onSelect(mode) }
                    }
                }
                TrackButton(stringResource(R.string.player_track_close), Modifier.align(Alignment.End), true, onDismiss)
            }
        }
        LaunchedEffect(window.isWindowFocused) {
            if (television && window.isWindowFocused && !initialFocusAssigned) {
                withFrameNanos { }
                initialFocus.requestFocus()
                initialFocusAssigned = true
            }
        }
    }
}

internal fun pictureLabel(mode: PictureMode) = when (mode) {
    PictureMode.FIT -> R.string.picture_fit
    PictureMode.FILL -> R.string.picture_fill
    PictureMode.STRETCH -> R.string.picture_stretch
}
internal fun pictureDetail(mode: PictureMode) = when (mode) {
    PictureMode.FIT -> R.string.picture_fit_detail
    PictureMode.FILL -> R.string.picture_fill_detail
    PictureMode.STRETCH -> R.string.picture_stretch_detail
}

/** Words on a TV, read from across the room; on a phone an icon whose name shows on a long press and is read aloud. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerButton(symbol: CinemaSymbol, label: String, television: Boolean, modifier: Modifier, enabled: Boolean, note: String? = null, onClick: () -> Unit) {
    if (television) return TrackButton(label, modifier, enabled, onClick)
    val colour = if (enabled) Cinema.Cream else Cinema.Cream.copy(alpha = .4f)
    TooltipBox(TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above), { PlainTooltip { Text(label, fontFamily = cinemaFont()) } }, rememberTooltipState()) {
        TextButton(onClick, modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = label }, enabled = enabled, contentPadding = PaddingValues(12.dp)) {
            CinemaIcon(symbol, tint = colour)
            if (note != null) Text(note, Modifier.padding(start = 4.dp), color = colour, fontFamily = cinemaFont(), maxLines = 1)
        }
    }
}

@Composable
private fun TrackButton(label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val p = cinemaPalette()
    var focused by remember { mutableStateOf(false) }
    TextButton(onClick, modifier.focusProperties { canFocus = enabled }.onFocusChanged { focused = it.isFocused }, enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) p.focus else p.outline),
        colors = ButtonDefaults.textButtonColors(contentColor = p.text, containerColor = p.panel,
            disabledContentColor = p.muted, disabledContainerColor = p.panel)) {
        Text(label, fontFamily = cinemaFont(), maxLines = 1)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TrackDialog(
    type: Int,
    snapshot: TrackSnapshot,
    television: Boolean,
    onDismiss: () -> Unit,
    onSelect: (TrackChoice?, Boolean) -> Unit,
) {
    val p = cinemaPalette()
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val names = remember(resources, configuration) { DefaultTrackNameProvider(resources) }
    val options = supportedChoices(snapshot.tracks, type)
    val labels = options.mapIndexed { index, choice ->
        if (type == C.TRACK_TYPE_VIDEO) qualityLabel(choice.format, index, configuration.locales[0])
        else {
            val name = names.getTrackName(choice.format).safeTrackLabel()
            if (name.isBlank()) stringResource(R.string.player_track_number, index + 1) else name
        }
    }
    val disabled = type in snapshot.parameters.disabledTrackTypes
    val overrides = snapshot.parameters.overrides.values.filter { it.type == type }
    val auto = !disabled && overrides.isEmpty()
    val selectedIndex = options.indexOfFirst { choice ->
        !disabled && overrides.any { it.mediaTrackGroup == choice.group && choice.index in it.trackIndices }
    }
    val initialFocus = remember { FocusRequester() }
    val title = stringResource(when (type) {
        C.TRACK_TYPE_AUDIO -> R.string.player_audio
        C.TRACK_TYPE_TEXT -> R.string.player_subtitles
        else -> R.string.player_quality
    })
    Dialog(onDismissRequest = onDismiss) {
        val window = LocalWindowInfo.current
        var initialFocusAssigned by remember { mutableStateOf(false) }
        Surface(Modifier.widthIn(max = 560.dp).heightIn(max = 480.dp).testTag("player_track_dialog"),
            shape = RoundedCornerShape(20.dp), color = p.panel, contentColor = p.text,
            border = BorderStroke(1.dp, p.outline)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontFamily = cinemaFont(), fontWeight = FontWeight.Bold)
                if (options.isEmpty()) {
                    Text(stringResource(R.string.player_tracks_unavailable), color = p.muted, fontFamily = cinemaFont())
                } else if (type == C.TRACK_TYPE_VIDEO && options.size == 1) {
                    Text(stringResource(R.string.player_single_quality), Modifier.testTag("track_single_quality"), color = p.muted, fontFamily = cinemaFont())
                }
                if (options.isNotEmpty() && type != C.TRACK_TYPE_VIDEO) {
                    Text(stringResource(R.string.player_language_remembered), color = p.muted, fontFamily = cinemaFont(), style = MaterialTheme.typography.bodySmall)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrackRow(stringResource(R.string.player_track_auto), auto,
                        Modifier.testTag("track_auto").then(if (auto || (selectedIndex < 0 && (!disabled || type != C.TRACK_TYPE_TEXT))) Modifier.focusRequester(initialFocus) else Modifier)) {
                        onSelect(null, false)
                    }
                    if (type == C.TRACK_TYPE_TEXT) {
                        TrackRow(stringResource(R.string.player_track_off), disabled,
                            Modifier.testTag("track_off").then(if (disabled) Modifier.focusRequester(initialFocus) else Modifier)) {
                            onSelect(null, true)
                        }
                    }
                    options.forEachIndexed { index, choice ->
                        val name = labels[index]
                        val label = if (labels.count { it == name } > 1)
                            stringResource(R.string.player_track_distinct, name, index + 1) else name
                        TrackRow(label, index == selectedIndex,
                            Modifier.testTag("track_option_$index").then(if (index == selectedIndex) Modifier.focusRequester(initialFocus) else Modifier)) {
                            onSelect(choice, false)
                        }
                    }
                }
                TrackButton(stringResource(R.string.player_track_close), Modifier.align(Alignment.End), true, onDismiss)
            }
        }
        LaunchedEffect(window.isWindowFocused) {
            if (television && window.isWindowFocused && !initialFocusAssigned) {
                withFrameNanos { }
                initialFocus.requestFocus()
                initialFocusAssigned = true
            }
        }
    }
}

@Composable
internal fun TrackRow(label: String, selected: Boolean, modifier: Modifier, detail: String? = null, onClick: () -> Unit) {
    val p = cinemaPalette()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.fillMaxWidth().focusProperties { canFocus = true }.onFocusChanged { focused = it.isFocused }
        .background(if (focused) p.raised else p.panel, shape)
        .border(if (focused) 2.dp else 1.dp, if (focused) p.focus else p.outline.copy(alpha = .35f), shape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = p.focus, unselectedColor = p.muted))
        Column(Modifier.weight(1f)) {
            Text(label, fontFamily = cinemaFont(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = p.muted, fontFamily = cinemaFont(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun String.safeTrackLabel() = filterNot { it.isISOControl() }.take(120).trim()

@OptIn(UnstableApi::class)
@Composable
private fun qualityLabel(format: Format, index: Int, locale: Locale): String {
    val resolution = if (format.width > 0 && format.height > 0) "${format.width} × ${format.height}"
        else stringResource(R.string.player_track_number, index + 1)
    val bitrate = format.bitrate.takeIf { it > 0 } ?: return resolution
    return stringResource(R.string.player_video_bitrate, resolution, String.format(locale, "%.2f", bitrate / 1_000_000.0))
}

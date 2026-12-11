package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.designsystem.*
import com.fireamun.iptv.ui.mobile.CinemaTheme
import kotlinx.coroutines.delay

/** Always dark, as the Android player, whatever the app's appearance. */
@Composable
internal fun PlayerTheme(content: @Composable () -> Unit) = CompositionLocalProvider(LocalDarkChoice provides true) { CinemaTheme(content) }

/**
 * The player's page: Back, the app's name and what is playing along the top; the [player]; and beside it the list it was
 * started from ([side], called [sideTitle]), which the button at the top hides. Full screen leaves only the player, which
 * keeps its place in the composition and carries on playing. [notice] sits under the player.
 */
@Composable
internal fun PlayerPage(entry: PlaylistEntry, subtitle: String?, full: Boolean, marks: EntryMarks, sideTitle: String?, onBack: () -> Unit, onFavourite: (Boolean) -> Unit, onOptions: () -> Unit,
    notice: @Composable () -> Unit, side: @Composable (Modifier) -> Unit, player: @Composable (Modifier) -> Unit) = PlayerTheme {
    val p = cinemaPalette()
    var sideOpen by remember { mutableStateOf(true) }
    Surface(Modifier.fillMaxSize(), color = if (full) androidx.compose.ui.graphics.Color.Black else p.background, contentColor = p.text) {
        BoxWithConstraints {
        val sideWidth = if (maxWidth < 1100.dp) 260.dp else 330.dp
        Column(Modifier.fillMaxSize()) {
            if (!full) Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CinemaButton("Back", onBack, Modifier.testTag("player_back"), icon = CinemaSymbol.BACK)
                Column(Modifier.weight(1f)) {
                    AmarWordmark(p.muted, fontSize = 12.sp)
                    Text(entry.channel.title.orEmpty(), Modifier.testTag("player_title"), color = p.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    subtitle?.let { Text(it, color = p.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (marks.canMark) CinemaIconButton(if (marks.favourite) CinemaSymbol.FAVOURITE_FILLED else CinemaSymbol.FAVOURITE, if (marks.favourite) "Remove from favourites" else "Add to favourites",
                    { onFavourite(!marks.favourite) }, Modifier.testTag("player_favourite"), tint = if (marks.favourite) p.focus else p.text, quiet = false)
                if (sideTitle != null) CinemaIconButton(CinemaSymbol.GUIDE, if (sideOpen) "Hide $sideTitle" else "Show $sideTitle", { sideOpen = !sideOpen }, Modifier.testTag("player_side"), selected = sideOpen, quiet = false)
                CinemaIconButton(CinemaSymbol.SETTINGS, "Player settings", onOptions, Modifier.testTag("player_options"), quiet = false)
            }
            Row(Modifier.fillMaxWidth().weight(1f).padding(start = if (full) 0.dp else 24.dp, end = if (full) 0.dp else 24.dp, bottom = if (full) 0.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(if (full) 0.dp else 16.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (full) 0.dp else 12.dp)) {
                    player(Modifier.fillMaxWidth().weight(1f))
                    notice()
                }
                if (!full && sideTitle != null && sideOpen) Surface(Modifier.width(sideWidth).fillMaxHeight(), shape = RoundedCornerShape(16.dp), color = p.panel, contentColor = p.text) {
                    Column {
                        Text(sideTitle, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        side(Modifier.fillMaxSize())
                    }
                }
            }
        }
        }
    }
}

/** The player's bar: the seek bar (or Live), Pause and Play, skips, tracks, the sleep timer, volume and full screen. */
@Composable
internal fun PlayerControls(title: String?, snapshot: PlayerSnapshot, outcome: PlaybackOutcome, setup: PlayerSetup, fullScreen: Boolean, modifier: Modifier, onMenu: (Boolean) -> Unit,
    onRetry: () -> Unit, onPause: (Boolean) -> Unit, onSeek: (Long) -> Unit, onAudio: (Track) -> Unit, onSubtitles: (Track) -> Unit, onMute: () -> Unit, onVolume: (Int, () -> Unit) -> Unit,
    onFullScreen: () -> Unit) = PlayerTheme {
    val p = cinemaPalette()
    val failed = outcome == PlaybackOutcome.FAILED
    val playing = outcome == PlaybackOutcome.PLAYING
    val started = playing || outcome == PlaybackOutcome.PAUSED
    val seekable = snapshot.seekable && snapshot.lengthMs > 0
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = p.panel, contentColor = p.text, border = androidx.compose.foundation.BorderStroke(1.dp, p.outline.copy(alpha = .3f))) {
        BoxWithConstraints {
        // In a small window the choices are icons without their names.
        val compact = maxWidth < 700.dp
        Column(Modifier.padding(horizontal = if (compact) 10.dp else 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            title?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (failed) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(describe(outcome), Modifier.weight(1f).testTag("player_state"), color = p.error)
                CinemaButton("Try again", onRetry, Modifier.testTag("player_retry"), icon = CinemaSymbol.REFRESH, primary = true)
            } else if (seekable) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // While dragging, the bar follows the hand; the position is applied on release.
                var dragging by remember { mutableStateOf<Float?>(null) }
                val position = dragging ?: snapshot.timeMs.coerceIn(0, snapshot.lengthMs).toFloat()
                Text(clock(position.toLong()), fontSize = 13.sp, maxLines = 1, softWrap = false)
                CinemaSlider(position, { dragging = it }, Modifier.weight(1f).testTag("player_seek").semantics { contentDescription = "Position" }, 0f..snapshot.lengthMs.toFloat()) {
                    dragging?.let { onSeek(it.toLong()) }; dragging = null
                }
                Text(clock(snapshot.lengthMs), color = p.muted, fontSize = 13.sp, maxLines = 1, softWrap = false)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 6.dp)) {
                Box(Modifier.background(if (started) cinemaAccent() else p.raised, CircleShape)) {
                    CinemaIconButton(if (playing) CinemaSymbol.PAUSE else CinemaSymbol.PLAY, if (playing) "Pause" else "Play", { onPause(playing) }, Modifier.testTag("player_pause"), enabled = started,
                        tint = if (started) Cinema.Night else p.muted, size = 46.dp, round = true)
                }
                if (seekable) {
                    CinemaTextTool("−10 s", "Back 10 seconds", "player_rewind") { onSeek((snapshot.timeMs - SEEK_STEP_MS).coerceAtLeast(0)) }
                    CinemaTextTool("+10 s", "Forward 10 seconds", "player_forward") { onSeek((snapshot.timeMs + SEEK_STEP_MS).coerceAtMost(snapshot.lengthMs)) }
                } else if (started) Text("Live", Modifier.padding(start = 6.dp).background(p.focus.copy(alpha = .14f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp).testTag("player_live"),
                    color = p.focus, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                if (!failed && !(compact && seekable)) Text(describe(outcome), Modifier.padding(start = 6.dp).weight(1f).testTag("player_state"), color = p.muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else Spacer(Modifier.weight(1f))
                // A picked track's language is remembered for the next videos, as on Android.
                TrackMenu(CinemaSymbol.AUDIO, "Audio", "player_audio", snapshot.audioTracks, snapshot.audioTrack, minimum = 3, compact, onMenu, onAudio)
                TrackMenu(CinemaSymbol.SUBTITLES, "Subtitles", "player_subtitles", snapshot.subtitleTracks, snapshot.subtitleTrack, minimum = 2, compact, onMenu, onSubtitles)
                SleepMenu(setup.sleep, compact, onMenu)
                CinemaIconButton(if (snapshot.muted) CinemaSymbol.MUTED else CinemaSymbol.VOLUME, if (snapshot.muted) "Unmute" else "Mute", onMute, Modifier.testTag("player_mute"))
                var volume by remember { mutableStateOf<Float?>(null) }
                CinemaSlider(volume ?: snapshot.volume.coerceIn(0, 100).toFloat(), { volume = it }, Modifier.width(if (compact) 76.dp else 110.dp).testTag("player_volume").semantics { contentDescription = "Volume" }, 0f..100f) {
                    volume?.let { level -> onVolume(level.toInt()) { volume = null } }
                }
                CinemaIconButton(if (fullScreen) CinemaSymbol.LEAVE_FULL_SCREEN else CinemaSymbol.FULL_SCREEN, if (fullScreen) "Leave full screen" else "Full screen", onFullScreen, Modifier.testTag("player_fullscreen"))
            }
        }
        }
    }
}

/** A small text button in the player's bar; [label] is what screen readers hear. */
@Composable
private fun CinemaTextTool(text: String, label: String, tag: String, onClick: () -> Unit) {
    CinemaTarget(onClick, Modifier.testTag(tag).semantics { contentDescription = label }, quiet = true) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 12.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** A player choice behind an icon with its name, opening a menu. [onMenu] hears it open and close. */
@Composable
private fun ToolMenu(symbol: CinemaSymbol, label: String, tag: String, compact: Boolean, onMenu: (Boolean) -> Unit, items: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val p = cinemaPalette()
    var open by remember { mutableStateOf(false) }
    val heard by rememberUpdatedState(onMenu)
    if (open) DisposableEffect(Unit) { heard(true); onDispose { heard(false) } }
    Box {
        CinemaTarget({ open = true }, Modifier.testTag(tag).then(if (compact) Modifier.semantics { contentDescription = label } else Modifier), quiet = true) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CinemaIcon(symbol, Modifier.size(20.dp), p.text)
                if (!compact) Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        CinemaMenu(open, { open = false }) { items { open = false } }
    }
}

/**
 * A menu of libVLC tracks. libVLC lists "Disable" as well as the real tracks, so the menu appears only when there is
 * a real choice: [minimum] entries counting "Disable" (two audio tracks, or one subtitle track).
 */
@Composable
private fun TrackMenu(symbol: CinemaSymbol, label: String, tag: String, tracks: List<Track>, current: Int, minimum: Int, compact: Boolean, onMenu: (Boolean) -> Unit, onSelect: (Track) -> Unit) {
    if (tracks.size < minimum) return
    ToolMenu(symbol, label, tag, compact, onMenu) { close ->
        tracks.forEach { track -> CinemaMenuItem(trackName(track), "${tag}_option", chosen = track.id == current) { close(); onSelect(track) } }
    }
}

/** Stops playback after 15 minutes to 2 hours; shows the minutes left while it runs. */
@Composable
private fun SleepMenu(sleep: SleepTimer, compact: Boolean, onMenu: (Boolean) -> Unit) {
    // Redrawn every few seconds so the minutes left stay current.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(sleep.endsAt) { while (sleep.endsAt != null) { delay(5_000); tick++ } }
    val left = remember(sleep.endsAt, tick) { sleep.minutesLeft() }
    ToolMenu(CinemaSymbol.MOON, if (left == null) "Sleep" else "$left min", "player_sleep", compact && left == null, onMenu) { close ->
        SleepTimer.CHOICES.forEach { minutes ->
            CinemaMenuItem(if (minutes < 60 || minutes % 60 != 0) "$minutes minutes" else "${minutes / 60} hour${if (minutes > 60) "s" else ""}", "player_sleep_$minutes") { close(); sleep.start(minutes) }
        }
        if (left != null) CinemaMenuItem("Turn off", "player_sleep_off") { close(); sleep.cancel() }
    }
}

/** Says when the pointer comes onto and leaves this area. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.hovering(onChange: (Boolean) -> Unit): Modifier =
    onPointerEvent(PointerEventType.Enter) { onChange(true) }.onPointerEvent(PointerEventType.Exit) { onChange(false) }

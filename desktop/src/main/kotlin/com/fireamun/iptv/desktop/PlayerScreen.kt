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
import androidx.compose.ui.platform.LocalDensity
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
 * started from ([side], called [sideTitle]), which the button at the top hides. Full screen and the small player leave
 * only the player, which keeps its place in the composition and carries on playing. [notice] sits under the player, or
 * over it with the controls when only the player shows.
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
                CinemaButton(Words.back(), onBack, Modifier.testTag("player_back"), icon = CinemaSymbol.BACK)
                Column(Modifier.weight(1f)) {
                    AmarWordmark(p.muted, fontSize = 12.sp)
                    Text(titleOf(entry), Modifier.testTag("player_title"), color = p.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    subtitle?.let { Text(it, color = p.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (marks.canMark) CinemaIconButton(if (marks.favourite) CinemaSymbol.FAVOURITE_FILLED else CinemaSymbol.FAVOURITE, if (marks.favourite) Words.removeFavourite() else Words.addFavourite(),
                    { onFavourite(!marks.favourite) }, Modifier.testTag("player_favourite"), tint = if (marks.favourite) p.focus else p.text, quiet = false)
                if (sideTitle != null) CinemaIconButton(CinemaSymbol.GUIDE, if (sideOpen) Words.hideList(sideTitle) else Words.showList(sideTitle), { sideOpen = !sideOpen }, Modifier.testTag("player_side"), selected = sideOpen, quiet = false)
                CinemaIconButton(CinemaSymbol.SETTINGS, Words.playerSettings(), onOptions, Modifier.testTag("player_options"), quiet = false)
            }
            Row(Modifier.fillMaxWidth().weight(1f).padding(start = if (full) 0.dp else 24.dp, end = if (full) 0.dp else 24.dp, bottom = if (full) 0.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(if (full) 0.dp else 16.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (full) 0.dp else 12.dp)) {
                    CompositionLocalProvider(LocalPlayerNotice provides if (full) notice else ({})) { player(Modifier.fillMaxWidth().weight(1f)) }
                    if (!full) notice()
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

/**
 * The player's bar: the seek bar (or Live), Pause and Play, skips, tracks, the sleep timer, volume, the small player and
 * full screen. It runs from left to right in Arabic too, as time does on every player and as the Left and Right keys do.
 */
@Composable
internal fun PlayerControls(title: String?, snapshot: PlayerSnapshot, outcome: PlaybackOutcome, setup: PlayerSetup, fullScreen: Boolean, modifier: Modifier, onMenu: (Boolean) -> Unit,
    onRetry: () -> Unit, onPause: (Boolean) -> Unit, onSeek: (Long) -> Unit, onAudio: (Track) -> Unit, onSubtitles: (Track) -> Unit, onMute: () -> Unit, onVolume: (Int, () -> Unit) -> Unit,
    onFullScreen: () -> Unit, quality: QualityMenu = QualityMenu()) = PlayerTheme {
    val p = cinemaPalette()
    val failed = outcome == PlaybackOutcome.FAILED
    val playing = outcome == PlaybackOutcome.PLAYING
    val started = playing || outcome == PlaybackOutcome.PAUSED
    val seekable = snapshot.seekable && snapshot.lengthMs > 0
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = p.panel, contentColor = p.text, border = androidx.compose.foundation.BorderStroke(1.dp, p.outline.copy(alpha = .3f))) {
        BoxWithConstraints {
        // In a small window the choices are icons without their names; in the smallest the seek bar does without the skips.
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = maxWidth < 980.dp * scale
        val tight = maxWidth < 700.dp * scale
        Column(Modifier.padding(horizontal = if (compact) 10.dp else 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            title?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (failed) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(describe(outcome), Modifier.weight(1f).testTag("player_state"), color = p.error)
                CinemaButton(Words.tryAgain(), onRetry, Modifier.testTag("player_retry"), icon = CinemaSymbol.REFRESH, primary = true)
            } else if (seekable) LeftToRight { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // While dragging, the bar follows the hand; the position is applied on release.
                var dragging by remember { mutableStateOf<Float?>(null) }
                val position = dragging ?: snapshot.timeMs.coerceIn(0, snapshot.lengthMs).toFloat()
                Text(clock(position.toLong()), fontSize = 13.sp, maxLines = 1, softWrap = false)
                CinemaSlider(position, { dragging = it }, Modifier.weight(1f).testTag("player_seek").semantics { contentDescription = Words.seekPosition() }, 0f..snapshot.lengthMs.toFloat()) {
                    dragging?.let { onSeek(it.toLong()) }; dragging = null
                }
                Text(clock(snapshot.lengthMs), color = p.muted, fontSize = 13.sp, maxLines = 1, softWrap = false)
            } }
            LeftToRight { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 6.dp)) {
                Box(Modifier.background(if (started) cinemaAccent() else p.raised, CircleShape)) {
                    CinemaIconButton(if (playing) CinemaSymbol.PAUSE else CinemaSymbol.PLAY, if (playing) Words.pause() else Words.play(), { onPause(playing) }, Modifier.testTag("player_pause"), enabled = started,
                        tint = if (started) Cinema.Night else p.muted, size = 46.dp, round = true)
                }
                if (seekable && !tight) {
                    CinemaTextTool(Words.backTen(), Words.backTenLabel(), "player_rewind") { onSeek((snapshot.timeMs - SEEK_STEP_MS).coerceAtLeast(0)) }
                    CinemaTextTool(Words.forwardTen(), Words.forwardTenLabel(), "player_forward") { onSeek((snapshot.timeMs + SEEK_STEP_MS).coerceAtMost(snapshot.lengthMs)) }
                } else if (started && !seekable) Box(if (tight) Modifier.weight(1f) else Modifier) {
                    Text(Words.liveNow(), Modifier.padding(start = 6.dp).background(p.focus.copy(alpha = .14f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp).testTag("player_live"),
                        color = p.focus, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                // The live mark takes the room that is left in the smallest bar.
                if (tight && started && !seekable) Unit
                else if (!failed && !(compact && seekable)) Text(describe(outcome), Modifier.padding(start = 6.dp).weight(1f).testTag("player_state"), color = p.muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else Spacer(Modifier.weight(1f))
                // A picked track's language is remembered for the next videos, as on Android.
                TrackMenu(CinemaSymbol.AUDIO, Words.audio(), "player_audio", snapshot.audioTracks, snapshot.audioTrack, minimum = 3, compact, onMenu, onAudio)
                TrackMenu(CinemaSymbol.SUBTITLES, Words.subtitles(), "player_subtitles", snapshot.subtitleTracks, snapshot.subtitleTrack, minimum = 2, compact, onMenu, onSubtitles)
                // An icon only, with its name for screen readers, and left to Settings in the smallest bar.
                if (!tight) PictureMenu(setup.settings, compact = true, onMenu)
                QualityMenuButton(quality, compact, onMenu)
                SleepMenu(setup.sleep, compact, onMenu)
                CinemaIconButton(if (snapshot.muted) CinemaSymbol.MUTED else CinemaSymbol.VOLUME, if (snapshot.muted) Words.unmute() else Words.mute(), onMute, Modifier.testTag("player_mute"))
                var volume by remember { mutableStateOf<Float?>(null) }
                CinemaSlider(volume ?: snapshot.volume.coerceIn(0, 100).toFloat(), { volume = it }, Modifier.width(if (tight) 64.dp else if (compact) 76.dp else 110.dp).testTag("player_volume").semantics { contentDescription = Words.volume() }, 0f..100f) {
                    volume?.let { level -> onVolume(level.toInt()) { volume = null } }
                }
                CinemaIconButton(CinemaSymbol.SMALL_PLAYER, Words.smallPlayer(), setup.shape::enter, Modifier.testTag("player_small"))
                CinemaIconButton(if (fullScreen) CinemaSymbol.LEAVE_FULL_SCREEN else CinemaSymbol.FULL_SCREEN, if (fullScreen) Words.leaveFullScreen() else Words.fullScreen(), onFullScreen, Modifier.testTag("player_fullscreen"))
            } }
        }
        }
    }
}

/** A small text button in the player's bar; [label] is what screen readers hear. */
@Composable
internal fun CinemaTextTool(text: String, label: String, tag: String, onClick: () -> Unit) {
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
        AppDirection { CinemaMenu(open, { open = false }) { items { open = false } } }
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

/** Fit, Fill or Stretch while watching; the choice is the one in Settings, kept for the next videos too. */
@Composable
private fun PictureMenu(settings: DesktopSettings, compact: Boolean, onMenu: (Boolean) -> Unit) {
    val current = settings.choices.picture
    ToolMenu(CinemaSymbol.PICTURE, Words.picture(), "player_picture", compact, onMenu) { close ->
        listOf(PictureMode.FIT to Words.fit, PictureMode.FILL to Words.fill, PictureMode.STRETCH to Words.stretch).forEach { (mode, name) ->
            CinemaMenuItem(name(), "player_picture_${mode.name.lowercase()}", chosen = mode == current) { close(); settings.setPicture(mode) }
        }
    }
}

/**
 * The stream's qualities, as on Android: Automatic, then each size from the highest. The list is read when the menu opens.
 * It is always there, and says so when a stream has nothing to choose.
 */
@Composable
private fun QualityMenuButton(quality: QualityMenu, compact: Boolean, onMenu: (Boolean) -> Unit) {
    val opened by rememberUpdatedState(quality.onOpen)
    ToolMenu(CinemaSymbol.QUALITY, Words.quality(), "player_quality", compact, onMenu) { close ->
        LaunchedEffect(Unit) { opened() }
        val choices = (quality.known as? Qualities.Listed)?.choices.orEmpty()
        when (quality.known) {
            Qualities.Unread, Qualities.Reading -> QualityNote(Words.qualityReading())
            Qualities.Unknown -> QualityNote(Words.qualityUnknown())
            is Qualities.Listed -> if (choices.size < 2) QualityNote(Words.oneQuality())
        }
        if (choices.size >= 2) {
            CinemaMenuItem(Words.automatic(), "player_quality_auto", chosen = quality.chosen == null) { close(); quality.onSelect(null) }
            choices.forEach { one -> CinemaMenuItem(one.label(), "player_quality_option", chosen = one == quality.chosen) { close(); quality.onSelect(one) } }
        }
    }
}

@Composable
private fun QualityNote(text: String) =
    Text(text, Modifier.widthIn(max = 260.dp).padding(horizontal = 14.dp, vertical = 10.dp).testTag("player_quality_note"), color = cinemaPalette().muted, style = MaterialTheme.typography.bodyMedium)

/** Stops playback after 15 minutes to 2 hours; shows the minutes left while it runs. */
@Composable
private fun SleepMenu(sleep: SleepTimer, compact: Boolean, onMenu: (Boolean) -> Unit) {
    // Redrawn every few seconds so the minutes left stay current.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(sleep.endsAt) { while (sleep.endsAt != null) { delay(5_000); tick++ } }
    val left = remember(sleep.endsAt, tick) { sleep.minutesLeft() }
    ToolMenu(CinemaSymbol.MOON, if (left == null) Words.sleep() else Words.minutesLeft(left), "player_sleep", compact && left == null, onMenu) { close ->
        SleepTimer.CHOICES.forEach { minutes ->
            CinemaMenuItem(when (minutes) { 60 -> Words.oneHour(); 120 -> Words.twoHours(); else -> Words.minutes(minutes) }, "player_sleep_$minutes") { close(); sleep.start(minutes) }
        }
        if (left != null) CinemaMenuItem(Words.turnOff(), "player_sleep_off") { close(); sleep.cancel() }
    }
}

/** Says when the pointer comes onto and leaves this area. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.hovering(onChange: (Boolean) -> Unit): Modifier =
    onPointerEvent(PointerEventType.Enter) { onChange(true) }.onPointerEvent(PointerEventType.Exit) { onChange(false) }

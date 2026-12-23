package com.fireamun.iptv.core.playback

import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.DefaultTimeBar
import androidx.compose.ui.graphics.toArgb
import com.fireamun.iptv.core.designsystem.Cinema
import com.fireamun.iptv.core.designsystem.cinemaAccent
import com.fireamun.iptv.core.model.PlaybackCheckpoint
import com.fireamun.iptv.core.model.PlaybackRequest
import com.fireamun.iptv.core.model.PlaybackStart
import com.fireamun.iptv.core.model.PlaybackStatus

@OptIn(UnstableApi::class)
@Composable
fun PlaybackSurface(
    request: PlaybackRequest,
    startInstance: () -> PlaybackStart?,
    onCheckpoint: (String, PlaybackCheckpoint) -> Unit,
    onStatus: (PlaybackStatus) -> Unit,
    onDisposed: () -> Unit,
    modifier: Modifier = Modifier,
    television: Boolean = false,
    inPictureInPicture: Boolean = false,
    onMinimize: (() -> Unit)? = null,
    onPresentation: (PlaybackPresentation) -> Unit = {},
    onCommands: (PlaybackCommands?) -> Unit = {},
    onVideoBounds: (android.graphics.Rect) -> Unit = {},
    onCue: (com.fireamun.iptv.core.model.PlaybackCue?) -> Unit = {},
    onControls: (Boolean) -> Unit = {},
) {
    key(request.sessionId) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val latestStart by rememberUpdatedState(startInstance)
        val latestCheckpoint by rememberUpdatedState(onCheckpoint)
        val latestStatus by rememberUpdatedState(onStatus)
        val latestDisposed by rememberUpdatedState(onDisposed)
        val latestPresentation by rememberUpdatedState(onPresentation)
        val latestCommands by rememberUpdatedState(onCommands)
        val latestBounds by rememberUpdatedState(onVideoBounds)
        val latestCue by rememberUpdatedState(onCue)
        val latestControls by rememberUpdatedState(onControls)
        // On a phone every control leaves after a few seconds; a TV keeps its buttons in reach of the remote.
        var controls by remember { mutableStateOf(true) }
        val controlsVisible = !inPictureInPicture && (television || controls)
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val safe = WindowInsets.safeDrawing
        // A wide screen has room for the buttons beside the time; a narrow one puts them under it.
        val wide = with(density) { LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
        var activePlayer by remember { mutableStateOf<Player?>(null) }
        var playerView by remember { mutableStateOf<PlayerView?>(null) }
        val choices by PlayerPreferences.get(context).choices.collectAsState()
        // Picture-in-picture always shows the whole picture; its window already matches the video's shape.
        val resizeMode = if (inPictureInPicture) PictureMode.FIT.resizeMode() else choices.picture.resizeMode()
        val accent = cinemaAccent().toArgb()
        val session = remember {
            LifecyclePlayerSession(context.applicationContext, request,
                { latestStart() }, { id, value -> latestCheckpoint(id, value) },
                { latestStatus(it) }, { latestDisposed() }, { activePlayer = it },
                { latestPresentation(it) }, { latestCommands(it) }, { latestCue(it) })
        }
        val picture: @Composable (Modifier) -> Unit = { place ->
        AndroidView(modifier = place.testTag("player_surface").onGloballyPositioned {
            // Source bounds let the system animate from the video into the PiP window.
            playerView?.let { view ->
                val bounds = android.graphics.Rect()
                if (view.getGlobalVisibleRect(bounds)) latestBounds(bounds)
            }
        }, factory = { viewContext ->
            PlayerView(viewContext).apply {
                playerView = this
                setBackgroundColor(android.graphics.Color.BLACK)
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.apply {
                    setPlayedColor(accent)
                    setScrubberColor(accent)
                    setBufferedColor(Cinema.Sand.toArgb())
                }
                if (!television) stylePhoneControls { controls = it; latestControls(it) }
                keepScreenOn = true
                this.resizeMode = resizeMode
                subtitleView?.let { choices.subtitleStyle.applyTo(it) }
                useController = !inPictureInPicture
                // The card over the picture says when it waits or why it stopped, so the view shows neither itself.
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                session.setControlsVisible(!inPictureInPicture)
                session.attach(this)
            }
        }, update = { it.resizeMode = resizeMode; it.subtitleView?.let { view -> choices.subtitleStyle.applyTo(view) }; session.setControlsVisible(!inPictureInPicture); session.attach(it)
            if (!television) it.placePhoneControls(safe.getLeft(density, direction), safe.getRight(density, direction), safe.getBottom(density),
                if (wide) 0 else with(density) { 52.dp.roundToPx() }, controlsVisible)
        }, onRelease = { session.close() })
        }
        val clear = Modifier.windowInsetsPadding(safe.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        if (television) Column(modifier) {
            picture(Modifier.weight(1f).fillMaxWidth())
            if (!inPictureInPicture) PlayerTrackControls(activePlayer, true, Modifier.fillMaxWidth().then(clear).padding(horizontal = 8.dp, vertical = 4.dp))
        } else Box(modifier) {
            picture(Modifier.fillMaxSize())
            // The time and the settings wheel keep their sides in Arabic too, so these stay beside them.
            if (!inPictureInPicture) PlayerTrackControls(activePlayer, false,
                if (wide) Modifier.align(AbsoluteAlignment.BottomRight).then(clear).absolutePadding(right = 56.dp, bottom = 6.dp)
                else Modifier.align(Alignment.BottomCenter).then(clear).padding(bottom = 4.dp),
                onMinimize = onMinimize, visible = controlsVisible)
        }
        DisposableEffect(session, lifecycle) {
            lifecycle.addObserver(session)
            onDispose { lifecycle.removeObserver(session); session.close() }
        }
    }
}

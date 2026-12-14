package com.fireamun.iptv.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Canvas
import java.awt.Container
import java.awt.Panel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JLayeredPane
import javax.swing.SwingUtilities

/**
 * Stops players whose screen has closed without holding the app up: stopping a large stream (a 4K film) takes half a
 * second or more, and the app froze for that long when Back was clicked.
 *
 * libVLC draws into a window of its own inside the player's video window, so that window has to outlive the playback.
 * It moves into a hidden holder in the same app window first (Windows moves a native window rather than destroying
 * it), and the holder goes once playback has stopped. When the move cannot be made, or the app is closing, the
 * player stops while the app waits, as before.
 */
internal object PlayerClosing {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stopping: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    /** How many players have stopped in the background, for tests. */
    internal val stoppedAside = AtomicInteger()

    /** Set as the app closes: its window goes next, so players stop before it does. */
    @Volatile private var appClosing = false

    /** Stops [player], whose video window is [video]; only on the event thread, while [video] is still in place. */
    fun closeAside(player: VlcPlayer, video: Canvas) {
        val holder = if (appClosing) null else hold(video)
        if (holder == null) {
            player.closeAndWait()
            return
        }
        stoppedAside.incrementAndGet()
        val stop = scope.launch { player.close() }
        stopping += stop
        stop.invokeOnCompletion {
            stopping -= stop
            SwingUtilities.invokeLater { holder.parent?.remove(holder) }
        }
    }

    /** Called before the app closes: players still stopping finish (for up to [timeoutMs]) while its window is there. */
    fun beforeAppCloses(timeoutMs: Long = 3_000) {
        appClosing = true
        runBlocking { withTimeoutOrNull(timeoutMs) { stopping.toList().joinAll() } }
    }

    /** Moves [video] into a new hidden holder in its window and returns the holder, or null when that cannot be done. */
    private fun hold(video: Canvas): Container? {
        if (!video.isDisplayable) return null
        val layers = SwingUtilities.getRootPane(video)?.layeredPane ?: return null
        val holder = Panel(null).apply { isVisible = false; setBounds(0, 0, 1, 1) }
        try {
            // Below the window's content, and hidden: nothing of it ever shows.
            layers.add(holder, (JLayeredPane.FRAME_CONTENT_LAYER - 1) as Any)
            holder.setComponentZOrder(video, 0)
        } catch (_: RuntimeException) {
            // Left where it was; the holder goes below.
        }
        if (video.parent === holder) return holder
        layers.remove(holder)
        return null
    }
}

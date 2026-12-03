package com.fireamun.iptv.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.Channel
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Rectangle
import java.awt.Robot
import java.awt.event.InputEvent
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

/**
 * Opens a real window with [PlayerPane] playing the owned HLS fixture, then reads the screen: the video
 * area must show the colourful test pattern rather than black. Opt-in (-Ddesktop.window=true) because it
 * needs a visible desktop and VLC; with -Ddesktop.screenshots=<folder> it also saves the window.
 */
class PlayerWindowTest {
    @Test fun videoAppearsInTheWindow() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val entry = PlaylistEntry(Channel(1, "Synthetic test pattern", "Tests"), address(server, "/player-tracks/master.m3u8"))
            lateinit var window: ComposeWindow
            val fullScreenAsked = java.util.concurrent.atomic.AtomicReference<Boolean?>(null)
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv player check"
                    setSize(960, 640)
                    setLocation(80, 80)
                    setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Saffron, background = Night, surface = Panel)) { PlayerPane(entry, Modifier.fillMaxSize(), onFullScreen = { fullScreenAsked.set(it) }) } }
                    isVisible = true
                }
            }
            try {
                Thread.sleep(8000)
                var bounds = Rectangle()
                SwingUtilities.invokeAndWait { window.toFront(); bounds = window.bounds }
                Thread.sleep(500)
                val image = Robot().createScreenCapture(bounds)
                System.getProperty("desktop.screenshots")?.let { folder ->
                    File(folder).mkdirs()
                    ImageIO.write(image, "png", File(folder, "desktop-player.png"))
                }
                // Count clearly coloured pixels in the upper part of the window, where the video is.
                var coloured = 0
                for (y in image.height / 8 until image.height / 2 step 4) for (x in 0 until image.width step 4) {
                    val rgb = image.getRGB(x, y)
                    val r = rgb shr 16 and 0xff; val g = rgb shr 8 and 0xff; val b = rgb and 0xff
                    if (maxOf(r, g, b) - minOf(r, g, b) > 60) coloured++
                }
                assertTrue("The video area looks empty ($coloured coloured samples)", coloured > 500)

                // VLC draws in its own child window; with its mouse input off, a double-click still reaches the app.
                val robot = Robot()
                robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 3)
                repeat(2) { robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); robot.delay(60) }
                val deadline = System.currentTimeMillis() + 3_000
                while (fullScreenAsked.get() == null && System.currentTimeMillis() < deadline) Thread.sleep(50)
                assertTrue("Double-clicking the video did not ask for full screen", fullScreenAsked.get() == true)
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }
}

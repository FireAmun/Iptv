package com.fireamun.iptv.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.Channel
import org.junit.Assert.assertEquals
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

    /**
     * The kept choices reach the real picture: remembered English subtitles appear by themselves in the custom yellow
     * look, and Stretch fills the video area to its edges, where Fit leaves black bars beside the 16:9 picture.
     */
    @Test fun subtitleLookAndPictureSizeShowInTheWindow() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val entry = PlaylistEntry(Channel(1, "Synthetic test pattern", "Tests"), address(server, "/player-tracks/master.m3u8"))
            val settings = DesktopSettings(file = null).apply {
                subtitlesChosen(Track(1, "English", "en"))
                setSubtitleStyle { SubtitleStyle(false, SubtitleSize.EXTRA_LARGE, SubtitleColour.YELLOW, SubtitleBackground.BOX, SubtitlePosition.NORMAL) }
            }
            lateinit var window: ComposeWindow
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv settings check"
                    setSize(1100, 600)
                    setLocation(80, 80)
                    setContent {
                        MaterialTheme(colorScheme = darkColorScheme(primary = Saffron, background = Night, surface = Panel)) {
                            CompositionLocalProvider(LocalPlayerSetup provides PlayerSetup(settings, SleepTimer())) { PlayerPane(entry, Modifier.fillMaxSize()) }
                        }
                    }
                    isVisible = true
                }
            }
            fun capture(name: String): java.awt.image.BufferedImage {
                var bounds = Rectangle()
                SwingUtilities.invokeAndWait { window.toFront(); bounds = window.bounds }
                Thread.sleep(500)
                return Robot().createScreenCapture(bounds).also { image ->
                    System.getProperty("desktop.screenshots")?.let { folder -> File(folder).mkdirs(); ImageIO.write(image, "png", File(folder, name)) }
                }
            }
            fun isYellow(rgb: Int) = (rgb shr 16 and 0xff) > 200 && (rgb shr 8 and 0xff) > 170 && (rgb and 0xff) < 120
            fun isColoured(rgb: Int) = (rgb shr 16 and 0xff).let { r -> val g = rgb shr 8 and 0xff; val b = rgb and 0xff; maxOf(r, g, b) - minOf(r, g, b) > 60 }
            try {
                // The test pattern has a yellow bar of its own, so only columns that are neither yellow nor black higher
                // up count. There, the subtitle band must show yellow text on the dark box. The captions run for the
                // whole fixture; give them time to start.
                fun isDark(rgb: Int) = maxOf(rgb shr 16 and 0xff, rgb shr 8 and 0xff, rgb and 0xff) < 70
                var yellow = 0
                var dark = 0
                val deadline = System.currentTimeMillis() + 15_000
                var image = capture("desktop-subtitles.png")
                while (System.currentTimeMillis() < deadline) {
                    image = capture("desktop-subtitles.png")
                    yellow = 0; dark = 0
                    for (x in 0 until image.width step 2) {
                        val above = image.getRGB(x, image.height * 35 / 100)
                        if (isYellow(above) || isDark(above) || !isColoured(above)) continue
                        for (y in image.height * 65 / 100 until image.height * 85 / 100 step 2) {
                            val rgb = image.getRGB(x, y)
                            if (isYellow(rgb)) yellow++ else if (isDark(rgb)) dark++
                        }
                    }
                    if (yellow > 100 && dark > 300) break
                    Thread.sleep(1_000)
                }
                assertTrue("No yellow subtitles on a dark box ($yellow yellow, $dark dark samples)", yellow > 100 && dark > 300)

                // Fit: the left tenth of the video area is the black bar beside the 16:9 picture.
                fun edgeColour(image: java.awt.image.BufferedImage): Int {
                    var coloured = 0
                    for (y in image.height / 6 until image.height / 2 step 4) for (x in 8 until image.width / 10 step 4) if (isColoured(image.getRGB(x, y))) coloured++
                    return coloured
                }
                val fit = edgeColour(image)
                SwingUtilities.invokeAndWait { settings.setPicture(PictureMode.STRETCH) }
                Thread.sleep(2_000)
                val stretched = edgeColour(capture("desktop-stretch.png"))
                assertTrue("Stretch did not fill the edge (fit $fit, stretch $stretched)", stretched > fit + 50)
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }

    /**
     * Continue starts the real video where it stopped, and the report when the player moves to another entry belongs
     * to the entry that was playing, never to the next one.
     */
    @Test fun playbackStartsWhereAskedAndReportsToItsOwnEntry() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val film = PlaylistEntry(Channel(1, "Film", "Tests"), address(server, "/player-tracks/master.m3u8"))
            val other = PlaylistEntry(Channel(2, "Other", "Tests"), address(server, "/synthetic-test.mp4"))
            val reports = java.util.concurrent.CopyOnWriteArrayList<Triple<String, Long, Boolean>>()
            val current = androidx.compose.runtime.mutableStateOf(film)
            lateinit var window: ComposeWindow
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv resume check"
                    setSize(960, 640)
                    setLocation(80, 80)
                    setContent {
                        MaterialTheme(colorScheme = darkColorScheme(primary = Saffron, background = Night, surface = Panel)) {
                            val entry = current.value
                            val name = entry.channel.title!!
                            val hooks = androidx.compose.runtime.remember(entry) {
                                PlaybackHooks(if (entry === film) 8_000 else 0) { position, _, ended -> reports += Triple(name, position, ended) }
                            }
                            CompositionLocalProvider(LocalPlayback provides hooks) { PlayerPane(entry, Modifier.fillMaxSize()) }
                        }
                    }
                    isVisible = true
                }
            }
            try {
                // The first periodic report comes ten seconds after the film is where it should start.
                val deadline = System.currentTimeMillis() + 25_000
                while (reports.none { it.first == "Film" } && System.currentTimeMillis() < deadline) Thread.sleep(100)
                val periodic = reports.filter { it.first == "Film" }
                assertTrue("No report while the film played: $reports", periodic.isNotEmpty())
                assertTrue("The film did not start near 8 s: $periodic", periodic.first().second in 15_000..31_000 && !periodic.first().third)
                Thread.sleep(1_000)
                SwingUtilities.invokeAndWait { current.value = other }
                Thread.sleep(2_000)
                val closing = reports.filter { it.first == "Film" }.last()
                assertTrue("The closing report did not keep the film's place: $reports", closing.second >= periodic.last().second && !closing.third)
                assertTrue("Other reported before it could have played ten seconds: $reports", reports.none { it.first == "Other" })
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }

    /** A real video that plays to its end says so once (what starts the next episode), with a last "watched" report. */
    @Test fun theEndOfAVideoIsReportedOnce() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val clip = PlaylistEntry(Channel(1, "Clip", "Tests"), address(server, "/synthetic-test.mp4"))
            val ends = java.util.concurrent.atomic.AtomicInteger()
            val reports = java.util.concurrent.CopyOnWriteArrayList<Triple<Long, Long, Boolean>>()
            // The 30-second clip starts 5 seconds before its end.
            val hooks = PlaybackHooks(25_000, onEnded = { ends.incrementAndGet() }) { position, length, ended -> reports += Triple(position, length, ended) }
            lateinit var window: ComposeWindow
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv end check"
                    setSize(960, 640)
                    setLocation(80, 80)
                    setContent {
                        MaterialTheme(colorScheme = darkColorScheme(primary = Saffron, background = Night, surface = Panel)) {
                            CompositionLocalProvider(LocalPlayback provides hooks) { PlayerPane(clip, Modifier.fillMaxSize()) }
                        }
                    }
                    isVisible = true
                }
            }
            try {
                val deadline = System.currentTimeMillis() + 25_000
                while (ends.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(100)
                assertTrue("The end was not reported: $reports", ends.get() == 1)
                Thread.sleep(2_000)
                assertTrue("The end was reported more than once", ends.get() == 1)
                assertTrue("No watched report at the end: $reports", reports.lastOrNull()?.third == true)
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }

    /**
     * The window's keys work the real player: Space pauses (which reports where it stopped), two quick presses of Left
     * go back twenty seconds rather than ten, Space plays again and F asks for full screen.
     */
    @Test fun keysWorkTheRealPlayer() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val clip = PlaylistEntry(Channel(1, "Clip", "Tests"), address(server, "/synthetic-test.mp4"))
            val reports = java.util.concurrent.CopyOnWriteArrayList<Long>()
            val fullScreen = java.util.concurrent.atomic.AtomicInteger()
            val shortcuts = PlayerShortcuts()
            val hooks = PlaybackHooks(15_000) { position, _, _ -> reports += position }
            lateinit var window: ComposeWindow
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv keys check"
                    setSize(960, 640)
                    setLocation(80, 80)
                    setContent {
                        MaterialTheme(colorScheme = darkColorScheme(primary = Saffron, background = Night, surface = Panel)) {
                            CompositionLocalProvider(LocalPlayback provides hooks, LocalPlayerSetup provides PlayerSetup(DesktopSettings(file = null), SleepTimer(), shortcuts)) {
                                PlayerPane(clip, Modifier.fillMaxSize(), onFullScreen = { if (it) fullScreen.incrementAndGet() })
                            }
                        }
                    }
                    isVisible = true
                }
            }
            fun press(key: androidx.compose.ui.input.key.Key): Boolean { var used = false; SwingUtilities.invokeAndWait { used = shortcuts.handle(key, down = true); shortcuts.released(key) }; return used }
            fun nextReport(within: Long): Long {
                val before = reports.size
                val deadline = System.currentTimeMillis() + within
                while (reports.size == before && System.currentTimeMillis() < deadline) Thread.sleep(50)
                assertTrue("No report: $reports", reports.size > before)
                return reports.last()
            }
            try {
                // The first regular report (ten seconds after the 30-second clip reached 15 s) shows it really plays.
                nextReport(within = 25_000)
                assertTrue(press(androidx.compose.ui.input.key.Key.Spacebar))
                val paused = nextReport(within = 3_000)
                assertTrue("Did not pause between 21 and 29 s: $reports", paused in 21_000..29_000)
                assertTrue(press(androidx.compose.ui.input.key.Key.DirectionLeft))
                assertTrue(press(androidx.compose.ui.input.key.Key.DirectionLeft))
                // Played straight after the seeks: libVLC may drop that play, and the player asks again.
                Thread.sleep(800)
                assertTrue(press(androidx.compose.ui.input.key.Key.Spacebar))
                Thread.sleep(2_500)
                assertTrue(press(androidx.compose.ui.input.key.Key.Spacebar))
                val back = nextReport(within = 3_000)
                // It played again for a second or two; one press of Left would leave it about ten seconds later.
                assertTrue("Two presses of Left did not go back 20 s from $paused: $reports", back in (paused - 20_000)..(paused - 16_500))
                assertTrue(press(androidx.compose.ui.input.key.Key.F))
                SwingUtilities.invokeAndWait { }
                assertEquals(1, fullScreen.get())
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }
}

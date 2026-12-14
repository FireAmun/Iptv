package com.fireamun.iptv.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.getOrNull
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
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
    /** As main() does. Compose reads this once, when the first window opens, so every test here runs with it. */
    @Before fun menusAreWindows() { System.setProperty("compose.layers.type", "WINDOW") }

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
                    setContent { PlayerTheme { PlayerPane(entry, Modifier.fillMaxSize(), onFullScreen = { fullScreenAsked.set(it) }) } }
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
     * Closing the player while a video plays: libVLC stops in the background with its video window moved into a
     * hidden holder, so the app is not held up and the window it draws into is not destroyed under it. The holder goes
     * once playback has stopped.
     */
    @Test fun closingThePlayerStopsItInTheBackground() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val entry = PlaylistEntry(Channel(1, "Synthetic test pattern", "Tests"), address(server, "/player-tracks/master.m3u8"))
            val open = androidx.compose.runtime.mutableStateOf(true)
            lateinit var window: ComposeWindow
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv closing check"
                    setSize(960, 640)
                    setLocation(80, 80)
                    setContent { PlayerTheme { if (open.value) PlayerPane(entry, Modifier.fillMaxSize()) } }
                    isVisible = true
                }
            }
            fun videos(): List<java.awt.Canvas> {
                val found = mutableListOf<java.awt.Canvas>()
                fun walk(component: java.awt.Component) {
                    if (component.javaClass == java.awt.Canvas::class.java) found += component as java.awt.Canvas
                    if (component is java.awt.Container) component.components.forEach(::walk)
                }
                SwingUtilities.invokeAndWait { walk(window.rootPane) }
                return found
            }
            try {
                Thread.sleep(6_000)
                val video = videos().single()
                val before = PlayerClosing.stoppedAside.get()
                // How long the event thread is held up from closing until playback has stopped.
                var longest = 0L
                val watching = java.util.concurrent.atomic.AtomicBoolean(true)
                val watcher = Thread {
                    while (watching.get()) {
                        val start = System.nanoTime()
                        SwingUtilities.invokeAndWait { }
                        longest = maxOf(longest, (System.nanoTime() - start) / 1_000_000)
                        Thread.sleep(5)
                    }
                }.apply { start() }
                SwingUtilities.invokeAndWait { open.value = false }
                val deadline = System.currentTimeMillis() + 10_000
                while ((video.isDisplayable || PlayerClosing.stoppedAside.get() == before) && System.currentTimeMillis() < deadline) Thread.sleep(20)
                watching.set(false); watcher.join()
                println("Closing the player held the app up for at most $longest ms")
                assertEquals("players stopped in the background", before + 1, PlayerClosing.stoppedAside.get())
                assertTrue("The video window was not let go once playback had stopped", !video.isDisplayable)
                assertTrue("The video window is still in the app's window", videos().isEmpty())
                var holders = 0
                SwingUtilities.invokeAndWait { holders = window.rootPane.layeredPane.components.count { it is java.awt.Panel } }
                assertEquals("holders left in the window", 0, holders)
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
                        PlayerTheme {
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
                        PlayerTheme {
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
                        PlayerTheme {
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
                        PlayerTheme {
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

    /**
     * Picking a quality starts the stream again in it: from the same place, still paused when it was paused, and with
     * only that version loaded from then on.
     */
    @Test fun aPickedQualityCarriesOnFromTheSamePlace() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val entry = PlaylistEntry(Channel(1, "Synthetic test pattern", "Tests", com.fireamun.iptv.core.model.ContentKind.MOVIE), address(server, "/player-tracks/quality-master.m3u8"))
            val sleep = SleepTimer()
            val setup = PlayerSetup(DesktopSettings(file = null), sleep)
            lateinit var window: ComposeWindow
            lateinit var roots: Collection<RootForTest>
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv quality check"
                    roots = composeRoots(this)
                    setSize(1100, 640)
                    setLocation(80, 80)
                    setContent { PlayerTheme { CompositionLocalProvider(LocalPlayerSetup provides setup, LocalPlayback provides androidx.compose.runtime.remember { PlaybackHooks(startAtMs = 6_000) }) { PlayerPane(entry, Modifier.fillMaxSize()) } } }
                    isVisible = true
                }
            }
            fun nodes(): List<androidx.compose.ui.semantics.SemanticsNode> {
                fun all(node: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.SemanticsNode> = listOf(node) + node.children.flatMap(::all)
                return roots.flatMap { all(it.semanticsOwner.unmergedRootSemanticsNode) }
            }
            fun tagged(tag: String) = nodes().filter { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) == tag }
            fun <T> onUi(block: () -> T): T { var result: Result<T>? = null; SwingUtilities.invokeAndWait { result = runCatching(block) }; return result!!.getOrThrow() }
            fun text(tag: String) = onUi { tagged(tag).firstOrNull()?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text } }
            fun click(tag: String, index: Int = 0) = onUi { tagged(tag)[index].let { node -> generateSequence(node) { it.parent }.plus(node.children).firstNotNullOf { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.action } }() }
            fun position() = onUi { tagged("player_seek").firstOrNull()?.let { node -> (listOf(node) + node.children).firstNotNullOfOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)?.current } } }
            fun await(what: String, condition: () -> Boolean) {
                val deadline = System.currentTimeMillis() + 20_000
                while (!condition()) { assertTrue("Timed out waiting for $what (${text("player_state")}, ${position()})", System.currentTimeMillis() < deadline); Thread.sleep(50) }
            }
            fun requests() = generateSequence { server.takeRequest(10, java.util.concurrent.TimeUnit.MILLISECONDS) }.map { it.url.encodedPath.substringAfterLast('/') }.toList()
            try {
                await("playing from 6 s") { text("player_state") == Words.playing() && (position() ?: 0f) > 5_500f }
                click("player_pause")
                await("paused") { text("player_state") == Words.paused() }
                // A menu takes the keyboard while it is open: Esc closes it, and the down arrow and Enter choose in it.
                fun menus() = onUi { java.awt.Window.getWindows().count { it !== window && it.isShowing } }
                fun type(vararg keys: Int) = Robot().run { for (key in keys) { keyPress(key); keyRelease(key); delay(200) } }
                onUi { window.toFront() }
                Thread.sleep(500)
                click("player_sleep"); await("the sleep menu") { menus() == 1 }; Thread.sleep(500)
                type(java.awt.event.KeyEvent.VK_ESCAPE); await("Esc to close the menu") { menus() == 0 }
                assertEquals(null, sleep.minutesLeft())
                click("player_sleep"); await("the sleep menu") { menus() == 1 }; Thread.sleep(500)
                type(java.awt.event.KeyEvent.VK_DOWN, java.awt.event.KeyEvent.VK_ENTER); await("Enter to choose") { menus() == 0 }
                assertTrue("Nothing was chosen", sleep.minutesLeft() != null)
                val paused = position()!!
                requests()
                click("player_quality")
                // The menu is a window of its own above the button, with Automatic and then the two sizes. It opens with the
                // list still to be read, so give it a moment.
                await("the menu") { onUi { java.awt.Window.getWindows().any { it !== window && it.isShowing } } }
                Thread.sleep(1_500)
                val robot = Robot()
                System.getProperty("desktop.screenshots")?.let { folder -> File(folder).mkdirs(); ImageIO.write(robot.createScreenCapture(onUi { window.bounds }), "png", File(folder, "player-quality.png")) }
                // VLC may still be loading ahead while it is paused; only the list itself counts.
                assertEquals("reading the list is one request", 1, requests().count { it == "quality-master.m3u8" })
                val (x, y) = onUi {
                    val scale = window.graphicsConfiguration.defaultTransform.scaleX.toFloat()
                    val button = tagged("player_quality").first().boundsInWindow
                    val corner = window.contentPane.locationOnScreen
                    // The last choice, 320 x 180, is one row (48) and the menu's edge (8) above the button.
                    (corner.x + button.center.x / scale).toInt() to (corner.y + button.top / scale - 32).toInt()
                }
                robot.mouseMove(x, y); robot.delay(200)
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.delay(60); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                await("opening") { text("player_state") == Words.opening() }
                await("paused again") { text("player_state") == Words.paused() }
                Thread.sleep(1_000)
                assertEquals(Words.paused(), text("player_state"))
                assertTrue("Paused at $paused, then at ${position()}", position()!! in (paused - 3_500f)..(paused + 2_500f))
                val loaded = requests().filter { it.startsWith("video-") && it.endsWith(".ts") }
                assertTrue("Loaded $loaded", loaded.isNotEmpty() && loaded.all { it.startsWith("video-180-") })
                click("player_pause")
                await("playing on") { text("player_state") == Words.playing() }
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }

    /**
     * The player page in a real window. In full screen the controls float over the video, go away when the mouse rests
     * and come back when it moves, all without starting the video again.
     */
    @Test fun fullScreenControlsFloatOverTheVideo() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val entry = PlaylistEntry(Channel(1, "Synthetic test pattern", "Tests"), address(server, "/player-tracks/master.m3u8"))
            val list = listOf(entry, PlaylistEntry(Channel(2, "Another channel", "Tests"), address(server, "/synthetic-test.mp4")))
            val shape = WindowShape()
            val created = java.util.concurrent.atomic.AtomicInteger()
            lateinit var window: ComposeWindow
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv full screen check"
                    setSize(1200, 700)
                    setLocation(60, 60)
                    setContent {
                        DesktopTheme(PlayerChoices()) {
                            PlayerPage(entry, "Tests", shape.fullScreen, EntryMarks(favourite = true, canMark = true, detail = null), "Live TV", onBack = {}, onFavourite = {}, onOptions = {}, notice = {},
                                side = { place -> CatalogueList(list, androidx.compose.foundation.lazy.rememberLazyListState(), true, false, { EntryMarks(false, true, null) }, {}, { _, _ -> }, place, current = entry, sidePadding = androidx.compose.ui.unit.Dp(8f)) }) { place ->
                                androidx.compose.runtime.remember { created.incrementAndGet() }
                                PlayerPane(entry, place, shape.fullScreen, { on -> if (on) shape.enterFullScreen() else shape.leave() })
                            }
                        }
                    }
                    isVisible = true
                }
                shape.attach(window)
            }
            val robot = Robot()
            fun capture(name: String): java.awt.image.BufferedImage {
                var bounds = Rectangle()
                SwingUtilities.invokeAndWait { bounds = window.bounds }
                return robot.createScreenCapture(bounds).also { image ->
                    System.getProperty("desktop.screenshots")?.let { folder -> File(folder).mkdirs(); ImageIO.write(image, "png", File(folder, name)) }
                }
            }
            /** How much of the band where the controls float has the panel's dark colour. */
            fun panel(image: java.awt.image.BufferedImage): Int {
                var dark = 0; var all = 0
                for (y in image.height - 110 until image.height - 40 step 3) for (x in image.width / 4 until image.width * 3 / 4 step 3) {
                    val rgb = image.getRGB(x, y); all++
                    if (maxOf(rgb shr 16 and 0xff, rgb shr 8 and 0xff, rgb and 0xff) < 50) dark++
                }
                return dark * 100 / all
            }
            try {
                Thread.sleep(6_000)
                SwingUtilities.invokeAndWait { window.toFront() }
                Thread.sleep(500)
                capture("player-page.png")
                robot.mouseMove(500, 300)
                SwingUtilities.invokeAndWait { shape.enterFullScreen() }
                Thread.sleep(1_500)
                val shown = panel(capture("player-full-controls.png"))
                Thread.sleep(4_000)
                val hidden = panel(capture("player-full-video.png"))
                robot.mouseMove(560, 320); robot.delay(250); robot.mouseMove(600, 340)
                Thread.sleep(800)
                val again = panel(capture("player-full-again.png"))
                // The controls' window covers the whole video; a double-click between them still reaches it.
                robot.mouseMove(600, 300)
                repeat(2) { robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); robot.delay(60) }
                Thread.sleep(1_000)
                assertEquals("full screen after a double-click", false, shape.fullScreen)
                assertTrue("The controls do not float over the video ($shown% panel)", shown > 60)
                assertTrue("The controls stayed over the video ($hidden% panel)", hidden < 40)
                assertTrue("The controls did not come back ($again% panel)", again > 60)
                assertEquals("times the player was created", 1, created.get())
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }

    /**
     * The small player in a real window: in the corner, without a frame and in front, still playing; the mouse moves and
     * resizes it, a double-click goes back; and the window returns to where it was, from maximised and full screen too.
     */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun theSmallPlayerKeepsPlayingInFront() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        assumeTrue("VLC not available", VlcRuntime.status is VlcRuntime.Status.Ready)
        served { server ->
            val entry = PlaylistEntry(Channel(1, "Synthetic test pattern", "Tests"), address(server, "/synthetic-test.mp4"))
            val shape = WindowShape()
            val setup = PlayerSetup(DesktopSettings(file = null), SleepTimer(), PlayerShortcuts(), shape)
            val created = java.util.concurrent.atomic.AtomicInteger()
            val next = androidx.compose.runtime.mutableStateOf(false)
            val nextPlayed = java.util.concurrent.atomic.AtomicInteger()
            lateinit var window: ComposeWindow
            val usual = Rectangle(140, 90, 1100, 700)
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv small player check"
                    minimumSize = SMALLEST_WINDOW
                    bounds = usual
                    setContent(onPreviewKeyEvent = { event ->
                        if (event.type == KeyEventType.KeyUp) setup.shortcuts.released(event.key)
                        setup.shortcuts.handle(event.key, event.type == KeyEventType.KeyDown)
                    }) {
                        DesktopTheme(PlayerChoices()) {
                            CompositionLocalProvider(LocalPlayerSetup provides setup) {
                                PlayerPage(entry, "Tests", shape.fullScreen || shape.small, EntryMarks(favourite = true, canMark = true, detail = null), null, onBack = {}, onFavourite = {}, onOptions = {},
                                    notice = { if (next.value) UpNextCard(entry, 7, { nextPlayed.incrementAndGet() }, {}, Modifier.fillMaxWidth(), small = shape.small) }, side = {}) { place ->
                                    androidx.compose.runtime.remember { created.incrementAndGet() }
                                    PlayerPane(entry, place, shape.fullScreen) { on -> if (on) shape.enterFullScreen() else shape.leave() }
                                }
                            }
                        }
                    }
                    isVisible = true
                }
                shape.attach(window)
            }
            val robot = Robot().apply { autoDelay = 30 }
            fun <T> onUi(block: () -> T): T { var result: Result<T>? = null; SwingUtilities.invokeAndWait { result = runCatching(block) }; return result!!.getOrThrow() }
            fun settle(block: () -> Unit) { onUi(block); Thread.sleep(1_500) }
            fun capture(name: String, around: Int = 0): java.awt.image.BufferedImage = robot.createScreenCapture(onUi { window.bounds.apply { grow(around, around) } }).also { image ->
                System.getProperty("desktop.screenshots")?.let { folder -> File(folder).mkdirs(); ImageIO.write(image, "png", File(folder, name)) }
            }
            fun coloured(image: java.awt.image.BufferedImage): Int {
                var found = 0; var all = 0
                for (y in image.height / 4 until image.height * 3 / 4 step 3) for (x in image.width / 4 until image.width * 3 / 4 step 3) {
                    val rgb = image.getRGB(x, y); val r = rgb shr 16 and 0xff; val g = rgb shr 8 and 0xff; val b = rgb and 0xff
                    all++; if (maxOf(r, g, b) - minOf(r, g, b) > 60) found++
                }
                return found * 100 / all
            }
            /** How dark the right half of the bottom bar's place is. */
            fun bars(image: java.awt.image.BufferedImage): Int {
                var dark = 0; var all = 0
                for (y in image.height - 60 until image.height - 20 step 3) for (x in image.width * 3 / 5 until image.width - 70 step 3) {
                    val rgb = image.getRGB(x, y); all++
                    if (maxOf(rgb shr 16 and 0xff, rgb shr 8 and 0xff, rgb and 0xff) < 50) dark++
                }
                return dark * 100 / all
            }
            fun drag(fromX: Int, fromY: Int, dx: Int, dy: Int) {
                robot.mouseMove(fromX, fromY); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                for (step in 1..10) robot.mouseMove(fromX + dx * step / 10, fromY + dy * step / 10)
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); Thread.sleep(600)
            }
            try {
                Thread.sleep(6_000)
                settle { window.toFront() }
                capture("small-before.png")
                val frame = onUi { window.insets.top }
                assertTrue("The window has a title bar at first", frame > 0)

                settle { shape.enter() }
                val first = onUi { window.bounds }
                assertEquals(java.awt.Dimension(SMALL_WIDTH, 270), first.size)
                assertEquals("title bar", 0, onUi { window.insets.top })
                assertTrue(onUi { window.isAlwaysOnTop })
                capture("small-open.png", 30)

                // The next episode's card floats above the bottom bar, where the mouse reaches it.
                settle { next.value = true }
                capture("small-next.png", 30)
                robot.mouseMove(first.x + first.width - 38, first.y + first.height - 100); robot.delay(300)
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                settle { next.value = false }
                assertEquals("Play now", 1, nextPlayed.get())

                drag(first.centerX.toInt(), first.centerY.toInt(), -300, -200)
                assertEquals(Rectangle(first.x - 300, first.y - 200, first.width, first.height), onUi { window.bounds })
                capture("small-moved.png", 30)
                drag(first.x - 300 + 2, first.y - 200 + 2, -160, -90)
                assertEquals(Rectangle(first.x - 460, first.y - 290, 640, 360), onUi { window.bounds })
                capture("small-resized.png", 30)
                // The bars take the new width, then go when the mouse rests.
                val wide = bars(robot.createScreenCapture(onUi { window.bounds }))
                assertTrue("The bars do not fit the new size ($wide% dark)", wide > 60)
                Thread.sleep(3_500)
                val picture = coloured(capture("small-video.png", 30))
                assertTrue("The video does not fill the small player ($picture% coloured)", picture > 60)
                val rest = bars(robot.createScreenCapture(onUi { window.bounds }))
                assertTrue("The bars stayed over the video ($rest% dark)", rest < 30)

                // A double-click goes back to the window as it was.
                val shown = onUi { window.bounds }
                robot.mouseMove(shown.centerX.toInt(), shown.centerY.toInt())
                repeat(2) { robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK) }
                Thread.sleep(1_500)
                assertEquals(false, shape.small)
                assertEquals(usual, onUi { window.bounds })
                assertEquals(frame, onUi { window.insets.top })
                assertEquals(false, onUi { window.isAlwaysOnTop })
                capture("small-after.png")

                // It opens where it was last, also from a maximised window, which comes back maximised.
                settle { window.placement = androidx.compose.ui.window.WindowPlacement.Maximized }
                settle { shape.enter() }
                assertEquals(shown, onUi { window.bounds })
                settle { shape.leave() }
                assertEquals(androidx.compose.ui.window.WindowPlacement.Maximized, onUi { window.placement })
                settle { window.placement = androidx.compose.ui.window.WindowPlacement.Floating }
                assertEquals(usual, onUi { window.bounds })

                // From full screen and to it: the whole screen, also while the controls open and close over it, and Windows' taskbar under it.
                val screen = onUi { window.graphicsConfiguration.bounds }
                settle { shape.enterFullScreen() }
                assertEquals(screen, onUi { window.bounds })
                settle { shape.enter() }
                assertEquals(shown, onUi { window.bounds })
                assertTrue(onUi { window.isAlwaysOnTop })
                settle { shape.enterFullScreen() }
                assertEquals(screen, onUi { window.bounds })
                assertEquals(false, onUi { window.isAlwaysOnTop })
                Thread.sleep(4_000)
                assertTrue("The video does not fill the screen", coloured(capture("full-video.png")) > 60)
                assertEquals(screen, onUi { window.bounds })
                settle { shape.leave() }
                assertEquals(usual, onUi { window.bounds })
                assertEquals(frame, onUi { window.insets.top })

                // The keyboard stays with the player: P opens and leaves it, also after a click on a bar or the video.
                fun press(key: Int = java.awt.event.KeyEvent.VK_P) { robot.keyPress(key); robot.keyRelease(key); Thread.sleep(1_500) }
                fun click(x: Int, y: Int) { robot.mouseMove(x, y); robot.delay(300); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); Thread.sleep(800) }
                fun focus() = onUi { java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner.toString() }
                settle { window.toFront() }
                press(); assertTrue("P opens the small player; focus ${focus()}", shape.small)
                press(); assertEquals("P leaves the small player; focus ${focus()}", false, shape.small)
                press(); click(shown.x + 120, shown.y + 28)
                press(); assertEquals("P after a click on a bar; focus ${focus()}", false, shape.small)
                press(); click(shown.centerX.toInt(), shown.centerY.toInt())
                press(); assertEquals("P after a click on the video; focus ${focus()}", false, shape.small)

                // F fills the screen from the small player and from the window, where its controls float too, and goes back.
                val full = java.awt.event.KeyEvent.VK_F
                fun place() = onUi { if (window.isMinimized) null else window.bounds }
                press(); press(full)
                assertEquals(false, shape.small)
                assertEquals(screen, place())
                press(full); assertEquals(usual, place())
                press(full); assertEquals(screen, place())
                robot.mouseMove(screen.centerX.toInt(), screen.centerY.toInt()); Thread.sleep(800)
                capture("full-from-window.png")
                press(full); assertEquals(usual, place())

                // Closed, it waits in the taskbar and comes back as it was.
                settle { shape.enter() }
                settle { shape.leave(minimise = true) }
                assertTrue(onUi { window.isMinimized })
                settle { window.isMinimized = false }
                assertEquals(usual, onUi { window.bounds })
                assertEquals("times the player was created", 1, created.get())
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }

    /**
     * What [window] shows (not the menus, which are windows of their own), as Compose's own tests see it. Compose has no public way to it for a real
     * window; this sets the listener its test library uses. Set it before the content.
     */
    private fun composeRoots(window: ComposeWindow): Collection<RootForTest> {
        val roots = java.util.concurrent.CopyOnWriteArrayList<RootForTest>()
        val listener = Class.forName("androidx.compose.ui.platform.PlatformContext\$RootForTestListener")
        val proxy = java.lang.reflect.Proxy.newProxyInstance(listener.classLoader, arrayOf(listener)) { _, method, arguments ->
            val root = arguments?.firstOrNull() as? RootForTest
            if (root != null) { if (method.name.contains("Created")) roots.add(root) else if (method.name.contains("Disposed")) roots.remove(root) }
            null
        }
        ComposeWindow::class.java.methods.single { it.name.startsWith("setRootForTestListener") }.invoke(window, proxy)
        return roots
    }
}

package com.fireamun.iptv.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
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
            lateinit var window: ComposeWindow
            lateinit var roots: Collection<RootForTest>
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv quality check"
                    roots = composeRoots(this)
                    setSize(1100, 640)
                    setLocation(80, 80)
                    setContent { PlayerTheme { CompositionLocalProvider(LocalPlayback provides androidx.compose.runtime.remember { PlaybackHooks(startAtMs = 6_000) }) { PlayerPane(entry, Modifier.fillMaxSize()) } } }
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
            val full = androidx.compose.runtime.mutableStateOf(false)
            val created = java.util.concurrent.atomic.AtomicInteger()
            lateinit var window: ComposeWindow
            SwingUtilities.invokeAndWait {
                window = ComposeWindow().apply {
                    title = "Amar Iptv full screen check"
                    isUndecorated = true
                    setSize(1200, 700)
                    setLocation(60, 60)
                    setContent {
                        DesktopTheme(PlayerChoices()) {
                            PlayerPage(entry, "Tests", full.value, EntryMarks(favourite = true, canMark = true, detail = null), "Live TV", onBack = {}, onFavourite = {}, onOptions = {}, notice = {},
                                side = { place -> CatalogueList(list, androidx.compose.foundation.lazy.rememberLazyListState(), true, false, { EntryMarks(false, true, null) }, {}, { _, _ -> }, place, current = entry, sidePadding = androidx.compose.ui.unit.Dp(8f)) }) { place ->
                                androidx.compose.runtime.remember { created.incrementAndGet() }
                                PlayerPane(entry, place, full.value, { full.value = it })
                            }
                        }
                    }
                    isVisible = true
                }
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
                SwingUtilities.invokeAndWait { full.value = true }
                Thread.sleep(1_500)
                val shown = panel(capture("player-full-controls.png"))
                Thread.sleep(4_000)
                val hidden = panel(capture("player-full-video.png"))
                robot.mouseMove(560, 320); robot.delay(250); robot.mouseMove(600, 340)
                Thread.sleep(800)
                val again = panel(capture("player-full-again.png"))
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

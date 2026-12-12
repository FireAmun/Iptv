package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.designsystem.TextSize
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import java.io.File
import javax.imageio.ImageIO

@OptIn(ExperimentalTestApi::class)
class SmallPlayerTest {
    @get:Rule val temporary = TemporaryFolder()

    private val screen = Rectangle(0, 0, 1920, 1032)
    private val second = Rectangle(1920, 0, 1280, 984)

    /** The bottom right corner of the app's screen at first; then where it was, while that is still on a screen. */
    @Test fun opensInTheCornerAndThenWhereItWas() {
        assertEquals(Rectangle(1416, 738, 480, 270), smallPlace(null, listOf(screen, second)))
        val moved = Rectangle(2000, 40, 640, 360)
        assertEquals(moved, smallPlace(moved, listOf(screen, second)))
        assertEquals("its screen was unplugged", Rectangle(1416, 738, 480, 270), smallPlace(moved, listOf(screen)))
    }

    @Test fun edgesAndCornersAreCaughtNearTheBorder() {
        val size = Dimension(480, 270)
        assertEquals(Edge.NONE, Edge.at(Point(240, 135), size))
        assertEquals(Edge.NONE, Edge.at(Point(12, 12), size))
        assertEquals(Edge(-1, 0), Edge.at(Point(3, 135), size))
        assertEquals(Edge(1, 0), Edge.at(Point(479, 135), size))
        assertEquals(Edge(0, -1), Edge.at(Point(240, 0), size))
        assertEquals(Edge(1, 1), Edge.at(Point(478, 268), size))
        assertEquals(Edge(1, 1), Edge.at(Point(468, 268), size))
        assertEquals(Edge(-1, 1), Edge.at(Point(2, 265), size))
    }

    /** It keeps its shape, the far side stays in place, and it gets neither tiny nor wider than the screen. */
    @Test fun resizingKeepsTheShape() {
        val start = Rectangle(1000, 500, 480, 270)
        assertEquals(Rectangle(1000, 500, 640, 360), resized(start, Edge(1, 1), 160, 20, 1920))
        assertEquals(Rectangle(840, 410, 640, 360), resized(start, Edge(-1, -1), -160, -10, 1920))
        assertEquals(Rectangle(1000, 410, 640, 360), resized(start, Edge(0, -1), 300, -90, 1920))
        assertEquals(Rectangle(1160, 500, 320, 180), resized(start, Edge(-1, 0), 900, 0, 1920))
        assertEquals(1920, resized(start, Edge(1, 0), 5_000, 0, 1920).width)
    }

    private val playlist = """
        #EXTM3U
        #EXTINF:-1 group-title="News",News One
        https://example.invalid/one.m3u8
        #EXTINF:-1 group-title="Sport",Sport Live
        https://example.invalid/two.m3u8
    """.trimIndent()

    /** The small player shows only the video and its own bars, with the same player; closing it goes back to the library. */
    @Test fun onlyThePlayerShowsInTheSmallWindow() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        val shape = WindowShape()
        val sleep = SleepTimer()
        var created = 0
        setContent {
            DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { SavedPlaylists(File(temporary.root, "library"), TestProtector) }, sleep = sleep, shape = shape, openFile = { file.path },
                player = { entry, modifier, full, _ ->
                    val setup = LocalPlayerSetup.current
                    val id = remember { ++created }
                    Column(modifier) {
                        Text("Player $id ${entry.channel.title}", Modifier.testTag("player"))
                        if (setup.shape.small) SmallPlayerTop(titleOf(entry), { setup.shape.leave() }, setup.onClose)
                        else PlayerControls(null, PlayerSnapshot.Closed, PlaybackOutcome.PLAYING, setup, full, Modifier.fillMaxWidth(), {}, {}, {}, {}, {}, {}, {}, { _, done -> done() }, {})
                    }
                })
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 2 }
        onAllNodesWithTag("channel").filterToOne(hasText("Sport Live")).performClick()
        onNodeWithTag("player_small").performClick()
        waitForIdle()
        assertTrue(shape.small)
        onNodeWithTag("player_back").assertDoesNotExist()
        onAllNodesWithTag("channel").assertCountEquals(0)
        onNodeWithTag("small_title").assertTextEquals("Sport Live")

        onNodeWithTag("small_leave").performClick()
        waitForIdle()
        assertFalse(shape.small)
        onNodeWithTag("player_back").assertExists()
        onNodeWithTag("player").assertTextEquals("Player 1 Sport Live")
        assertEquals("times the player was created", 1, created)

        onNodeWithTag("player_small").performClick()
        onNodeWithTag("small_close").performClick()
        waitForIdle()
        assertFalse(shape.small)
        onNodeWithTag("player").assertDoesNotExist()
        onAllNodesWithTag("channel").assertCountEquals(2)

        // The sleep timer ends it too.
        onAllNodesWithTag("channel").filterToOne(hasText("Sport Live")).performClick()
        onNodeWithTag("player_small").performClick()
        sleep.startMillis(200)
        waitUntil(timeoutMillis = 5_000) { !shape.small }
        onNodeWithTag("player").assertDoesNotExist()
    }

    /** Every button of the player's own bar fits at every width the window allows, with all its menus and the sleep timer running. */
    @Test fun thePlayersBarKeepsItsButtons() {
        val full = PlayerSnapshot.Closed.copy(timeMs = 4_354_000, lengthMs = 6_000_000, seekable = true, volume = 80,
            audioTracks = listOf(Track(-1, "Disable"), Track(1, "English"), Track(2, "Arabic")), audioTrack = 1, subtitleTracks = listOf(Track(-1, "Disable"), Track(3, "English")), subtitleTrack = 3)
        runDesktopComposeUiTest(width = 1300, height = 300) {
            var width by mutableStateOf(1_100)
            var snapshot by mutableStateOf(full)
            var arabic by mutableStateOf(false)
            var text by mutableStateOf(TextSize.NORMAL)
            val settings = DesktopSettings(file = null)
            val sleep = SleepTimer().apply { start(120) }
            setContent {
                AppLanguage.Follow(settings)
                LaunchedEffect(arabic) { settings.setArabic(arabic) }
                DesktopTheme(PlayerChoices(display = DisplayLook(textSize = text))) {
                    PlayerControls(null, snapshot, PlaybackOutcome.PLAYING, PlayerSetup(settings, sleep), false, Modifier.width(width.dp), {}, {}, {}, {}, {}, {}, {}, { _, done -> done() }, {})
                }
            }
            for (size in TextSize.entries) for (language in listOf(false, true)) for (live in listOf(false, true)) for (wide in 520..1_200 step 20) {
                width = wide; arabic = language; text = size; snapshot = if (live) full.copy(seekable = false) else full
                waitForIdle()
                for (tag in listOf("player_small", "player_fullscreen")) {
                    val place = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
                    assertTrue("$tag at $wide, $size, Arabic $language, live $live: $place", place.width >= 43f && place.right <= wide)
                }
            }
        }
    }

    /** The player's Picture button changes the same choice as Settings, marks the one in use, and leaves the smallest bar. */
    @Test fun thePictureButtonChangesThePictureSetting() {
        runDesktopComposeUiTest(width = 1300, height = 400) {
            var width by mutableStateOf(1_100)
            val settings = DesktopSettings(file = null)
            setContent {
                DesktopTheme(PlayerChoices()) {
                    PlayerControls(null, PlayerSnapshot.Closed.copy(lengthMs = 60_000, seekable = true), PlaybackOutcome.PLAYING, PlayerSetup(settings, SleepTimer()), false,
                        Modifier.width(width.dp), {}, {}, {}, {}, {}, {}, {}, { _, done -> done() }, {})
                }
            }
            assertEquals(PictureMode.FIT, settings.choices.picture)
            onNodeWithTag("player_picture").assertContentDescriptionEquals(Words.picture()).performClick()
            waitForIdle()
            onNodeWithTag("player_picture_fit").assertIsSelected()
            onNodeWithTag("player_picture_stretch").performClick()
            waitForIdle()
            assertEquals(PictureMode.STRETCH, settings.choices.picture)
            onNodeWithTag("player_picture_stretch").assertDoesNotExist()
            onNodeWithTag("player_picture").performClick(); waitForIdle()
            onNodeWithTag("player_picture_stretch").assertIsSelected()
            onNodeWithTag("player_picture_fill").performClick(); waitForIdle()
            assertEquals(PictureMode.FILL, settings.choices.picture)
            width = 560; waitForIdle()
            onNodeWithTag("player_picture").assertDoesNotExist()
        }
    }

    /** Its bars at the size it opens with and at its smallest, with a film, a live channel and a failure, in both languages. */
    @Test fun theBarsFitTheSmallWindow() {
        val film = PlayerSnapshot.Closed.copy(timeMs = 4_354_000, lengthMs = 6_000_000, seekable = true, volume = 80)
        for (arabic in listOf(false, true)) for ((width, height) in listOf(SMALL_WIDTH to 270, SMALLEST_WIDTH to 180)) runDesktopComposeUiTest(width = width, height = height) {
            var snapshot by mutableStateOf(film)
            var outcome by mutableStateOf(PlaybackOutcome.PAUSED)
            var sought = -1L
            setContent {
                AppLanguage.Follow(remember { DesktopSettings(file = null).apply { setArabic(arabic) } })
                DesktopTheme(PlayerChoices()) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF335577))) {
                        SmallPlayerTop("A channel with quite a long name, as providers like them", {}, {}, Modifier.align(Alignment.TopCenter).padding(10.dp))
                        SmallPlayerBottom(snapshot, outcome, {}, {}, { sought = it }, {}, Modifier.align(Alignment.BottomCenter).padding(10.dp))
                    }
                }
            }
            fun shot(name: String) {
                waitForIdle()
                System.getProperty("desktop.screenshots")?.let { folder -> File(folder).mkdirs(); ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(folder, "small-$name-$width${if (arabic) "-ar" else ""}.png")) }
            }
            for (tag in listOf("small_leave", "small_close", "small_pause", "small_rewind", "small_forward", "small_mute")) onNodeWithTag(tag).assertIsDisplayed()
            shot("film")
            onNodeWithTag("small_forward").performClick()
            assertEquals(4_364_000, sought)
            snapshot = PlayerSnapshot.Closed.copy(volume = 80); outcome = PlaybackOutcome.PLAYING
            waitForIdle()
            onNodeWithTag("small_rewind").assertDoesNotExist()
            onNodeWithTag("small_state").assertTextEquals(if (arabic) "مباشر" else "Live")
            shot("live")
            outcome = PlaybackOutcome.FAILED
            waitForIdle()
            onNodeWithTag("small_retry").assertIsDisplayed()
            shot("failed")
        }
    }
}

package com.fireamun.iptv.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Button
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Opens a playlist file through the window's own buttons, then picks a group and searches. */
@OptIn(ExperimentalTestApi::class)
class DesktopAppTest {
    private val playlist = """
        #EXTM3U
        #EXTINF:-1 group-title="News",News One
        https://example.invalid/news-one
        #EXTINF:-1 group-title="Sport",Sport Live
        https://example.invalid/sport
        #EXTINF:-1 group-title="News",World News
        https://example.invalid/world
    """.trimIndent() + "\n"

    @Test fun choosingAFileListsItsChannels() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFF5CB5C))) { DesktopApp(openFile = { file.path }, player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) }) }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        onAllNodesWithTag("group").assertCountEquals(3) // All, News, Sport

        onNodeWithText("Sport").performClick()
        waitForIdle()
        onAllNodesWithTag("channel").assertCountEquals(1)
        onNodeWithText("Sport Live").assertExists()

        onNodeWithText("All").performClick()
        onNodeWithTag("search").performTextInput("world")
        waitForIdle()
        onAllNodesWithTag("channel").assertCountEquals(1)
        onNodeWithText("World News").performClick()
        onNodeWithTag("player").assertTextEquals("Now playing World News")

        System.getProperty("desktop.screenshots")?.let { folder ->
            File(folder).mkdirs()
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(folder, "desktop-preview.png"))
        }
    }

    @Test fun typedTextThatIsNotAPlaylistShowsAMessage() = runDesktopComposeUiTest(width = 1100, height = 720) {
        setContent { MaterialTheme { DesktopApp(openFile = { null }) } }
        onNodeWithTag("address").performTextInput("not a playlist")
        onNodeWithTag("open").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("error").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("error").assertTextEquals("Enter a playlist web address or choose a playlist file.")
        onAllNodesWithTag("channel").assertCountEquals(0)
    }

    /** Full screen leaves only the player; leaving it brings the library back, with the same player still there. */
    @Test fun fullScreenShowsOnlyThePlayer() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        var created = 0
        setContent {
            var full by remember { mutableStateOf(false) }
            MaterialTheme {
                DesktopApp(openFile = { file.path }, fullScreen = full, onFullScreen = { full = it }, player = { entry, modifier, isFull, setFull ->
                    val id = remember { ++created }
                    Button(onClick = { setFull(!isFull) }, modifier.testTag("player")) { Text("Player $id ${entry.channel.title}") }
                })
            }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        onNodeWithText("Sport Live").performClick()
        onNodeWithTag("player").performClick() // full screen on
        waitForIdle()
        onAllNodesWithTag("channel").assertCountEquals(0)
        onAllNodesWithTag("address").assertCountEquals(0)
        onAllNodesWithTag("group").assertCountEquals(0)
        onNodeWithText("Player 1 Sport Live").assertExists()
        onNodeWithTag("player").performClick() // and off again
        waitForIdle()
        onAllNodesWithTag("channel").assertCountEquals(3)
        onNodeWithText("Player 1 Sport Live").assertExists()
        org.junit.Assert.assertEquals("times the player was created", 1, created)
    }

    @Test fun anHttpAddressShowsTheNotice() = runDesktopComposeUiTest(width = 1100, height = 720) {
        setContent { MaterialTheme { DesktopApp(openFile = { null }) } }
        onAllNodesWithTag("http_notice").assertCountEquals(0)
        onNodeWithTag("address").performTextInput("https://example.invalid/list.m3u")
        waitForIdle()
        onAllNodesWithTag("http_notice").assertCountEquals(0)
        onNodeWithTag("address").performTextClearance()
        onNodeWithTag("address").performTextInput("  HTTP://example.invalid/list.m3u")
        waitForIdle()
        onNodeWithTag("http_notice").assertTextEquals(HTTP_NOTICE_TYPING)
    }

    @Test fun licencesListTheBundledParts() = runDesktopComposeUiTest(width = 1100, height = 720) {
        setContent { MaterialTheme { DesktopApp(openFile = { null }) } }
        onNodeWithTag("licences").performClick()
        waitForIdle()
        onNodeWithText("VLC media player 3.0.24 (libVLC and plugins)", substring = true).assertExists()
        onNodeWithTag("vlc_notice").assertExists()
        onNodeWithText("GPL 2 with the Classpath Exception", substring = true).assertExists()
        onNodeWithTag("licences_close").performClick()
        waitForIdle()
        onAllNodesWithTag("licences_text").assertCountEquals(0)
    }
}

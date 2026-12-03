package com.fireamun.iptv.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFF5CB5C))) { DesktopApp(openFile = { file.path }, player = { entry, modifier -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) }) }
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
}

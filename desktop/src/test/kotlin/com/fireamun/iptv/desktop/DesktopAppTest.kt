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
import androidx.compose.ui.test.*
import androidx.compose.runtime.key
import kotlinx.coroutines.runBlocking
import com.fireamun.iptv.core.designsystem.AccentColour
import com.fireamun.iptv.core.designsystem.LiveLayout
import com.fireamun.iptv.core.designsystem.StartPage
import com.fireamun.iptv.core.designsystem.TextSize
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Opens a playlist file through the window's own buttons, then picks a group and searches. */
@OptIn(ExperimentalTestApi::class)
class DesktopAppTest {
    @get:Rule val temporary = TemporaryFolder()

    /** Each test keeps its saved playlists in its own folder, never the real library. */
    private fun library(folder: File = File(temporary.root, "library")) = SavedPlaylists(folder, TestProtector)

    private fun ComposeUiTest.nav(page: LibraryPage) { onNodeWithTag(page.tag).performClick(); waitForIdle() }
    private fun ComposeUiTest.texts(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text }
    /** The names on the cards and rows of the page that shows, or of the list beside the player. */
    private fun ComposeUiTest.titles() = texts("channel")
    private fun ComposeUiTest.categories() = texts("category")
    private fun ComposeUiTest.category(name: String) { onAllNodesWithTag("category").filterToOne(hasText(name)).performClick(); waitForIdle() }
    private fun ComposeUiTest.pick(title: String) { onAllNodesWithTag("channel").filterToOne(hasText(title)).performClick(); waitForIdle() }
    /** Opens a film's or series' details and presses its button. */
    private fun ComposeUiTest.open(title: String) { pick(title); onNodeWithTag("detail_play").performClick(); waitForIdle() }
    private fun ComposeUiTest.back() { onNodeWithTag("player_back").performClick(); waitForIdle() }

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
            MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { file.path }, player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) }) }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        onNodeWithTag("category_all").assertIsSelected()
        assertEquals(listOf("News", "Sport"), categories())

        category("Sport")
        assertEquals(listOf("Sport Live"), titles())
        onNodeWithTag("category_all").performClick()
        // A plain M3U playlist says nothing about kinds: everything is Live TV, and the other pages are empty.
        nav(LibraryPage.MOVIES)
        onNodeWithTag("empty_view").assertExists()

        nav(LibraryPage.SEARCH)
        onNodeWithTag("search").performTextInput("world")
        waitForIdle()
        assertEquals(listOf("World News"), titles())
        pick("World News")
        onNodeWithTag("player").assertTextEquals("Now playing World News")
        back()
        onNodeWithTag("search_back").performClick()
        onNodeWithTag(LibraryPage.MOVIES.tag).assertIsSelected()
    }

    @Test fun typedTextThatIsNotAPlaylistShowsAMessage() = runDesktopComposeUiTest(width = 1100, height = 720) {
        setContent { MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null }) } }
        onNodeWithTag("address").performTextInput("not a playlist")
        onNodeWithTag("open").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("error").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("error").assertTextEquals("Enter a playlist web address or choose a playlist file.")
        onAllNodesWithTag("channel").assertCountEquals(0)
    }

    /** Full screen leaves only the player; leaving it brings its page back, with the same player still there. */
    @Test fun fullScreenShowsOnlyThePlayer() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        var created = 0
        setContent {
            var full by remember { mutableStateOf(false) }
            MaterialTheme {
                DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { file.path }, fullScreen = full, onFullScreen = { full = it }, player = { entry, modifier, isFull, setFull ->
                    val id = remember { ++created }
                    Button(onClick = { setFull(!isFull) }, modifier.testTag("player")) { Text("Player $id ${entry.channel.title}") }
                })
            }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        pick("Sport Live")
        // The player's page: Back and the list it was chosen from, without the library's own bars.
        onAllNodesWithTag("channel").assertCountEquals(3)
        onNodeWithTag(LibraryPage.LIVE.tag).assertDoesNotExist()
        onNodeWithTag("player").performClick() // full screen on
        waitForIdle()
        onAllNodesWithTag("channel").assertCountEquals(0)
        onNodeWithTag("player_back").assertDoesNotExist()
        onNodeWithText("Player 1 Sport Live").assertExists()
        onNodeWithTag("player").performClick() // and off again
        waitForIdle()
        onAllNodesWithTag("channel").assertCountEquals(3)
        onNodeWithText("Player 1 Sport Live").assertExists()
        org.junit.Assert.assertEquals("times the player was created", 1, created)
    }

    @Test fun anHttpAddressShowsTheNotice() = runDesktopComposeUiTest(width = 1100, height = 720) {
        setContent { MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null }) } }
        onAllNodesWithTag("http_notice").assertCountEquals(0)
        onNodeWithTag("address").performTextInput("https://example.invalid/list.m3u")
        waitForIdle()
        onAllNodesWithTag("http_notice").assertCountEquals(0)
        onNodeWithTag("address").performTextClearance()
        onNodeWithTag("address").performTextInput("  HTTP://example.invalid/list.m3u")
        waitForIdle()
        onNodeWithTag("http_notice").assertTextEquals(Words.httpTyping())
    }

    @Test fun licencesListTheBundledParts() = runDesktopComposeUiTest(width = 1100, height = 720) {
        setContent { MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null }) } }
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("licences").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("VLC media player 3.0.24 (libVLC and plugins)", substring = true).assertExists()
        onNodeWithTag("vlc_notice").assertExists()
        onNodeWithText("GPL 2 with the Classpath Exception", substring = true).assertExists()
        onNodeWithTag("licences_close").performClick()
        waitForIdle()
        onAllNodesWithTag("licences_text").assertCountEquals(0)
    }

    @Test fun settingsShowTheTermsThePrivacyPolicyAndTheSupportContact() = runDesktopComposeUiTest(width = 1100, height = 720) {
        setContent { MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null }) } }
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("about_support").performScrollTo().assertTextContains("gamerammar343@gmail.com", substring = true)
        for ((tag, heading) in listOf("about_terms" to "1. A player only", "about_privacy" to "Information stored on your computer")) {
            onNodeWithTag(tag).performScrollTo().performClick()
            onNodeWithText(heading).assertExists()
            onNodeWithTag("legal_close").performClick()
            onAllNodesWithTag("legal_text").assertCountEquals(0)
        }
    }

    /** A playlist opened once is back after a restart, from disk; it can be renamed, read again and removed. */
    @Test fun savedPlaylistsComeBackAndCanBeManaged() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val folder = File(temporary.root, "kept")
        val file = temporary.newFile("Family.m3u").apply { writeText(playlist) }
        var launch by mutableStateOf(0)
        setContent {
            MaterialTheme { key(launch) { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library(folder) }, openFile = { file.path }, player = { _, _, _, _ -> }) } }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        nav(LibraryPage.SETTINGS)
        onAllNodesWithTag("saved_playlist").assertCountEquals(1)
        onNodeWithText("Family", useUnmergedTree = true).assertExists()

        // Restart: the file is gone, yet the channels come back from the saved copy.
        file.delete()
        launch++
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        nav(LibraryPage.SETTINGS)
        onNodeWithText("3 entries", useUnmergedTree = true).assertExists()

        onNodeWithTag("saved_menu").performClick()
        onNodeWithTag("saved_rename").performClick()
        onNodeWithTag("rename_field").performTextClearance()
        onNodeWithTag("rename_save").assertIsNotEnabled()
        onNodeWithTag("rename_field").performTextInput("Living room")
        onNodeWithTag("rename_save").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Living room").fetchSemanticsNodes().isNotEmpty() }

        // Reading a missing file again fails, but keeps the saved channels on screen.
        onNodeWithTag("saved_menu").performClick()
        onNodeWithText("Read the file again").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("error").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("error").assertTextEquals("The file could not be read.")
        nav(LibraryPage.LIVE)
        onAllNodesWithTag("channel").assertCountEquals(3)
        nav(LibraryPage.SETTINGS)

        onNodeWithTag("saved_menu").performClick()
        onNodeWithTag("saved_remove").performClick()
        onNodeWithTag("remove_confirm").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("saved_playlist").fetchSemanticsNodes().isEmpty() }
        onAllNodesWithTag("channel").assertCountEquals(0)

        launch++
        waitForIdle()
        onAllNodesWithTag("channel").assertCountEquals(0)
        onNodeWithTag("address").assertExists() // the welcome, with the ways to add one
        nav(LibraryPage.SETTINGS)
        onAllNodesWithTag("saved_playlist").assertCountEquals(0)
    }

    /** Several saved playlists: choosing one opens it. */
    @Test fun choosingASavedPlaylistOpensIt() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val first = temporary.newFile("First.m3u").apply { writeText(playlist) }
        val second = temporary.newFile("Second.m3u").apply { writeText("#EXTM3U\n#EXTINF:-1 group-title=\"Kids\",Cartoons\nhttps://example.invalid/kids\n") }
        var next = first
        setContent { MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { next.path }, player = { _, _, _, _ -> }) } }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        next = second
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("choose_file").performClick()
        // An opened playlist shows at once, on its first page.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 1 }
        nav(LibraryPage.SETTINGS)
        onAllNodesWithTag("saved_playlist").assertCountEquals(2)

        onAllNodesWithTag("saved_open").filterToOne(hasText("First")).performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        assertEquals("News One", titles().first())
    }

    /** A library that can no longer be read says so, and can be cleared so playlists save again. */
    @Test fun anUnreadableLibraryCanBeCleared() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val folder = File(temporary.root, "damaged").apply { mkdirs() }
        File(folder, "library.bin").writeBytes(byteArrayOf(1, 2, 3))
        val file = temporary.newFile("Family.m3u").apply { writeText(playlist) }
        setContent { MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library(folder) }, openFile = { file.path }, player = { _, _, _, _ -> }) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("error").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("error").assertTextEquals("Saved playlists could not be read or written on this computer.")

        onNodeWithTag("library_reset").performClick()
        onNodeWithTag("library_reset_confirm").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("library_reset").fetchSemanticsNodes().isEmpty() }
        onAllNodesWithTag("error").assertCountEquals(0)

        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        onAllNodesWithTag("error").assertCountEquals(0)
    }

    /** One damaged saved playlist is reported, but does not offer to clear the rest; it can be removed. */
    @Test fun aDamagedPlaylistCanBeRemovedOnItsOwn() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val folder = File(temporary.root, "one-damaged")
        val saved = runBlocking { library(folder).save(PlaylistOrigin.LocalFile(temporary.newFile("Old.m3u").path), emptyList()) }
        File(folder, "playlist-${saved.playlist.id}.bin").writeBytes(byteArrayOf(1, 2, 3))
        setContent { MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library(folder) }, openFile = { null }, player = { _, _, _, _ -> }) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("error").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("error").assertTextEquals("Saved playlists could not be read or written on this computer.")
        onAllNodesWithTag("library_reset").assertCountEquals(0)
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("saved_menu").performClick()
        onNodeWithTag("saved_remove").performClick()
        onNodeWithTag("remove_confirm").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("saved_playlist").fetchSemanticsNodes().isEmpty() }
        onAllNodesWithTag("error").assertCountEquals(0)
    }

    /** Settings change the kept choices at once and keep them for the next launch. */
    @Test fun playerSettingsAreKept() = runDesktopComposeUiTest(width = 1100, height = 900) {
        val file = File(temporary.root, "settings.properties")
        val seeded = DesktopSettings(file).apply { audioChosen(Track(1, "Arabic", "ar")); subtitlesChosen(Track(-1, "Disable")) }
        assertEquals("ar", seeded.choices.audioLanguage)
        var launch by mutableStateOf(0)
        setContent { MaterialTheme { key(launch) { DesktopApp(settings = remember { DesktopSettings(file) }, saved = remember { library() }, openFile = { null }) } } }
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("settings_audio_language").assertTextEquals("Audio: Arabic")
        onNodeWithTag("settings_subtitle_language").assertTextEquals("Subtitles: Off")
        onNodeWithTag("settings_picture_fill").performScrollTo().performClick()
        onNodeWithTag("subtitle_style_custom").performScrollTo().performClick()
        onNodeWithTag("subtitle_colour_yellow").performScrollTo().performClick()
        onNodeWithTag("subtitle_background_box").performScrollTo().performClick()
        onNodeWithTag("subtitle_preview").assertExists()
        onNodeWithTag("settings_forget_languages").performScrollTo().performClick()
        onNodeWithTag("settings_audio_language").assertTextEquals("Audio: Automatic")
        onNodeWithTag("settings_forget_languages").assertIsNotEnabled()
        onNodeWithTag("display_text_large").performScrollTo().performClick()
        onNodeWithTag("display_accent_teal").performScrollTo().performClick()
        onNodeWithTag("display_live_list").performScrollTo().performClick()
        onNodeWithTag("display_logos_hide").performScrollTo().performClick()

        val kept = DesktopSettings(file).choices
        assertEquals(PlayerChoices(PictureMode.FILL, subtitleStyle = SubtitleStyle(standard = false, colour = SubtitleColour.YELLOW, background = SubtitleBackground.BOX),
            display = DisplayLook(TextSize.LARGE, AccentColour.TEAL, LiveLayout.LIST, liveLogos = false)), kept)
        launch++
        waitForIdle()
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("settings_picture_fill").assertIsSelected()
        onNodeWithTag("subtitle_colour_yellow").performScrollTo().assertIsSelected()
    }

    /** Hiding a category takes its channels off every page at once and after a restart, until Settings brings it back. */
    @Test fun hiddenCategoriesLeaveEveryList() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        var launch by mutableStateOf(0)
        setContent {
            MaterialTheme { key(launch) { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { file.path },
                player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) }) } }
        }
        fun pickHidden(name: String) { onAllNodesWithTag("category_pick").filterToOne(hasText(name)).performClick(); waitForIdle() }
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("hidden_detail").performScrollTo().assertTextEquals("Open a playlist to choose categories to hide.")
        onAllNodesWithTag("hide_live").assertCountEquals(0)
        onNodeWithTag("choose_file").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        // A favourite that was also watched, in the category to hide.
        onAllNodesWithTag("favourite_toggle")[0].performClick()
        pick("News One"); back()
        nav(LibraryPage.FAVOURITES)
        assertEquals(listOf("News One"), titles())

        nav(LibraryPage.SETTINGS)
        onNodeWithTag("hide_movies").performScrollTo().assertIsNotEnabled()
        onNodeWithTag("hide_live").assertTextEquals("Live TV · 0 hidden").performClick()
        pickHidden("News")
        onAllNodesWithTag("category_pick").filterToOne(hasText("News")).assertIsSelected()
        onNodeWithTag("category_picker_close").performClick()
        onNodeWithTag("hide_live").assertTextEquals("Live TV · 1 hidden")

        fun checkHidden() {
            nav(LibraryPage.LIVE)
            assertEquals(listOf("Sport Live"), titles()); assertEquals(listOf("Sport"), categories())
            nav(LibraryPage.FAVOURITES)
            onNodeWithTag("empty_view").assertExists()
            onNodeWithTag("view_recent").performClick(); waitForIdle()
            onNodeWithTag("empty_view").assertExists()
            nav(LibraryPage.SEARCH)
            onNodeWithTag("search").performTextInput("news"); waitForIdle()
            onNodeWithTag("empty_view").assertExists()
        }
        checkHidden()
        launch++
        waitForIdle()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().isNotEmpty() }
        checkHidden()

        // With everything hidden the page says so; unticking brings the channels and the favourite back.
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("hide_live").performScrollTo().performClick()
        pickHidden("Sport")
        onNodeWithTag("category_picker_close").performClick()
        nav(LibraryPage.LIVE)
        onNodeWithText("Everything here is hidden").assertExists()
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("hide_live").performScrollTo().performClick()
        pickHidden("News"); pickHidden("Sport")
        onNodeWithTag("category_picker_close").performClick()
        nav(LibraryPage.LIVE)
        assertEquals(listOf("News One", "Sport Live", "World News"), titles())
        nav(LibraryPage.FAVOURITES)
        assertEquals(listOf("News One"), titles())
    }

    /** When the sleep timer runs out, the player closes and full screen ends; changing channel keeps it counting. */
    @Test fun theSleepTimerClosesThePlayer() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        val sleep = SleepTimer()
        var full by mutableStateOf(false)
        setContent {
            MaterialTheme {
                DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, sleep = sleep, openFile = { file.path },
                    fullScreen = full, onFullScreen = { full = it },
                    player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) })
            }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        pick("Sport Live")
        sleep.start(30)
        pick("World News") // from the list beside the player
        onNodeWithTag("player").assertTextEquals("Now playing World News")
        assertNotNull("changing channel keeps the timer", sleep.endsAt)
        full = true
        sleep.startMillis(300)
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("player").fetchSemanticsNodes().isEmpty() }
        assertNull(sleep.endsAt)
        assertEquals(false, full)
        onAllNodesWithTag("channel").assertCountEquals(3)

        // Closing the player turns the timer off.
        pick("Sport Live")
        sleep.start(30)
        back()
        waitUntil(timeoutMillis = 5_000) { sleep.endsAt == null }
    }

    /** A star keeps a channel in Favourites; played channels show in Recently watched; both survive a restart and a refresh. */
    @Test fun favouritesAndRecentlyWatchedAreKept() = runDesktopComposeUiTest(width = 1100, height = 900) {
        val folder = File(temporary.root, "marks")
        val file = temporary.newFile("Family.m3u").apply { writeText(playlist) }
        var launch by mutableStateOf(0)
        setContent {
            MaterialTheme {
                key(launch) {
                    DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library(folder) }, openFile = { file.path },
                        player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) })
                }
            }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("favourite_toggle").fetchSemanticsNodes().size == 3 }
        nav(LibraryPage.FAVOURITES)
        onNodeWithTag("empty_view").assertExists()
        nav(LibraryPage.LIVE)

        onAllNodesWithTag("favourite_toggle")[1].assertContentDescriptionEquals("Add to favourites").performClick()
        onAllNodesWithTag("favourite_toggle")[1].assertContentDescriptionEquals("Remove from favourites")
        pick("World News")
        pick("News One")
        onNodeWithTag("player").assertTextEquals("Now playing News One")
        // The player's own heart marks what plays.
        onNodeWithTag("player_favourite").performClick()
        onNodeWithTag("player_favourite").assertContentDescriptionEquals("Remove from favourites").performClick()
        back()
        nav(LibraryPage.FAVOURITES)
        assertEquals(listOf("Sport Live"), titles())

        // Restart: everything comes back from the saved library.
        launch++
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("favourite_toggle").fetchSemanticsNodes().size == 3 }
        nav(LibraryPage.FAVOURITES)
        assertEquals(listOf("Sport Live"), titles())
        onNodeWithTag("view_recent").performClick()
        assertEquals(listOf("News One", "World News"), titles())

        // Reading the file again, with a new channel in front, keeps both on the same channels.
        file.writeText(playlist.replace("#EXTM3U\n", "#EXTM3U\n#EXTINF:-1 group-title=\"Kids\",Cartoons\nhttps://example.invalid/kids\n"))
        nav(LibraryPage.SETTINGS)
        onNodeWithTag("saved_menu").performClick()
        onNodeWithText("Read the file again").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("favourite_toggle").fetchSemanticsNodes().size == 4 }
        nav(LibraryPage.FAVOURITES)
        assertEquals(listOf("Sport Live"), titles())
        onNodeWithTag("view_recent").performClick()
        assertEquals(listOf("News One", "World News"), titles())
        pick("World News")
        back()
        assertEquals(listOf("World News", "News One"), titles())

        // Clearing empties it, also after a restart.
        onNodeWithTag("forget_recent").performClick()
        waitForIdle()
        onAllNodesWithTag("channel").assertCountEquals(0)
        onNodeWithTag("empty_view").assertExists()
        launch++
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("favourite_toggle").fetchSemanticsNodes().size == 4 }
        nav(LibraryPage.FAVOURITES)
        onNodeWithTag("view_recent").performClick()
        onAllNodesWithTag("channel").assertCountEquals(0)
    }

    /** A film remembers where it stopped and asks to continue; live channels never do; a finished film shows as watched. */
    @Test fun filmsContinueWhereTheyStopped() = runDesktopComposeUiTest(width = 1100, height = 900) {
        val folder = File(temporary.root, "progress")
        val file = temporary.newFile("Films.m3u").apply {
            writeText("#EXTM3U\n#EXTINF:-1 group-title=\"Films\",Film Seven\nhttps://example.invalid/movie/u/p/7.mkv\n#EXTINF:-1 group-title=\"News\",News One\nhttps://example.invalid/live/u/p/1.ts\n")
        }
        var hooks: PlaybackHooks? = null
        var launch by mutableStateOf(0)
        setContent {
            MaterialTheme {
                key(launch) {
                    DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library(folder) }, openFile = { file.path },
                        player = { entry, modifier, _, _ ->
                            val current = LocalPlayback.current
                            hooks = current
                            Text("Now playing ${entry.channel.title} from ${current.startAtMs}", modifier.testTag("player"))
                        })
                }
            }
        }
        fun details() = onAllNodesWithTag("channel_detail", useUnmergedTree = true).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { t -> t.text } }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { titles() == listOf("Film Seven", "News One") }

        // A plain file does not say what is a film, so everything is on Live TV; its address still tells that it can continue.
        onNodeWithTag("continue_watching").assertDoesNotExist()
        pick("Film Seven")
        onNodeWithTag("player").assertTextEquals("Now playing Film Seven from 0")
        runOnIdle { hooks!!.onProgress(754_000, 6_000_000, false) }
        back()
        pick("News One")
        runOnIdle { hooks!!.onProgress(30_000, 60_000, false) } // live: not kept
        back()
        onAllNodesWithTag("recent").assertCountEquals(1)
        assertEquals(listOf("Stopped at 12:34"), details())

        // Restart: choosing the film asks first; its card in Continue Watching goes straight on.
        launch++
        waitUntil(timeoutMillis = 10_000) { titles() == listOf("Film Seven", "News One") }
        pick("Film Seven")
        onNodeWithTag("resume_continue").performClick()
        onNodeWithTag("player").assertTextEquals("Now playing Film Seven from 754000")
        back()
        onNodeWithTag("recent").assertTextContains("12:34", substring = true).performClick()
        onNodeWithTag("player").assertTextEquals("Now playing Film Seven from 754000")
        back()
        pick("Film Seven")
        onNodeWithTag("resume_start_over").performClick()
        onNodeWithTag("player").assertTextEquals("Now playing Film Seven from 0")

        // Played to the end: watched, and the next time it starts at the beginning without asking.
        runOnIdle { hooks!!.onProgress(6_000_000, 6_000_000, true) }
        back()
        assertEquals(listOf("Watched"), details())
        onNodeWithTag("continue_watching").assertDoesNotExist()
        pick("Film Seven")
        onAllNodesWithTag("resume_continue").assertCountEquals(0)
        onNodeWithTag("player").assertTextEquals("Now playing Film Seven from 0")
        back()

        // Clearing recently watched forgets where films stopped.
        nav(LibraryPage.FAVOURITES)
        onNodeWithTag("view_recent").performClick()
        onNodeWithTag("forget_recent").performClick()
        nav(LibraryPage.LIVE)
        assertEquals(emptyList<String>(), details())
    }

    /** A series from a server playlist opens its episodes by season; an episode continues where it stopped. */
    @Test fun seriesOpenTheirEpisodes() = runDesktopComposeUiTest(width = 1100, height = 1000) {
        seriesServer().use { server ->
            var hooks: PlaybackHooks? = null
            setContent {
                MaterialTheme {
                    DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null },
                        player = { entry, modifier, _, _ ->
                            val current = LocalPlayback.current
                            hooks = current
                            Text("Now playing ${entry.channel.title} from ${current.startAtMs}", modifier.testTag("player"))
                        })
                }
            }
            onNodeWithTag("address").performTextInput(server.url("/get.php?username=amar&password=secret&type=m3u_plus").toString())
            onNodeWithTag("open").performClick()
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Live fixture") }
            nav(LibraryPage.SERIES)
            open("Series fixture")
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("episode").fetchSemanticsNodes().size == 2 }
            onNodeWithText("S1 E2 · Second").assertExists()
            onNodeWithTag("season_2").performClick()
            onNodeWithText("S2 E1 · Return").assertExists()
            onNodeWithTag("season_1").performClick()
            onNodeWithText("S1 E2 · Second").performClick()
            onNodeWithTag("player").assertTextEquals("Now playing Second from 0")
            runOnIdle { hooks!!.onProgress(65_000, 1_200_000, false) }
            waitForIdle()
            // The episodes stay beside the player, with the one that plays marked.
            onNodeWithTag("episode_detail", useUnmergedTree = true).assertTextEquals("Stopped at 1:05")
            onAllNodesWithTag("episode")[1].assertIsSelected()

            // Back to the series, then to the library: it is in Continue Watching and Recently watched, and offers to continue.
            back()
            onNodeWithTag("series_continue").assertExists()
            onNodeWithTag("series_back").performClick()
            onNodeWithTag("recent").assertTextContains("Series fixture").performClick()
            onNodeWithTag("series_continue").assertExists()
            nav(LibraryPage.FAVOURITES)
            onNodeWithTag("view_recent").performClick()
            open("Series fixture")
            onNodeWithTag("series_continue").assertTextEquals("Continue S1 E2 · Second from 1:05").performClick()
            onNodeWithTag("player").assertTextEquals("Now playing Second from 65000")
            onNodeWithText("S1 E2 · Second").performClick()
            onNodeWithTag("resume_continue").assertExists()
        }
    }

    /**
     * A playlist with live channels, films and series is split into the Android app's Live TV, Movies and Series
     * pages; the categories follow the page, while Search, Favourites and Recently watched cover them all.
     */
    @Test fun sectionsSplitAServerPlaylist() = runDesktopComposeUiTest(width = 1100, height = 900) {
        seriesServer().use { server ->
            setContent {
                MaterialTheme {
                    DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null },
                        player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) })
                }
            }
            onNodeWithTag("address").performTextInput(server.url("/get.php?username=amar&password=secret&type=m3u_plus").toString())
            onNodeWithTag("open").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag(LibraryPage.LIVE.tag).assertIsSelected()
            onNodeWithTag(LibraryPage.MOVIES.tag).assertIsNotSelected()
            assertEquals(listOf("Live fixture"), titles())
            assertEquals(listOf("Live group"), categories())

            nav(LibraryPage.MOVIES)
            assertEquals(listOf("Film fixture"), titles())
            assertEquals(listOf("Film group"), categories())
            category("Film group")
            open("Film fixture")
            onNodeWithTag("player").assertTextEquals("Now playing Film fixture")
            back()
            onAllNodesWithTag("category").filterToOne(hasText("Film group")).assertIsSelected()

            // Another page starts from all its categories.
            nav(LibraryPage.SERIES)
            assertEquals(listOf("Series fixture"), titles())
            assertEquals(listOf("Series group"), categories())
            onNodeWithTag("category_all").assertIsSelected()

            // Search and recently watched hold everything.
            nav(LibraryPage.SEARCH)
            onNodeWithTag("search").performTextInput("fixture")
            waitForIdle()
            onNodeWithTag("search_in_all").performClick(); waitForIdle()
            assertEquals(listOf("Live fixture", "Film fixture", "Series fixture"), titles())
            nav(LibraryPage.FAVOURITES)
            onNodeWithTag("view_recent").performClick()
            assertEquals(listOf("Film fixture"), titles())
            onNodeWithTag(LibraryPage.SERIES.tag).assertIsNotSelected()
            nav(LibraryPage.LIVE)
            assertEquals(listOf("Live fixture"), titles())
        }
    }

    /**
     * The Server login form, as on Android: Connect waits for every field, a login the app refuses stays in the form
     * with a message, http:// shows the notice, and the playlist opens under its name with its series. Cancel forgets
     * what was typed.
     */
    @Test fun aServerLoginOpensItsCatalogue() = runDesktopComposeUiTest(width = 1100, height = 900) {
        seriesServer().use { server ->
            setContent {
                MaterialTheme {
                    DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null },
                        player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) })
                }
            }
            onNodeWithTag("server_login").performClick()
            onNodeWithTag("submit_login").assertIsNotEnabled()
            onNodeWithTag("playlist_name").performTextInput("My provider")
            onNodeWithTag("server_url").performTextInput("not a server")
            onNodeWithTag("server_username").performTextInput("amar")
            onNodeWithTag("submit_login").assertIsNotEnabled()
            onNodeWithTag("server_password").performTextInput("secret")
            onNodeWithTag("login_http_notice").assertDoesNotExist()
            onNodeWithTag("submit_login").assertIsEnabled().performClick()
            onNodeWithTag("login_error").assertExists()
            onAllNodesWithTag("channel").assertCountEquals(0)

            // http:// is accepted with the Android notice; correcting the address clears the message.
            onNodeWithTag("server_url").performTextReplacement(server.url("/").toString())
            onNodeWithTag("login_error").assertDoesNotExist()
            onNodeWithTag("login_http_notice").assertTextEquals(Words.httpTyping())
            onNodeWithTag("submit_login").performClick()
            onNodeWithTag("submit_login").assertDoesNotExist()
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Live fixture") }
            nav(LibraryPage.SERIES)
            onNodeWithTag("error").assertDoesNotExist()

            // Its series open from the login, and refreshing loads it again from the server.
            open("Series fixture")
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("episode").fetchSemanticsNodes().size == 2 }
            onNodeWithText("S1 E1 · Pilot").performClick()
            onNodeWithTag("player").assertTextEquals("Now playing Pilot")
            back()
            nav(LibraryPage.SETTINGS)
            onNodeWithText("My provider", useUnmergedTree = true).assertExists()
            onNodeWithTag("http_source_notice").assertExists()
            onNodeWithTag("saved_menu").performClick()
            onNodeWithTag("saved_refresh").assertTextEquals("Refresh").performClick()
            // A refreshed playlist opens again on its first page, Live TV.
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Live fixture") }
            onNodeWithTag("error").assertDoesNotExist()
            nav(LibraryPage.SETTINGS)
            onAllNodesWithTag("saved_playlist").assertCountEquals(1)

            // Cancel forgets what was typed.
            onNodeWithTag("server_login").performClick()
            onNodeWithTag("server_username").performTextInput("someone")
            onNodeWithTag("login_cancel").performClick()
            onNodeWithTag("server_login").performClick()
            for (field in listOf("playlist_name", "server_url", "server_username", "server_password")) {
                assertEquals(field, "", onNodeWithTag(field).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
            }
            onNodeWithTag("login_cancel").performClick()
        }
    }

    /**
     * Search opened on the Movies or Series page looks through that section first, as posters; Everything widens it.
     * Its back arrow returns to the page it was opened from.
     */
    @Test fun searchFromMoviesOrSeriesStaysThere() = runDesktopComposeUiTest(width = 1100, height = 900) {
        seriesServer().use { server ->
            setContent {
                MaterialTheme {
                    DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null },
                        player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) })
                }
            }
            onNodeWithTag("server_login").performClick()
            onNodeWithTag("playlist_name").performTextInput("My provider")
            onNodeWithTag("server_url").performTextInput(server.url("/").toString())
            onNodeWithTag("server_username").performTextInput("amar")
            onNodeWithTag("server_password").performTextInput("secret")
            onNodeWithTag("submit_login").performClick()
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Live fixture") }
            for ((page, wanted) in listOf(LibraryPage.MOVIES to "Film fixture", LibraryPage.SERIES to "Series fixture")) {
                nav(page)
                nav(LibraryPage.SEARCH)
                onNodeWithTag("search").assertExists()
                onNodeWithTag("search").performTextReplacement("fixture")
                waitForIdle()
                assertEquals(page.name, listOf(wanted), titles())
                onNodeWithTag("search_in_${page.name.lowercase()}").assertIsSelected()
                onNodeWithTag("search_in_all").performClick(); waitForIdle()
                assertEquals(listOf("Live fixture", "Film fixture", "Series fixture"), titles())
                onNodeWithTag("search_back").performClick(); waitForIdle()
                onNodeWithTag(page.tag).assertIsSelected()
            }
        }
    }

    /**
     * A server playlist that falls back to its login (get.php answers 404) with one live channel, one film and one series:
     * Pilot (S1 E1), Second (S1 E2) and Return (S2 E1).
     */
    private fun seriesServer(userInfo: () -> String = { """{"user_info":{"auth":"1","status":"Active","exp_date":null,"allowed_output_formats":["m3u8","ts"]}}""" }) =
        mockwebserver3.MockWebServer().apply {
        dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): mockwebserver3.MockResponse {
                if (request.url.encodedPath.endsWith("get.php")) return mockwebserver3.MockResponse(code = 404)
                return mockwebserver3.MockResponse(body = when (request.url.queryParameter("action")) {
                    null -> userInfo()
                    "get_live_categories" -> """[{"category_id":"1","category_name":"Live group"}]"""
                    "get_live_streams" -> """[{"stream_id":10,"name":"Live fixture","category_id":"1"}]"""
                    "get_vod_categories" -> """[{"category_id":"2","category_name":"Film group"}]"""
                    "get_vod_streams" -> """[{"stream_id":20,"name":"Film fixture","category_id":"2","container_extension":"mp4"}]"""
                    "get_series_categories" -> """[{"category_id":"3","category_name":"Series group"}]"""
                    "get_series" -> """[{"series_id":30,"name":"Series fixture","category_id":"3"}]"""
                    "get_series_info" -> """{"episodes":{"1":[{"id":"31","title":"Pilot","season":1,"episode_num":1,"container_extension":"mp4"},{"id":"32","title":"Second","season":1,"episode_num":2,"container_extension":"mp4"}],"2":[{"id":"41","title":"Return","season":2,"episode_num":1,"container_extension":"mp4"}]}}"""
                    else -> "[]"
                })
            }
        }
        start()
    }

    /**
     * When an episode ends, the next one in its series starts after ten seconds, from where it stopped; Play now starts
     * it at once, Cancel stays, and turning autoplay off in Settings stops at the end.
     */
    @Test fun theNextEpisodeStartsAfterACountdown() = runDesktopComposeUiTest(width = 1100, height = 1000) {
        seriesServer().use { server ->
            val settings = DesktopSettings(file = null)
            var hooks: PlaybackHooks? = null
            setContent {
                MaterialTheme {
                    DesktopApp(settings = settings, saved = remember { library() }, openFile = { null },
                        player = { entry, modifier, _, _ ->
                            val current = LocalPlayback.current
                            hooks = current
                            Text("Now playing ${entry.channel.title} from ${current.startAtMs}", modifier.testTag("player"))
                        })
                }
            }
            onNodeWithTag("address").performTextInput(server.url("/get.php?username=amar&password=secret&type=m3u_plus").toString())
            onNodeWithTag("open").performClick()
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Live fixture") }
            nav(LibraryPage.SERIES)
            open("Series fixture")
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("episode").fetchSemanticsNodes().size == 2 }

            // Return was watched part way; Second ends and Return follows it, from where it stopped.
            onNodeWithTag("season_2").performClick()
            onNodeWithText("S2 E1 · Return").performClick()
            runOnIdle { hooks!!.onProgress(30_000, 1_200_000, false) }
            onNodeWithTag("season_1").performClick()
            onNodeWithText("S1 E2 · Second").performClick()
            onNodeWithTag("player").assertTextEquals("Now playing Second from 0")
            mainClock.autoAdvance = false
            runOnIdle { hooks!!.onEnded() }
            mainClock.advanceTimeByFrame()
            onNodeWithTag("up_next_title").assertTextEquals("S2 E1 · Return")
            onNodeWithTag("up_next_countdown").assertTextEquals("Next episode in 10 s")
            mainClock.advanceTimeBy(3_000)
            onNodeWithTag("up_next_countdown").assertTextEquals("Next episode in 7 s")
            mainClock.advanceTimeBy(7_500)
            onNodeWithTag("player").assertTextEquals("Now playing Return from 30000")
            onNodeWithTag("up_next").assertDoesNotExist()
            mainClock.autoAdvance = true

            // The last episode has nothing after it.
            runOnIdle { hooks!!.onEnded() }
            waitForIdle()
            onNodeWithTag("up_next").assertDoesNotExist()

            // Cancel stays on the episode that ended.
            onNodeWithTag("season_1").performClick()
            onNodeWithText("S1 E1 · Pilot").performClick()
            onNodeWithTag("player").assertTextEquals("Now playing Pilot from 0")
            mainClock.autoAdvance = false
            runOnIdle { hooks!!.onEnded() }
            mainClock.advanceTimeByFrame()
            onNodeWithTag("up_next_title").assertTextEquals("S1 E2 · Second")
            onNodeWithTag("up_next_cancel").performClick()
            mainClock.advanceTimeBy(11_000)
            onNodeWithTag("up_next").assertDoesNotExist()
            onNodeWithTag("player").assertTextEquals("Now playing Pilot from 0")
            mainClock.autoAdvance = true

            // Play now starts it at once.
            onNodeWithText("S1 E1 · Pilot").performClick()
            onNodeWithTag("player").assertTextEquals("Now playing Pilot from 0")
            runOnIdle { hooks!!.onEnded() }
            onNodeWithTag("up_next_play").performClick()
            onNodeWithTag("player").assertTextEquals("Now playing Second from 0")

            // With autoplay off in Settings, playback stops at the end.
            onNodeWithTag("player_options").performClick()
            onNodeWithTag("settings_autoplay_off").performScrollTo().performClick()
            onNodeWithTag("settings_close").performClick()
            assertFalse(settings.choices.autoplayNext)
            onNodeWithText("S1 E1 · Pilot").performClick()
            onNodeWithTag("player").assertTextEquals("Now playing Pilot from 0")
            runOnIdle { hooks!!.onEnded() }
            waitForIdle()
            onNodeWithTag("up_next").assertDoesNotExist()
            // Turned back on, the same ending offers the next episode again.
            settings.setAutoplayNext(true)
            waitForIdle()
            onNodeWithTag("up_next_title").assertTextEquals("S1 E2 · Second")
        }
    }


    /**
     * As on Android, the subscription is asked for only when Check is pressed: opening the dialog sends nothing, the
     * answer stays while the app runs, and a login the provider refuses says so.
     */
    @Test fun theSubscriptionIsCheckedOnlyWhenAsked() = runDesktopComposeUiTest(width = 1100, height = 900) {
        val expires = System.currentTimeMillis() / 1000 + 3 * 86_400 + 3_600
        val info = java.util.concurrent.atomic.AtomicReference("""{"user_info":{"auth":"1","status":"Active","exp_date":"$expires","is_trial":"0","active_cons":"1","max_connections":"2"}}""")
        val asked = java.util.concurrent.atomic.AtomicInteger()
        seriesServer(userInfo = { asked.incrementAndGet(); info.get() }).use { server ->
            setContent {
                MaterialTheme {
                    DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { null },
                        player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) })
                }
            }
            onNodeWithTag("address").performTextInput(server.url("/get.php?username=amar&password=secret&type=m3u_plus").toString())
            onNodeWithTag("open").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().isNotEmpty() }
            val opened = asked.get()
            nav(LibraryPage.SETTINGS)

            onNodeWithTag("saved_menu").performClick()
            // A playlist address has no login form to edit, but its provider can be asked.
            onNodeWithTag("saved_edit_login").assertDoesNotExist()
            onNodeWithTag("saved_subscription").performClick()
            onNodeWithTag("account_line").assertTextEquals("Press Check to ask your provider. The app only asks when you do.")
            onNodeWithTag("account_check").assertTextEquals("Check subscription")
            assertEquals(opened, asked.get())

            onNodeWithTag("account_check").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Active").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(opened + 1, asked.get())
            onNodeWithTag("account_expiry").assertTextContains("· 3 days left", substring = true)
            onNodeWithTag("account_connections").assertTextEquals("Connections in use: 1 of 2")
            onNodeWithTag("account_check").assertTextEquals("Check again")

            // Closed and opened again, the answer is still there; nothing more is asked.
            onNodeWithTag("account_close").performClick()
            onNodeWithTag("saved_menu").performClick()
            onNodeWithTag("saved_subscription").performClick()
            onNodeWithTag("account_line").assertTextEquals("Active")
            assertEquals(opened + 1, asked.get())

            // A login the provider no longer accepts.
            info.set("""{"user_info":{"auth":"0"}}""")
            onNodeWithTag("account_check").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Your provider refused this login.").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("account_expiry").assertDoesNotExist()
            onNodeWithTag("account_close").performClick()
        }
    }

    /**
     * Edit login opens the form filled in from the saved login. The edited login replaces that playlist and keeps its
     * favourites; a server and user name another saved playlist has is refused.
     */
    @Test fun aSavedLoginIsEditedWithoutTypingItAgain() = runDesktopComposeUiTest(width = 1100, height = 900) {
        seriesServer().use { server ->
            val saved = library()
            setContent {
                MaterialTheme {
                    DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { saved }, openFile = { null },
                        player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) })
                }
            }
            fun login(name: String, user: String) {
                onNodeWithTag("server_login").performClick()
                onNodeWithTag("playlist_name").performTextInput(name)
                onNodeWithTag("server_url").performTextInput(server.url("/").toString())
                onNodeWithTag("server_username").performTextInput(user)
                onNodeWithTag("server_password").performTextInput("secret")
                onNodeWithTag("submit_login").performClick()
            }
            login("My provider", "amar")
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Live fixture") }
            onNodeWithTag("favourite_toggle").performClick()
            nav(LibraryPage.SETTINGS)

            onNodeWithTag("saved_menu").performClick()
            onNodeWithTag("saved_edit_login").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("submit_login").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("Edit login").assertExists()
            fun editable(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
            assertEquals("My provider", editable("playlist_name"))
            assertEquals(server.url("/").toString(), editable("server_url"))
            assertEquals("amar", editable("server_username"))
            onNodeWithTag("submit_login").assertIsEnabled()
            onNodeWithTag("playlist_name").performTextReplacement("Renamed provider")
            onNodeWithTag("server_username").performTextReplacement("amar2")
            onNodeWithTag("submit_login").performClick()
            // The edited playlist opens on its first page, with its favourite.
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Live fixture") }
            onNodeWithTag("favourite_toggle").assertContentDescriptionEquals("Remove from favourites")
            onNodeWithTag("error").assertDoesNotExist()
            nav(LibraryPage.SETTINGS)
            onNodeWithText("Renamed provider", useUnmergedTree = true).assertExists()
            onAllNodesWithTag("saved_playlist").assertCountEquals(1)
            val id = runBlocking { saved.directory() }.playlists.single().id
            assertEquals("amar2", (runBlocking { saved.origin(id) } as PlaylistOrigin.Server).username)

            // A second login may not be edited into the first one's server and user name.
            login("Second", "other")
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Live fixture") }
            nav(LibraryPage.SETTINGS)
            onAllNodesWithTag("saved_playlist").assertCountEquals(2)
            onAllNodesWithTag("saved_menu")[1].performClick()
            onNodeWithTag("saved_edit_login").performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("submit_login").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("server_username").performTextReplacement("amar2")
            onNodeWithTag("submit_login").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("error").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("error").assertTextEquals("Another saved playlist already uses this server and user name.")
            assertEquals(listOf("Renamed provider", "Second"), runBlocking { saved.directory() }.playlists.map { it.name })
        }
    }

    /** A playlist opens on the page chosen in Settings, and the groups follow the chosen order. */
    @Test fun playlistsOpenOnTheChosenPage() = runDesktopComposeUiTest(width = 1100, height = 900) {
        val settings = DesktopSettings(file = null).apply { setStartPage(StartPage.MOVIES) }
        seriesServer().use { server ->
            setContent {
                MaterialTheme {
                    DesktopApp(settings = settings, saved = remember { library() }, openFile = { null },
                        player = { entry, modifier, _, _ -> Text("Now playing ${entry.channel.title}", modifier.testTag("player")) })
                }
            }
            onNodeWithTag("address").performTextInput(server.url("/get.php?username=amar&password=secret&type=m3u_plus").toString())
            onNodeWithTag("open").performClick()
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Film fixture") }
            onNodeWithTag(LibraryPage.MOVIES.tag).assertIsSelected()
            onNodeWithTag("favourite_toggle").performClick()

            // Favourites: the playlist opens on them when it is opened again.
            nav(LibraryPage.SETTINGS)
            onNodeWithTag("settings_start_favourites").performScrollTo().performClick()
            assertEquals(StartPage.FAVOURITES, settings.choices.startPage)
            onNodeWithTag("saved_menu").performClick()
            onNodeWithTag("saved_refresh").performClick()
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Film fixture") }
            onNodeWithTag(LibraryPage.FAVOURITES.tag).assertIsSelected()
        }
    }

    @Test fun groupsGoFromAToZOrInPlaylistOrder() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply {
            deleteOnExit()
            writeText("#EXTM3U\n#EXTINF:-1 group-title=\"Sport\",Sport Live\nhttps://example.invalid/sport\n#EXTINF:-1 group-title=\"News\",News One\nhttps://example.invalid/news\n")
        }
        val settings = DesktopSettings(file = null).apply { setStartPage(StartPage.SERIES) }
        setContent { MaterialTheme { DesktopApp(settings = settings, saved = remember { library() }, openFile = { file.path }) } }
        onNodeWithTag("choose_file").performClick()
        // A playlist with only live channels opens on them, whatever page was chosen.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 2 }
        assertEquals(listOf("News", "Sport"), categories())
        settings.setGroupOrder(GroupOrder.PLAYLIST)
        waitForIdle()
        assertEquals(listOf("Sport", "News"), categories())
    }

    /**
     * The window's keys go to the player that shows, but not while the address or search has focus; starting a channel
     * takes the focus out of the search box.
     */
    @Test fun keysGoToThePlayerUnlessTyping() = runDesktopComposeUiTest(width = 1100, height = 720) {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        val shortcuts = PlayerShortcuts()
        val commands = mutableListOf<PlayerCommand>()
        setContent {
            MaterialTheme {
                DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { library() }, openFile = { file.path }, shortcuts = shortcuts,
                    player = { entry, modifier, _, _ ->
                        val setup = LocalPlayerSetup.current
                        androidx.compose.runtime.DisposableEffect(setup.shortcuts) { onDispose(setup.shortcuts.attach { commands += it; true }) }
                        Text("Now playing ${entry.channel.title}", modifier.testTag("player"))
                    })
            }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        assertFalse("nothing plays yet", shortcuts.handle(androidx.compose.ui.input.key.Key.Spacebar, down = true))
        shortcuts.released(androidx.compose.ui.input.key.Key.Spacebar)

        nav(LibraryPage.SEARCH)
        assertTrue("the search box is ready to type in", shortcuts.typing)
        onNodeWithTag("search").performTextInput("sport")
        pick("Sport Live")
        onNodeWithTag("player").assertTextEquals("Now playing Sport Live")
        assertFalse(shortcuts.typing)
        assertTrue(shortcuts.handle(androidx.compose.ui.input.key.Key.Spacebar, down = true))
        assertTrue(shortcuts.handle(androidx.compose.ui.input.key.Key.DirectionRight, down = true))
        assertEquals(listOf(PlayerCommand.PLAY_PAUSE, PlayerCommand.FORWARD), commands)

        // An open dialog keeps its keys.
        onNodeWithTag("player_options").performClick()
        waitForIdle()
        assertFalse("a dialog is open", shortcuts.handle(androidx.compose.ui.input.key.Key.M, down = true))
        onNodeWithTag("settings_close").performClick()
        waitForIdle()
        assertTrue(shortcuts.handle(androidx.compose.ui.input.key.Key.M, down = true))

        back()
        onNodeWithTag("search").performClick()
        waitForIdle()
        assertFalse("typing in search", shortcuts.handle(androidx.compose.ui.input.key.Key.M, down = true))
        assertEquals(3, commands.size)
    }
}

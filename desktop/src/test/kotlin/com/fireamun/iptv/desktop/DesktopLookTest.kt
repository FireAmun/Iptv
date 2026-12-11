package com.fireamun.iptv.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import com.fireamun.iptv.core.designsystem.AccentColour
import com.fireamun.iptv.core.designsystem.Cinema
import com.fireamun.iptv.core.designsystem.LiveLayout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.BasicStroke
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * The Windows app with the Android app's design: its pages, posters, details, themes and player page. With
 * `-Ddesktop.screenshots=<folder>` every page is also saved there as a picture.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopLookTest {
    @get:Rule val temporary = TemporaryFolder()

    /** A server login with a small catalogue and artwork drawn here. */
    private fun catalogue(asked: MutableList<String> = mutableListOf(), arabicNames: Boolean = false) = MockWebServer().apply {
        val films = listOf("Harbour Lights", "The Long Way Up", "Night Ferry", "Paper Moons", "Salt Road", "Second Sunrise", "Glass Garden", "Northbound", "Low Tide", "Ember", "The Clockmaker", "Wide Open")
        val shows = listOf("Station Nine", "Old Town", "Deep Field", "Kitchen Wars", "The Archive", "Cold Harbour")
        val channels = listOf("News One", "World News", "Sport Live", "Sport Two", "Cinema Gold", "Kids Club", "Nature HD", "Music Box", "City Radio TV", "History Now", "Food Network One", "Retro TV")
            .mapIndexed { i, name -> if (!arabicNames) name else when (i) { 0 -> "News One (HD)!"; 1 -> "قناة الأخبار"; 4 -> "سينما الذهبية HD"; else -> name } }
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                if (path.startsWith("/art/")) {
                    synchronized(asked) { asked += path }
                    val (kind, index) = path.removePrefix("/art/").removeSuffix(".png").split("-")
                    return MockResponse.Builder().addHeader("Content-Type", "image/png").body(Buffer().write(art(kind, index.toInt()))).build()
                }
                if (path.endsWith("get.php")) return MockResponse(code = 404)
                fun art(kind: String, index: Int) = url("/art/$kind-$index.png")
                return MockResponse(body = when (request.url.queryParameter("action")) {
                    null -> """{"user_info":{"auth":"1","status":"Active","exp_date":null,"allowed_output_formats":["m3u8","ts"]}}"""
                    "get_live_categories" -> """[{"category_id":"1","category_name":"News"},{"category_id":"2","category_name":"Sport"},{"category_id":"3","category_name":"Entertainment"}]"""
                    "get_live_streams" -> channels.mapIndexed { i, name -> """{"stream_id":${100 + i},"name":"$name","category_id":"${if (i < 2) 1 else if (i < 4) 2 else 3}","stream_icon":"${art("logo", i)}"}""" }.joinToString(",", "[", "]")
                    "get_vod_categories" -> """[{"category_id":"4","category_name":"Drama"},{"category_id":"5","category_name":"Adventure"}]"""
                    "get_vod_streams" -> films.mapIndexed { i, name -> """{"stream_id":${200 + i},"name":"$name","category_id":"${4 + i % 2}","container_extension":"mp4","stream_icon":"${art("poster", i)}","rating":"${7 + i % 3}.${i % 10}","year":"${2013 + i}"}""" }.joinToString(",", "[", "]")
                    "get_series_categories" -> """[{"category_id":"6","category_name":"Series"}]"""
                    "get_series" -> shows.mapIndexed { i, name -> """{"series_id":${300 + i},"name":"$name","category_id":"6","cover":"${art("poster", 20 + i)}","rating":"8.${i}"}""" }.joinToString(",", "[", "]")
                    "get_series_info" -> """{"episodes":{"1":[${(1..6).joinToString(",") { """{"id":"${400 + it}","title":"Chapter $it","season":1,"episode_num":$it,"container_extension":"mp4"}""" }}],"2":[{"id":"500","title":"Return","season":2,"episode_num":1,"container_extension":"mp4"}]}}"""
                    else -> "[]"
                })
            }
        }
        start()
    }

    private fun art(kind: String, index: Int): ByteArray {
        val poster = kind == "poster"
        val image = BufferedImage(if (poster) 300 else 240, if (poster) 450 else 150, BufferedImage.TYPE_INT_ARGB)
        with(image.createGraphics()) {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val hue = (index * 47 % 360) / 360f
            if (poster) {
                paint = GradientPaint(0f, 0f, java.awt.Color.getHSBColor(hue, .55f, .75f), 300f, 450f, java.awt.Color.getHSBColor((hue + .12f) % 1f, .7f, .25f))
                fillRect(0, 0, 300, 450)
                color = java.awt.Color(255, 255, 255, 60); fillOval(60 + index % 5 * 20, 70, 150, 150)
            } else {
                color = java.awt.Color.getHSBColor(hue, .7f, .85f); stroke = BasicStroke(12f); drawOval(70, 25, 100, 100)
                font = Font(Font.SANS_SERIF, Font.BOLD, 54); drawString("${index + 1}", if (index < 9) 104 else 88, 95)
            }
            dispose()
        }
        return java.io.ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        val folder = System.getProperty("desktop.screenshots") ?: return
        File(folder).mkdirs()
        val roots = onAllNodes(isRoot())
        val last = roots.fetchSemanticsNodes().lastIndex
        ImageIO.write(roots[last].captureToImage().toAwtImage(), "png", File(folder, "$name.png"))
    }

    private fun ComposeUiTest.page(page: LibraryPage) { onNodeWithTag(page.tag).performClick(); waitForIdle() }
    private fun ComposeUiTest.titles() = onAllNodesWithTag("channel").fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].first().text }

    /** The app's background, read from a corner that nothing covers. */
    private fun ComposeUiTest.background() = onRoot().captureToImage().toPixelMap().let { it[4, 4] }

    private fun ComposeUiTest.login(server: MockWebServer, shots: Boolean = true) {
        onNodeWithTag("server_login").performClick()
        onNodeWithTag("playlist_name").performTextInput("Living room")
        onNodeWithTag("server_url").performTextInput(server.url("/").toString())
        onNodeWithTag("server_username").performTextInput("amar")
        onNodeWithTag("server_password").performTextInput("secret")
        if (shots) shot("02-server-login")
        onNodeWithTag("submit_login").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Each page in turn, with what it must show. */
    @Test fun everyPageLooksLikeTheAndroidApp() = runDesktopComposeUiTest(width = 1280, height = 800) {
        val asked = mutableListOf<String>()
        catalogue(asked).use { server ->
            val settings = DesktopSettings(file = null).apply { setDark(true) }
            var hooks: PlaybackHooks? = null
            setContent {
                MaterialTheme {
                    DesktopApp(settings = settings, saved = androidx.compose.runtime.remember { SavedPlaylists(File(temporary.root, "library"), TestProtector) }, openFile = { null },
                        player = { entry, modifier, full, setFull ->
                            hooks = LocalPlayback.current
                            Column(modifier) {
                                Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black).testTag("player")) { Text(entry.channel.title.orEmpty(), color = Color.DarkGray) }
                                PlayerControls(null, PlayerSnapshot.Closed.copy(timeMs = 754_000, lengthMs = 6_000_000, seekable = true, volume = 80), PlaybackOutcome.PLAYING, LocalPlayerSetup.current, full,
                                    Modifier.fillMaxWidth(), {}, {}, {}, {}, {}, {}, {}, { _, done -> done() }, { setFull(!full) })
                            }
                        })
                }
            }
            shot("01-welcome")
            onNodeWithText("Your library, your screen").assertExists()
            login(server)

            // Live TV: channel tiles, categories, and the logos the playlist names.
            assertEquals("News One", titles().first())
            waitUntil(timeoutMillis = 10_000) { synchronized(asked) { asked.count { it.startsWith("/art/logo") } } >= 8 }
            Thread.sleep(700)
            shot("03-live-grid")
            settings.setDisplay { it.copy(liveLayout = LiveLayout.LIST) }
            waitForIdle()
            onNodeWithTag("catalogue_list").assertExists()
            shot("04-live-list")
            settings.setDisplay { it.copy(liveLayout = LiveLayout.GRID) }

            // A film shows its details before it plays, and then offers to continue from its page.
            page(LibraryPage.MOVIES)
            onNodeWithText("★ 8.1").assertDoesNotExist() // read aloud as a rating, not a star
            onAllNodesWithTag("channel").filterToOne(hasText("Night Ferry")).performClick()
            onNodeWithTag("player").assertDoesNotExist()
            Thread.sleep(500)
            shot("05-film-details")
            onNodeWithTag("detail_play").performClick()
            onNodeWithTag("player_title").assertTextEquals("Night Ferry")
            onNodeWithTag("player_side").assertDoesNotExist() // a film is not part of a list
            runOnIdle { hooks!!.onProgress(2_400_000, 6_000_000, false) }
            shot("06-film-playing")
            onNodeWithTag("player_back").performClick()
            onNodeWithTag("continue_watching").assertExists()
            onNodeWithTag("recent").assertTextContains("40:00", substring = true)
            onAllNodesWithTag("favourite_toggle")[1].performClick()
            Thread.sleep(700)
            shot("07-movies")

            // A series opens on its seasons; its player lists the episodes.
            page(LibraryPage.SERIES)
            Thread.sleep(500)
            shot("08-series")
            onAllNodesWithTag("channel").filterToOne(hasText("Old Town")).performClick()
            onNodeWithTag("detail_play").assertTextEquals("View episodes").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("episode").fetchSemanticsNodes().size >= 6 }
            shot("09-episodes")
            onAllNodesWithTag("episode")[1].performClick()
            onNodeWithText("Episodes").assertExists()
            shot("10-episode-playing")
            onNodeWithTag("player_back").performClick()

            page(LibraryPage.FAVOURITES)
            assertEquals(1, titles().size)
            shot("11-favourites")
            onNodeWithTag("view_recent").performClick()
            assertEquals(listOf("Old Town", "Night Ferry"), titles())

            // Search covers everything and says what each result is.
            onNodeWithTag("nav_search").performClick()
            onNodeWithTag("search").performTextInput("harbour")
            waitForIdle()
            assertEquals(listOf("Harbour Lights", "Cold Harbour"), titles())
            shot("12-search")
            onNodeWithTag("search_back").performClick()
            onNodeWithTag("view_favourites").assertExists()

            // A live channel plays beside the list it came from.
            page(LibraryPage.LIVE)
            onAllNodesWithTag("channel").filterToOne(hasText("Sport Live")).performClick()
            onNodeWithTag("player_side").assertExists()
            assertTrue("Sport Two" in titles())
            shot("13-live-playing")
            onNodeWithTag("player_options").performClick()
            onNodeWithTag("player_settings").assertExists()
            shot("14-player-options")
            onNodeWithTag("settings_close").performClick()
            onNodeWithTag("player_back").performClick()

            page(LibraryPage.SETTINGS)
            shot("15-settings")
            onNodeWithTag("hide_live").performScrollTo()
            shot("17-hidden-settings")
            onNodeWithTag("hide_live").performClick()
            onAllNodesWithTag("category_pick")[1].performClick()
            shot("17-hidden-picker")
            onNodeWithTag("category_picker_close").performClick()
            shot("17-hidden-chosen")
            onNodeWithTag("browse_categories").assertDoesNotExist()
            page(LibraryPage.LIVE)
            onNodeWithTag("browse_categories").performClick()
            onNodeWithTag("category_search").performTextInput("spo")
            waitForIdle()
            onAllNodesWithTag("category_pick").assertCountEquals(1)
            shot("16-categories")
            onNodeWithTag("category_pick").performClick()
            waitForIdle()
            assertEquals(listOf("Sport Live", "Sport Two"), titles())
        }
    }

    /** The appearance switch, highlight colours and channel logos, in light and dark. */
    @Test fun appearanceFollowsTheChoices() = runDesktopComposeUiTest(width = 1280, height = 800) {
        catalogue().use { server ->
            val settings = DesktopSettings(file = null).apply { setDark(false) }
            setContent {
                MaterialTheme { DesktopApp(settings = settings, saved = androidx.compose.runtime.remember { SavedPlaylists(File(temporary.root, "look"), TestProtector) }, openFile = { null }, player = { _, _, _, _ -> }) }
            }
            login(server)
            Thread.sleep(700)
            shot("20-live-light")
            val light = background()
            page(LibraryPage.MOVIES)
            Thread.sleep(700)
            shot("21-movies-light")
            page(LibraryPage.SETTINGS)
            shot("22-settings-light")
            onNodeWithTag("hide_live").performScrollTo()
            shot("24-light-hidden-settings")
            onNodeWithTag("hide_live").performClick()
            onAllNodesWithTag("category_pick")[1].performClick()
            shot("24-light-hidden-picker")
            onNodeWithTag("category_picker_close").performClick()
            shot("24-light-hidden-chosen")
            onNodeWithTag("appearance_switch").performScrollTo().performClick()
            waitForIdle()
            assertEquals(true, settings.choices.dark)
            val dark = background()
            assertNotEquals(light, dark)
            assertEquals(Cinema.Night, dark)
            onNodeWithTag("display_accent_sky").performScrollTo().performClick()
            assertEquals(AccentColour.SKY, settings.choices.display.accent)
            onNodeWithTag("display_logos_hide").performScrollTo().performClick()
            page(LibraryPage.LIVE)
            assertEquals(false, settings.choices.display.liveLogos)
            shot("23-live-no-logos-blue")
        }
    }

    /** Arabic, chosen on the first screen: every page in Arabic from right to left, with the player's bar from left to right. */
    @Test fun arabicRunsFromRightToLeft() = runDesktopComposeUiTest(width = 1280, height = 800) {
        catalogue(arabicNames = true).use { server ->
            val settings = DesktopSettings(file = null).apply { setDark(true); setArabic(false) }
            var hooks: PlaybackHooks? = null
            setContent {
                MaterialTheme {
                    DesktopApp(settings = settings, saved = androidx.compose.runtime.remember { SavedPlaylists(File(temporary.root, "arabic"), TestProtector) }, openFile = { null },
                        player = { entry, modifier, full, _ ->
                            hooks = LocalPlayback.current
                            Column(modifier) {
                                Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black).testTag("player"))
                                PlayerControls(titleOf(entry), PlayerSnapshot.Closed.copy(timeMs = 754_000, lengthMs = 6_000_000, seekable = true, volume = 80,
                                    audioTracks = listOf(Track(-1, "Disable"), Track(1, "English"), Track(2, "")), audioTrack = 1), PlaybackOutcome.PLAYING, LocalPlayerSetup.current, full,
                                    Modifier.fillMaxWidth(), {}, {}, {}, {}, {}, {}, {}, { _, done -> done() }, {},
                                    QualityMenu(Qualities.Listed(listOf(Quality(1920, 1080, 6_200_000), Quality(1280, 720, 2_500_000))), Quality(1280, 720, 2_500_000)))
                            }
                        })
                }
            }
            fun left(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.left
            assertTrue(left("nav_live") < left("nav_settings"))
            onNodeWithTag("language_ar", useUnmergedTree = true).performClick()
            waitForIdle()
            assertEquals(true, settings.choices.arabic)
            onNodeWithText("مكتبتك على شاشتك").assertExists()
            assertTrue(left("nav_live") > left("nav_settings"))
            shot("40-ar-welcome")
            onNodeWithTag("address").performTextInput("http://example.com/")
            shot("41-ar-address")
            onNodeWithTag("address").performTextClearance()
            login(server, shots = false)
            Thread.sleep(700)
            shot("42-ar-live")
            assertEquals("\u2068News One (HD)!\u2069", titles().first())
            page(LibraryPage.MOVIES)
            onAllNodesWithTag("channel")[2].performClick()
            Thread.sleep(500)
            shot("43-ar-details")
            onNodeWithTag("detail_play").assertTextEquals("تشغيل").performClick()
            runOnIdle { hooks!!.onProgress(2_400_000, 6_000_000, false) }
            onNodeWithTag("player_back").performClick()
            Thread.sleep(500)
            shot("44-ar-movies")
            page(LibraryPage.SERIES)
            onAllNodesWithTag("channel")[1].performClick()
            onNodeWithTag("detail_play").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("episode").fetchSemanticsNodes().size >= 6 }
            shot("45-ar-episodes")
            onAllNodesWithTag("episode")[1].performClick()
            // The player's bar keeps the order of time and of the Left and Right keys.
            assertTrue(left("player_rewind") < left("player_forward"))
            assertTrue(left("player_back") > left("player_options"))
            shot("46-ar-player")
            onNodeWithTag("player_audio").performClick()
            shot("47-ar-audio-menu")
            onAllNodesWithTag("player_audio_option")[2].assertTextEquals("المسار 2").performClick()
            onNodeWithTag("player_quality").performClick()
            shot("47-ar-quality-menu")
            onNodeWithTag("player_quality_auto").assertTextEquals("تلقائي").performClick()
            onNodeWithTag("player_sleep").performClick()
            shot("48-ar-sleep-menu")
            onNodeWithTag("player_sleep_120").assertTextEquals("ساعتان").performClick()
            onNodeWithTag("player_back").performClick()
            page(LibraryPage.FAVOURITES)
            shot("49-ar-favourites")
            onNodeWithTag("nav_search").performClick()
            onNodeWithTag("search").performTextInput("قناة")
            waitForIdle()
            assertEquals(1, titles().size)
            shot("50-ar-search")
            page(LibraryPage.SETTINGS)
            shot("51-ar-settings")
            onNodeWithTag("hide_live").performScrollTo()
            shot("56-ar-hidden-settings")
            onNodeWithTag("hide_live").performClick()
            onAllNodesWithTag("category_pick")[1].performClick()
            shot("56-ar-hidden-picker")
            onNodeWithTag("category_picker_close").performClick()
            shot("56-ar-hidden-chosen")
            onNodeWithTag("settings_picture_fit").performScrollTo()
            shot("52-ar-settings-player")
            onNodeWithTag("about_support").performScrollTo()
            shot("53-ar-about")
            onNodeWithTag("licences").performScrollTo().performClick()
            shot("53-ar-notices")
            onNodeWithTag("licences_close").performClick()
            onNodeWithTag("saved_menu").performScrollTo().performClick()
            shot("54-ar-playlist-menu")
            onNodeWithTag("saved_edit_login").performClick()
            waitForIdle()
            shot("55-ar-edit-login")
            onNodeWithTag("login_cancel").performClick()
            onNodeWithTag("language_en", useUnmergedTree = true).performScrollTo().performClick()
            waitForIdle()
            assertEquals(false, settings.choices.arabic)
            onNodeWithText("Your library").assertExists()
        }
    }

    /** The narrowest window, in Arabic and light colours. */
    @Test fun aSmallArabicWindowStillFits() = runDesktopComposeUiTest(width = 860, height = 600) {
        catalogue(arabicNames = true).use { server ->
            setContent {
                MaterialTheme { DesktopApp(settings = DesktopSettings(file = null).apply { setDark(false); setArabic(true) }, saved = androidx.compose.runtime.remember { SavedPlaylists(File(temporary.root, "small-ar"), TestProtector) },
                    openFile = { null }, player = { _, modifier, full, _ ->
                        Column(modifier) {
                            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black))
                            PlayerControls(null, PlayerSnapshot.Closed.copy(timeMs = 754_000, lengthMs = 6_000_000, seekable = true, volume = 80,
                                audioTracks = listOf(Track(-1, "Disable"), Track(1, "English"), Track(2, "Arabic")), audioTrack = 1, subtitleTracks = listOf(Track(-1, "Disable"), Track(3, "English")), subtitleTrack = 3),
                                PlaybackOutcome.PLAYING, LocalPlayerSetup.current, full, Modifier.fillMaxWidth(), {}, {}, {}, {}, {}, {}, {}, { _, done -> done() }, {})
                        }
                    }) }
            }
            shot("60-ar-small-welcome")
            login(server, shots = false)
            Thread.sleep(500)
            shot("61-ar-small-live")
            page(LibraryPage.SETTINGS)
            shot("62-ar-small-settings")
            onNodeWithTag("hide_live").performScrollTo()
            shot("64-ar-small-hidden-settings")
            onNodeWithTag("hide_live").performClick()
            onAllNodesWithTag("category_pick")[1].performClick()
            shot("64-ar-small-hidden-picker")
            onNodeWithTag("category_picker_close").performClick()
            shot("64-ar-small-hidden-chosen")
            page(LibraryPage.LIVE)
            onAllNodesWithTag("channel")[0].performClick()
            onNodeWithTag("player_fullscreen").assertIsDisplayed()
            onNodeWithTag("player_pause").assertIsDisplayed()
            shot("63-ar-small-player")
        }
    }

    /** The narrowest window still shows everything. */
    @Test fun aSmallWindowStillFits() = runDesktopComposeUiTest(width = 860, height = 600) {
        catalogue().use { server ->
            setContent {
                MaterialTheme { DesktopApp(settings = DesktopSettings(file = null).apply { setDark(true) }, saved = androidx.compose.runtime.remember { SavedPlaylists(File(temporary.root, "small"), TestProtector) }, openFile = { null },
                    player = { _, modifier, full, _ ->
                        Column(modifier) {
                            Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black))
                            PlayerControls(null, PlayerSnapshot.Closed.copy(timeMs = 754_000, lengthMs = 6_000_000, seekable = true, volume = 80,
                                audioTracks = listOf(Track(-1, "Disable"), Track(1, "English"), Track(2, "Arabic")), audioTrack = 1, subtitleTracks = listOf(Track(-1, "Disable"), Track(3, "English")), subtitleTrack = 3),
                                PlaybackOutcome.PLAYING, LocalPlayerSetup.current, full, Modifier.fillMaxWidth(), {}, {}, {}, {}, {}, {}, {}, { _, done -> done() }, {})
                        }
                    }) }
            }
            shot("30-small-welcome")
            login(server)
            Thread.sleep(500)
            shot("31-small-live")
            page(LibraryPage.SETTINGS)
            shot("32-small-settings")
            onNodeWithTag("hide_live").performScrollTo()
            shot("34-small-hidden-settings")
            onNodeWithTag("hide_live").performClick()
            onAllNodesWithTag("category_pick")[1].performClick()
            shot("34-small-hidden-picker")
            onNodeWithTag("category_picker_close").performClick()
            shot("34-small-hidden-chosen")
            page(LibraryPage.LIVE)
            onAllNodesWithTag("channel")[0].performClick()
            onNodeWithTag("player_fullscreen").assertIsDisplayed()
            onNodeWithTag("player_pause").assertIsDisplayed()
            shot("33-small-player")
        }
    }
}

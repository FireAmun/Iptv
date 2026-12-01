package com.fireamun.iptv.prototype

import android.app.Activity
import android.content.Intent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fireamun.iptv.core.data.*
import com.fireamun.iptv.core.model.*
import com.fireamun.iptv.core.playback.PictureMode
import com.fireamun.iptv.core.playback.PlayerPreferences
import com.fireamun.iptv.core.playback.SubtitleBackground
import com.fireamun.iptv.core.playback.SubtitleColour
import com.fireamun.iptv.core.playback.SubtitleSize
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** Settings shows the player choices and, only when asked, a server login's subscription. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class PlayerAndAccountSettingsTest {
    @get:Rule(order = 0) val diagnostics = TestDiagnostics()
    @get:Rule(order = 1) val locales = RestoreLocalesRule(diagnostics)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store get() = (instrumentation.targetContext.applicationContext as IptvApplication).libraryStore
    private val preferences get() = PlayerPreferences.get(instrumentation.targetContext)
    @get:Rule(order = 2) val appearance = object : ExternalResource() {
        private var original = true
        override fun before() { original = Appearance.isDark(instrumentation.targetContext); instrumentation.runOnMainSync { Appearance.setDark(instrumentation.targetContext, true) } }
        override fun after() { instrumentation.runOnMainSync { Appearance.setDark(instrumentation.targetContext, original) } }
    }
    @get:Rule(order = 3) val compose = createEmptyComposeRule()

    @Test fun phoneShowsPlayerChoicesAndChecksTheSubscriptionOnlyWhenAsked() = exercise(MobileActivity::class.java, false)
    @Test fun tvShowsPlayerChoicesAndChecksTheSubscriptionOnlyWhenAsked() = exercise(TvActivity::class.java, true)

    private fun exercise(activity: Class<out Activity>, tv: Boolean) {
        MockWebServer().use { server ->
            val expires = System.currentTimeMillis() / 1000 + 30L * 24 * 60 * 60 + 3600
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = if (request.url.queryParameter("action") == null)
                    MockResponse(body = """{"user_info":{"auth":1,"status":"Active","exp_date":"$expires","is_trial":"1","active_cons":"1","max_connections":"2"}}""")
                else MockResponse(code = 404)
            }
            server.start()
            runBlocking {
                store.save(SourceSpec.xtream("Subscription fixture", XtreamConnection.create(server.url("/").toString(), "fixture-user", "fixture-password")!!),
                    listOf(PlaylistEntry(Channel(0, "Account fixture", null, ContentKind.LIVE), MediaAddress.parse("https://example.invalid/live"))))
            }
            preferences.audioChosen("ar", automatic = false)
            preferences.subtitlesChosen(null, automatic = false, off = true)
            ActivityScenario.launch<Activity>(Intent(instrumentation.targetContext, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use {
                compose.waitUntil(20_000) { compose.onAllNodesWithText("Account fixture").fetchSemanticsNodes().isNotEmpty() }
                compose.openDestination("nav_settings", tv)
                await("library_list")

                // Opening Settings asks the provider nothing.
                scrollTo("account_status")
                compose.onNodeWithTag("account_line").assertTextContains("only asks when you do", substring = true)
                assertEquals(0, server.requestCount)
                click("account_check", tv)
                compose.waitUntil(10_000) { compose.onAllNodesWithText("Active (trial)").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("account_expiry").assertTextContains("days left", substring = true)
                compose.onNodeWithTag("account_connections").assertTextEquals("Connections in use: 1 of 2")
                compose.onNodeWithTag("account_check").assertTextEquals("Check again")
                if (tv) awaitFocus("account_check")
                assertEquals(1, server.requestCount)
                assertNull("Only the account is asked for", server.takeRequest(5, TimeUnit.SECONDS)!!.url.queryParameter("action"))
                captureSyntheticPreview(instrumentation, if (tv) "tv-subscription-dark-en" else "phone-subscription-dark-en")

                // The player section shows what the player remembered and changes the picture for every video.
                scrollTo("player_settings")
                compose.onNodeWithTag("settings_audio_language").assertTextEquals("Audio language: Arabic")
                compose.onNodeWithTag("settings_subtitle_language").assertTextEquals("Subtitles: Off")
                compose.onNodeWithTag("settings_picture_fit").assertIsSelected()
                click("settings_picture_fill", tv)
                compose.waitUntil(5000) { preferences.choices.value.picture == PictureMode.FILL }
                compose.onNodeWithTag("settings_picture_fill").assertIsSelected()
                captureSyntheticPreview(instrumentation, if (tv) "tv-player-settings-dark-en" else "phone-player-settings-dark-en")
                click("settings_forget_languages", tv)
                compose.waitUntil(5000) { !preferences.choices.value.remembersLanguages }
                if (tv) awaitFocus("settings_forget_languages")
                compose.onNodeWithTag("settings_audio_language").assertTextEquals("Audio language: Automatic")
                compose.onNodeWithTag("settings_subtitle_language").assertTextEquals("Subtitles: Automatic")
                assertEquals("Picture size stays when languages are forgotten", PictureMode.FILL, preferences.choices.value.picture)

                // Subtitle style starts from the device's caption settings; choosing my own style shows its options.
                compose.onNodeWithTag("subtitle_style_device").assertIsSelected()
                compose.onAllNodesWithTag("subtitle_size_large").assertCountEquals(0)
                click("subtitle_style_custom", tv)
                compose.waitUntil(5000) { !preferences.choices.value.subtitleStyle.followDevice }
                click("subtitle_colour_yellow", tv)
                compose.waitUntil(5000) { preferences.choices.value.subtitleStyle.colour == SubtitleColour.YELLOW }
                if (tv) awaitFocus("subtitle_colour_yellow")
                click("subtitle_size_extra_large", tv)
                compose.waitUntil(5000) { preferences.choices.value.subtitleStyle.size == SubtitleSize.EXTRA_LARGE }
                click("subtitle_background_box", tv)
                compose.waitUntil(5000) { preferences.choices.value.subtitleStyle.background == SubtitleBackground.BOX }
                scrollTo("subtitle_preview")
                captureSyntheticPreview(instrumentation, if (tv) "tv-subtitle-style-dark-en" else "phone-subtitle-style-dark-en")
                assertEquals(1, server.requestCount)
                diagnostics.phase(TestDiagnostics.Phase.BEFORE_SCENARIO_CLOSE)
            }
            diagnostics.phase(TestDiagnostics.Phase.AFTER_SCENARIO_CLOSE)
        }
    }

    private fun await(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun awaitFocus(tag: String) = compose.waitUntil(5000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().singleOrNull()?.config?.getOrElse(SemanticsProperties.Focused) { false } == true
    }
    private fun scrollTo(tag: String) {
        compose.onNodeWithTag("library_list").performScrollToNode(hasTestTag(tag))
        await(tag)
    }
    private fun click(tag: String, tv: Boolean) {
        scrollTo(tag)
        if (tv) {
            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.RequestFocus)
            awaitFocus(tag)
            compose.onNodeWithTag(tag).assertIsDisplayed().performKeyInput { pressKey(Key.DirectionCenter) }
        } else compose.onNodeWithTag(tag).assertIsDisplayed().performClick()
    }
}

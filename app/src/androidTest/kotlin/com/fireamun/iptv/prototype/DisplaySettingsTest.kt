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
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.SourceSpec
import com.fireamun.iptv.core.designsystem.AccentColour
import com.fireamun.iptv.core.designsystem.DisplayPreferences
import com.fireamun.iptv.core.designsystem.LiveLayout
import com.fireamun.iptv.core.designsystem.StartPage
import com.fireamun.iptv.core.designsystem.TextSize
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

/** Settings → Display changes text size, colour, start page, the live list and hidden categories, and each one shows. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class DisplaySettingsTest {
    @get:Rule(order = 0) val diagnostics = TestDiagnostics()
    @get:Rule(order = 1) val locales = RestoreLocalesRule(diagnostics)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as IptvApplication
    private val display get() = DisplayPreferences.get(instrumentation.targetContext)
    private fun reset() { display.reset(); display.update { it.copy(startPage = StartPage.LIVE) } }
    @get:Rule(order = 2) val choices = object : ExternalResource() {
        override fun before() { reset(); app.hiddenCategories.clear() }
        override fun after() { reset(); app.hiddenCategories.clear() }
    }
    @get:Rule(order = 3) val compose = createEmptyComposeRule()

    @Test fun phoneDisplayChoicesShapeTheLibrary() = exercise(MobileActivity::class.java, false)
    @Test fun tvDisplayChoicesShapeTheLibrary() = exercise(TvActivity::class.java, true)

    private fun exercise(activity: Class<out Activity>, tv: Boolean) {
        val entries = listOf(
            Channel(0, "News channel one", "News", ContentKind.LIVE),
            Channel(1, "News channel two", "News", ContentKind.LIVE),
            Channel(2, "Sport channel", "Sport", ContentKind.LIVE),
            Channel(3, "Synthetic film", "Films", ContentKind.MOVIE),
        ).map { PlaylistEntry(it, MediaAddress.parse("https://example.invalid/${it.id}")) }
        val saved = runBlocking { app.libraryStore.save(SourceSpec.file(), entries) }
        val sourceId = saved.sourceId!!
        val baseScale = instrumentation.targetContext.resources.configuration.fontScale
        ActivityScenario.launch<Activity>(Intent(instrumentation.targetContext, activity)).use { scenario ->
            // Defaults: Live as a list with logos.
            await("channel_0")
            compose.onNodeWithTag("catalogue_list").assertExists()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("artwork_0", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

            compose.openDestination("nav_settings", tv)
            await("library_list")
            choose("display_live_grid", tv); compose.waitUntil(5000) { display.choices.value.liveLayout == LiveLayout.GRID }
            choose("display_logos_hide", tv); compose.waitUntil(5000) { !display.choices.value.liveLogos }
            choose("display_start_movies", tv); compose.waitUntil(5000) { display.choices.value.startPage == StartPage.MOVIES }
            choose("display_accent_teal", tv); compose.waitUntil(5000) { display.choices.value.accent == AccentColour.TEAL }
            compose.onNodeWithTag("display_accent_teal").assertIsSelected()

            // Hide News on the Live tab from the picker.
            choose("display_hide_live", tv)
            await("category_picker")
            val news = compose.onNode(hasText("News") and hasAnyAncestor(hasTestTag("category_picker")))
            if (tv) remote(news) else news.performClick()
            compose.waitUntil(5000) { "News" in app.hiddenCategories.labels(sourceId).labels(ContentKind.LIVE) }
            if (tv) remote(compose.onNodeWithTag("category_picker_close")) else compose.onNodeWithTag("category_picker_close").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithTag("category_picker").fetchSemanticsNodes().isEmpty() }
            scrollTo("display_hide_live")
            compose.onNodeWithTag("display_hide_live").assertTextContains("1 hidden", substring = true)
            scrollTo("display_settings")
            captureSyntheticPreview(instrumentation, if (tv) "tv-display-settings-dark-en" else "phone-display-settings-dark-en")

            // Live is now a grid without logos, and News is gone from the list and the category chips.
            compose.openDestination("nav_live", tv)
            await("channel_2")
            compose.onNodeWithTag("catalogue_grid").assertExists()
            compose.onNodeWithTag("channel_0").assertDoesNotExist()
            compose.onNodeWithTag("channel_1").assertDoesNotExist()
            compose.onNodeWithTag("artwork_2", useUnmergedTree = true).assertDoesNotExist()
            compose.onAllNodes(hasText("News") and hasAnyAncestor(hasTestTag("category_list"))).assertCountEquals(0)
            captureSyntheticPreview(instrumentation, if (tv) "tv-live-grid-teal" else "phone-live-grid-teal")

            // A larger text size rebuilds the screen with a larger font scale.
            compose.openDestination("nav_settings", tv)
            await("library_list")
            choose("display_text_large", tv)
            compose.waitUntil(10_000) {
                var scale = 0f
                scenario.onActivity { scale = it.resources.configuration.fontScale }
                kotlin.math.abs(scale - baseScale * TextSize.LARGE.scale) < 0.01f
            }
            await("library_list")
            if (!tv) {
                // The phone screen handles rotation itself; the larger text and the new shape must both apply.
                scenario.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                try {
                    compose.waitUntil(10_000) {
                        var landscape = false
                        scenario.onActivity {
                            val config = it.resources.configuration
                            landscape = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
                                config.screenWidthDp > config.screenHeightDp && kotlin.math.abs(config.fontScale - baseScale * TextSize.LARGE.scale) < 0.01f
                        }
                        landscape
                    }
                } finally {
                    scenario.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
                }
            }
            diagnostics.phase(TestDiagnostics.Phase.BEFORE_SCENARIO_CLOSE)
        }
        diagnostics.phase(TestDiagnostics.Phase.AFTER_SCENARIO_CLOSE)
        // The next launch opens on Movies.
        ActivityScenario.launch<Activity>(Intent(instrumentation.targetContext, activity)).use {
            await("channel_3")
            compose.onNodeWithTag("nav_movies").assertIsSelected()
        }
    }

    private fun await(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun scrollTo(tag: String) {
        compose.onNodeWithTag("library_list").performScrollToNode(hasTestTag(tag))
        await(tag)
    }
    private fun choose(tag: String, tv: Boolean) {
        scrollTo(tag)
        if (tv) remote(compose.onNodeWithTag(tag)) else compose.onNodeWithTag(tag).assertIsDisplayed().performClick()
    }
    private fun remote(node: SemanticsNodeInteraction) {
        // A dialog that has just opened moves focus to its first row a frame later; ask again until focus stays here.
        compose.waitUntil(5000) {
            val focused = node.fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false }
            if (!focused) node.performSemanticsAction(SemanticsActions.RequestFocus)
            focused
        }
        node.performKeyInput { pressKey(Key.DirectionCenter) }
    }
}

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
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

/** An http:// playlist still works, but the forms and Settings say it is not encrypted. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class HttpNoticeTest {
    @get:Rule(order = 0) val diagnostics = TestDiagnostics()
    @get:Rule(order = 1) val locales = RestoreLocalesRule(diagnostics)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store get() = (instrumentation.targetContext.applicationContext as IptvApplication).libraryStore
    @get:Rule(order = 2) val appearance = object : ExternalResource() {
        private var original = true
        override fun before() { original = Appearance.isDark(instrumentation.targetContext); instrumentation.runOnMainSync { Appearance.setDark(instrumentation.targetContext, true) } }
        override fun after() { instrumentation.runOnMainSync { Appearance.setDark(instrumentation.targetContext, original) } }
    }
    @get:Rule(order = 3) val compose = createEmptyComposeRule()

    @Test fun phoneSaysWhenAPlaylistIsNotEncrypted() = exercise(MobileActivity::class.java, false)
    @Test fun tvSaysWhenAPlaylistIsNotEncrypted() = exercise(TvActivity::class.java, true)

    private fun exercise(activity: Class<out Activity>, tv: Boolean) {
        runBlocking {
            store.save(SourceSpec.url(MediaAddress.parse("http://example.invalid/list.m3u")!!),
                listOf(PlaylistEntry(Channel(0, "Notice fixture", null), MediaAddress.parse("http://example.invalid/clip"))))
        }
        ActivityScenario.launch<Activity>(Intent(instrumentation.targetContext, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use {
            compose.waitUntil(20_000) { compose.onAllNodesWithText("Notice fixture").fetchSemanticsNodes().isNotEmpty() }
            compose.openDestination("nav_settings", tv)
            await("library_list")
            compose.onNodeWithTag("library_list").performScrollToNode(hasTestTag("http_source_notice"))
            compose.onNodeWithTag("http_source_notice").assertIsDisplayed().assertTextContains("Not encrypted", substring = true)
            captureSyntheticPreview(instrumentation, if (tv) "tv-http-notice-dark-en" else "phone-http-notice-dark-en")

            // Typing a link shows the notice only while it starts with http://.
            click("add_url", tv)
            await("source_url")
            compose.onNodeWithTag("source_url").performTextInput("http://example.invalid/new.m3u")
            await("http_notice")
            compose.onNodeWithTag("http_notice").assertTextContains("http://", substring = true)
            compose.onNodeWithTag("source_url").performTextReplacement("https://example.invalid/new.m3u")
            compose.waitUntil(5000) { compose.onAllNodesWithTag("http_notice").fetchSemanticsNodes().isEmpty() }
            activate("url_cancel", tv)
            compose.waitUntil(5000) { compose.onAllNodesWithTag("source_url").fetchSemanticsNodes().isEmpty() }

            // So does a server address in the login form.
            click("add_login", tv)
            await("server_url")
            compose.onNodeWithTag("server_url").performTextInput("http://example.invalid:8080")
            await("http_notice")
            compose.onNodeWithTag("server_url").performTextReplacement("https://example.invalid")
            compose.waitUntil(5000) { compose.onAllNodesWithTag("http_notice").fetchSemanticsNodes().isEmpty() }
            activate("login_cancel", tv)
            compose.waitUntil(5000) { compose.onAllNodesWithTag("server_url").fetchSemanticsNodes().isEmpty() }
            diagnostics.phase(TestDiagnostics.Phase.BEFORE_SCENARIO_CLOSE)
        }
        diagnostics.phase(TestDiagnostics.Phase.AFTER_SCENARIO_CLOSE)
    }

    private fun await(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun click(tag: String, tv: Boolean) {
        compose.onNodeWithTag("library_list").performScrollToNode(hasTestTag(tag))
        activate(tag, tv)
    }
    private fun activate(tag: String, tv: Boolean) {
        if (tv) {
            // A dialog that just closed hands focus back to its opener a frame later; ask again until focus stays here.
            compose.waitUntil(5000) {
                val focused = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().singleOrNull()?.config?.getOrElse(SemanticsProperties.Focused) { false } == true
                if (!focused) compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.RequestFocus)
                focused
            }
            compose.onNodeWithTag(tag).assertIsDisplayed().performKeyInput { pressKey(Key.DirectionCenter) }
        } else if (tag.endsWith("_cancel")) {
            // A small phone's keyboard can cover a dialog's Cancel button; press it the way a screen reader does.
            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        } else compose.onNodeWithTag(tag).assertIsDisplayed().performClick()
    }
}

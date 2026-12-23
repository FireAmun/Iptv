package com.fireamun.iptv.prototype

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fireamun.iptv.core.data.*
import com.fireamun.iptv.core.designsystem.DisplayPreferences
import com.fireamun.iptv.core.designsystem.StartPage
import com.fireamun.iptv.core.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

/** The phone's first page: its cards, their numbers, and what was being watched. */
@RunWith(AndroidJUnit4::class)
class HomePageFlowTest {
    @get:Rule(order = 0) val diagnostics = TestDiagnostics()
    @get:Rule(order = 1) val locales = RestoreLocalesRule(diagnostics)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as IptvApplication
    private val display get() = DisplayPreferences.get(instrumentation.targetContext)
    @get:Rule(order = 2) val choices = object : ExternalResource() {
        override fun before() = display.reset()
        override fun after() = display.update { it.copy(startPage = StartPage.LIVE) }
    }
    @get:Rule(order = 3) val compose = createEmptyComposeRule()

    @Test fun phoneOpensOnHomeAndItsCardsLeadToEachPart() {
        assertEquals("Home is where a new install opens", StartPage.HOME, display.choices.value.startPage)
        val address = MediaAddress.parse("https://example.invalid/fixture")!!
        runBlocking {
            val saved = app.libraryStore.save(SourceSpec.file(), listOf(
                PlaylistEntry(Channel(0, "Channel one", "News", ContentKind.LIVE), address), PlaylistEntry(Channel(1, "Channel two", "News", ContentKind.LIVE), address),
                PlaylistEntry(Channel(2, "Quiet harbour", "Drama", ContentKind.MOVIE), address), PlaylistEntry(Channel(3, "Night train", "Stories", ContentKind.SERIES), null, 7, "SERIES:7")))
            val source = saved.sourceId!!
            val ids = saved.entries.map { it.channel.id }
            app.libraryStore.save(ProgressTarget(source, ids[2], ContentKind.MOVIE), WatchProgress(52 * 60_000L, 90 * 60_000L, false, 100))
            app.libraryStore.save(ProgressTarget(source, ids[3], ContentKind.EPISODE, "EPISODE:31"), WatchProgress(15 * 60_000L, 45 * 60_000L, false, 200),
                EpisodeSnapshot("EPISODE:31", "The bridge", 1, 4, address))
            app.libraryStore.activate(source)
        }
        ActivityScenario.launch<MobileActivity>(Intent(instrumentation.targetContext, MobileActivity::class.java)).use {
            await("home_page")
            assertTrue(compose.onNodeWithTag("nav_home").fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false })
            compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("home_live") and hasText("2 channels")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("home_movies").assertTextContains("1 film")
            compose.onNodeWithTag("home_series").assertTextContains("1 show")
            compose.onNodeWithTag("home_favourites").assertTextContains("0 saved")
            await("home_continue")
            // The episode was watched last, so it comes first, under its series' name.
            val row = compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("home_continue")))
            row.assertCountEquals(2)
            row[0].assertTextContains("Night train").assertTextContains("Season 1 · Episode 4")
            row[1].assertTextContains("Quiet harbour").assertTextContains("38 min left")
            captureSyntheticPreview(instrumentation, "phone-homepage-dark-en")

            for (part in listOf("live", "movies", "series", "favourites")) {
                compose.onNodeWithTag("home_$part").performClick()
                compose.waitUntil(5_000) { compose.onNodeWithTag("nav_$part").fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false } }
                compose.openDestination("nav_home", false)
                await("home_page")
            }
            await("home_continue")
            compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("home_continue")))[1].performClick()
            await("resume_dialog")
            compose.onNodeWithTag("resume_cancel").performClick()

            compose.openDestination("nav_settings", false)
        }
        instrumentation.runOnMainSync {
            if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.targetContext.getSystemService(android.app.LocaleManager::class.java).applicationLocales = android.os.LocaleList.forLanguageTags("ar")
            else androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("ar"))
        }
        ActivityScenario.launch<MobileActivity>(Intent(instrumentation.targetContext, MobileActivity::class.java)).use {
            await("home_page"); await("home_continue")
            compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("home_live") and hasText("قناتان")).fetchSemanticsNodes().isNotEmpty() }
            captureSyntheticPreview(instrumentation, "phone-homepage-dark-ar")
        }
    }

    @Test fun savedStartPagesSurviveHomeBecomingTheFirstPage() {
        val stored = instrumentation.targetContext.getSharedPreferences("display_choices", Context.MODE_PRIVATE)
        fun open(before: String?): StartPage {
            stored.edit().clear().apply { if (before != null) putString("start_page", before) }.commit()
            return DisplayPreferences::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(instrumentation.targetContext).choices.value.startPage
        }
        try {
            assertEquals(StartPage.HOME, open(null))
            assertEquals("Live TV was saved with every other choice", StartPage.HOME, open("LIVE"))
            assertEquals(StartPage.MOVIES, open("MOVIES"))
        } finally { display.reset() }
    }

    private fun await(tag: String) = compose.waitUntil(15_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
}

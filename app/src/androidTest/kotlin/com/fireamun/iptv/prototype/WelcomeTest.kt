package com.fireamun.iptv.prototype

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.View
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WelcomeTest {
    @get:Rule(order = 0) val diagnostics = TestDiagnostics()
    @get:Rule(order = 1) val locales = RestoreLocalesRule(diagnostics)
    @get:Rule(order = 2) val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun mobileLanguageSelectionUpdatesDirectionAndSurvivesRecreation() {
        exerciseLanguageSwitch(MobileActivity::class.java, "مكتبتك على شاشتك", tv = false)
    }

    @Test fun tvRemoteCanSwitchLanguageAndKeepItAfterRecreation() {
        exerciseLanguageSwitch(TvActivity::class.java, "مكتبتك على الشاشة الكبيرة", tv = true)
    }

    @OptIn(ExperimentalTestApi::class)
    private fun exerciseLanguageSwitch(activity: Class<out Activity>, arabicTitle: String, tv: Boolean) {
        val intent = Intent(instrumentation.targetContext, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<Activity>(intent).use { scenario ->
            try {
                if (!tv) reveal(hasTestTag("language_switch"))
                compose.waitUntil(timeoutMillis = 10_000) {
                    compose.onAllNodesWithTag("language_switch").fetchSemanticsNodes().isNotEmpty()
                }
                val switch = compose.onNodeWithTag("language_switch")
                // The switch shows the language the app is in, not the one a press leads to.
                switch.assert(switchShows("English"))
                compose.onNodeWithTag("app_brand").assertTextEquals("Amar Iptv")
                assertEquals("Amar Iptv", instrumentation.targetContext.applicationInfo.loadLabel(instrumentation.targetContext.packageManager).toString())
                val english = resumedActivity()
                if (tv) {
                    compose.waitUntil(timeoutMillis = 5000) {
                        compose.onAllNodesWithTag("language_switch").fetchSemanticsNodes().any { it.config.getOrElse(SemanticsProperties.Focused) { false } }
                    }
                    switch.assertIsFocused().performKeyInput {
                        keyDown(Key.DirectionCenter)
                        keyUp(Key.DirectionCenter)
                    }
                } else {
                    // A finger on the side already chosen changes nothing; the other side switches.
                    compose.onNodeWithTag("language_en", useUnmergedTree = true).performClick()
                    compose.waitForIdle()
                    switch.assert(switchShows("English"))
                    compose.onNodeWithTag("language_ar", useUnmergedTree = true).performClick()
                }
                awaitRelaunch(english)
                if (!tv) reveal(hasText(arabicTitle))
                compose.waitUntil(timeoutMillis = 10_000) {
                    compose.onAllNodesWithText(arabicTitle).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText(arabicTitle).assertIsDisplayed()
                scenario.onActivity {
                    assertEquals(View.LAYOUT_DIRECTION_RTL, it.resources.configuration.layoutDirection)
                }
                scenario.recreate()
                if (!tv) reveal(hasText(arabicTitle))
                compose.onNodeWithTag("app_brand").assertTextEquals("Amar Iptv")
                compose.onNodeWithText(arabicTitle).assertIsDisplayed()
                if (!tv) reveal(hasTestTag("language_switch"))
                compose.onNodeWithTag("language_switch").assert(switchShows("العربية"))
                if (tv) compose.onNodeWithTag("language_switch").assertIsFocused()
                val arabic = resumedActivity()
                if (tv) {
                    compose.onNodeWithTag("language_switch").performKeyInput {
                        keyDown(Key.DirectionCenter)
                        keyUp(Key.DirectionCenter)
                    }
                } else {
                    compose.onNodeWithTag("language_switch").press()
                }
                awaitRelaunch(arabic)
                if (!tv) reveal(hasTestTag("language_switch"))
                compose.waitUntil(timeoutMillis = 10_000) {
                    compose.onAllNodes(hasTestTag("language_switch") and switchShows("English")).fetchSemanticsNodes().isNotEmpty()
                }
                scenario.onActivity {
                    assertEquals(View.LAYOUT_DIRECTION_LTR, it.resources.configuration.layoutDirection)
                }
                scenario.recreate()
                if (!tv) reveal(hasTestTag("language_switch"))
                compose.onNodeWithTag("language_switch").assert(switchShows("English"))
            } finally {
                diagnostics.phase(TestDiagnostics.Phase.BEFORE_SCENARIO_CLOSE)
            }
        }
        diagnostics.phase(TestDiagnostics.Phase.AFTER_SCENARIO_CLOSE)
    }

    private fun resumedActivity(): Activity {
        var activity: Activity? = null
        instrumentation.runOnMainSync { activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).singleOrNull() }
        return checkNotNull(activity) { "No single resumed activity" }
    }

    /**
     * A language change relaunches the activity. A Compose wait that starts before the old window goes away can post
     * its frame callback on a view that is then detached and never runs it, so wait for the new activity first,
     * without Compose.
     */
    private fun awaitRelaunch(previous: Activity) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            var resumed: Activity? = null
            instrumentation.runOnMainSync { resumed = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).singleOrNull() }
            if (resumed != null && resumed !== previous) return
            Thread.sleep(50)
        }
        throw AssertionError("The activity was not relaunched after the language change")
    }

    private fun reveal(matcher: SemanticsMatcher) {
        compose.waitUntil(10000) { compose.onAllNodesWithTag("library_list").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("library_list").performScrollToNode(matcher)
    }

}

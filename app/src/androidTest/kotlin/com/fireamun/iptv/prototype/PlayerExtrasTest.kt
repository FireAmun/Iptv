package com.fireamun.iptv.prototype

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.SourceSpec
import com.fireamun.iptv.core.data.XtreamConnection
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.playback.PhoneControls
import com.fireamun.iptv.core.playback.PlayerPreferences
import com.fireamun.iptv.core.playback.SleepTimer
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

/** Next-episode autoplay (Play now, the countdown and Cancel) and the sleep timer, with owned loopback media. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class PlayerExtrasTest {
    @get:Rule(order = 0) val diagnostics = TestDiagnostics()
    @get:Rule(order = 1) val locales = RestoreLocalesRule(diagnostics)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as IptvApplication
    @get:Rule(order = 2) val choices = object : ExternalResource() {
        override fun before() { PlayerPreferences.get(instrumentation.targetContext).reset(); instrumentation.runOnMainSync { SleepTimer.instance.cancel() } }
        override fun after() { PlayerPreferences.get(instrumentation.targetContext).reset(); instrumentation.runOnMainSync { SleepTimer.instance.cancel() } }
    }
    @get:Rule(order = 3) val compose = createEmptyComposeRule()

    @Test fun phoneNextEpisodeAndSleepTimer() = exercise(MobileActivity::class.java, false)
    @Test fun tvNextEpisodeAndSleepTimer() = exercise(TvActivity::class.java, true)

    @Test fun phoneControlsLeaveAndComeBackTogether() {
        PhoneControls.timeoutOverrideMs = 1_500
        try {
            episode(MobileActivity::class.java, false) { scenario ->
                val together = listOf("player_audio", "player_sleep", "playback_status")
                fun awaitControls(shown: Boolean) = compose.waitUntil(15_000) {
                    together.all { compose.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() == shown } && controllerShown(scenario) == shown
                }
                awaitControls(false)
                captureSyntheticPreview(instrumentation, "phone-player-controls-gone")
                compose.onNodeWithTag("player_surface").performClick()
                awaitControls(true)
                compose.onNodeWithTag("player_audio").assertContentDescriptionEquals("Audio")
                captureSyntheticPreview(instrumentation, "phone-player-controls-shown")
                awaitControls(false)
                // Paused, they stay for as long as it takes to choose something.
                read(scenario) { it.pause() }
                awaitControls(true)
                Thread.sleep(2_500)
                awaitControls(true)
            }
        } finally { PhoneControls.timeoutOverrideMs = 0 }
    }

    private fun controllerShown(scenario: ActivityScenario<Activity>): Boolean {
        var shown = false
        scenario.onActivity { shown = playerView(it.window.decorView)?.isControllerFullyVisible == true }
        return shown
    }

    private fun exercise(activity: Class<out Activity>, tv: Boolean) = episode(activity, tv) { scenario ->
        // Play now starts the next episode at once.
        finish(scenario)
        await("up_next")
        compose.onNodeWithTag("up_next_title").assertTextEquals("Episode two")
        captureSyntheticPreview(instrumentation, if (tv) "tv-up-next" else "phone-up-next")
        activate("up_next_play", tv)
        awaitTitle("Episode two")
        awaitPlaying(scenario)

        // Left alone, the countdown starts the next one by itself.
        finish(scenario)
        await("up_next")
        compose.onNodeWithTag("up_next_title").assertTextEquals("Episode three")
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("up_next").fetchSemanticsNodes().isEmpty() }
        awaitTitle("Episode three")
        awaitPlaying(scenario)

        // Cancel stays on the finished episode.
        finish(scenario)
        await("up_next")
        activate("up_next_cancel", tv)
        compose.waitUntil(5000) { compose.onAllNodesWithTag("up_next").fetchSemanticsNodes().isEmpty() }
        Thread.sleep(11_000)
        compose.onAllNodesWithText("Episode four").assertCountEquals(0)
        compose.onNodeWithTag("player_surface").assertExists()

        // The sleep timer: pick a time, see it on the button, turn it off.
        activate("player_sleep", tv)
        await("player_sleep_dialog")
        compose.onNodeWithTag("sleep_off").assertIsSelected()
        captureSyntheticPreview(instrumentation, if (tv) "tv-sleep-timer" else "phone-sleep-timer")
        activate("sleep_30", tv)
        compose.waitUntil(5000) { SleepTimer.instance.minutesLeft() == 30 }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("player_sleep_dialog").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("player_sleep").assertTextContains("30", substring = true)
        activate("player_sleep", tv)
        await("sleep_running")
        activate("sleep_off", tv)
        compose.waitUntil(5000) { SleepTimer.instance.endsAt.value == null }

        // When the time runs out playback closes, and the library is shown again.
        instrumentation.runOnMainSync { SleepTimer.instance.startMillis(1500) }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("player_surface").fetchSemanticsNodes().isEmpty() }
        await("nav_series")
        assertNull(SleepTimer.instance.endsAt.value)
    }

    /** Opens the first of four synthetic episodes and hands over once it plays. */
    private fun episode(activity: Class<out Activity>, tv: Boolean, block: (ActivityScenario<Activity>) -> Unit) {
        val clip = instrumentation.context.assets.open("synthetic-test.mp4").use { it.readBytes() }
        MockWebServer().use { server ->
            server.dispatcher = seriesDispatcher(clip)
            server.start()
            val seriesId = runBlocking {
                val source = SourceSpec.xtream("Extras fixture", XtreamConnection.create(server.url("/").toString(), "fixture", "fixture")!!)
                val saved = app.libraryStore.save(source, listOf(PlaylistEntry(Channel(0, "Synthetic show", "Stories", ContentKind.SERIES), null, 40, "SERIES:40")))
                app.libraryStore.activate(saved.sourceId!!)
                saved.entries.single().channel.id
            }
            ActivityScenario.launch<Activity>(Intent(instrumentation.targetContext, activity)).use { scenario ->
                compose.openDestination("nav_series", tv)
                activate("channel_$seriesId", tv)
                activate("detail_play", tv)
                // The opened series lists its episodes in order; ids are their positions.
                compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("channel_0") and hasText("Episode one", substring = true)).fetchSemanticsNodes().isNotEmpty() }
                activate("channel_0", tv)
                awaitPlaying(scenario)
                block(scenario)
                diagnostics.phase(TestDiagnostics.Phase.BEFORE_SCENARIO_CLOSE)
            }
            diagnostics.phase(TestDiagnostics.Phase.AFTER_SCENARIO_CLOSE)
        }
    }

    private fun seriesDispatcher(bytes: ByteArray) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.url.encodedPath == "/player_api.php") {
                val episodes = listOf("one", "two", "three", "four").mapIndexed { index, name ->
                    """{"id":${41 + index},"title":"Episode $name","episode_num":${index + 1},"container_extension":"mp4"}"""
                }
                return MockResponse(body = """{"episodes":{"1":[${episodes.joinToString(",")}]}}""")
            }
            if (!request.url.encodedPath.endsWith(".mp4")) return MockResponse(code = 404)
            val range = request.headers["Range"]?.let { Regex("bytes=(\\d+)-(\\d*)").matchEntire(it) }
            val start = range?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val end = range?.groupValues?.get(2)?.toIntOrNull()?.coerceAtMost(bytes.lastIndex) ?: bytes.lastIndex
            return MockResponse.Builder().code(if (range == null) 200 else 206).addHeader("Content-Type", "video/mp4").addHeader("Accept-Ranges", "bytes")
                .apply { if (range != null) addHeader("Content-Range", "bytes $start-$end/${bytes.size}") }
                .body(Buffer().write(bytes, start, end - start + 1)).build()
        }
    }

    /** Jumps close to the end of the 30-second clip so the episode finishes. */
    private fun finish(scenario: ActivityScenario<Activity>) {
        read(scenario) { it.seekTo(28_500); it.play() }
        compose.waitUntil(15_000) { runCatching { read(scenario) { it.playbackState == Player.STATE_ENDED } }.getOrDefault(false) }
    }
    private fun awaitPlaying(scenario: ActivityScenario<Activity>) = compose.waitUntil(15_000) {
        runCatching { read(scenario) { it.playbackState == Player.STATE_READY && it.contentPosition < 20_000 } }.getOrDefault(false)
    }
    /** The player shows [title] once the Up next card (which names it too) has gone. */
    private fun awaitTitle(title: String) = compose.waitUntil(15_000) {
        compose.onAllNodesWithTag("up_next").fetchSemanticsNodes().isEmpty() && compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
    }
    private fun <T> read(scenario: ActivityScenario<Activity>, block: (Player) -> T): T {
        var result: Result<T>? = null
        scenario.onActivity { result = runCatching { block(playerView(it.window.decorView)?.player ?: error("Player is not attached")) } }
        return result!!.getOrThrow()
    }
    private fun playerView(view: View): PlayerView? = when (view) {
        is PlayerView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { playerView(view.getChildAt(it)) }
        else -> null
    }
    private fun await(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun activate(tag: String, tv: Boolean) {
        await(tag)
        val node = compose.onNodeWithTag(tag)
        if (!tv) {
            // The player's buttons sit in a row that scrolls sideways on a narrow phone.
            if (tag.startsWith("player_")) node.performScrollTo()
            node.performClick()
            return
        }
        // A dialog or card that has just opened may move focus a frame later; ask again until focus stays here.
        compose.waitUntil(5000) {
            val focused = node.fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false }
            if (!focused) node.performSemanticsAction(SemanticsActions.RequestFocus)
            focused
        }
        node.performKeyInput { pressKey(Key.DirectionCenter) }
    }
}

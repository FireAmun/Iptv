package com.fireamun.iptv.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.awt.ComposeWindow
import com.fireamun.iptv.core.remote.PairOutcome
import com.fireamun.iptv.core.remote.RemoteClient
import com.fireamun.iptv.core.remote.RemoteKey
import com.fireamun.iptv.core.remote.SentSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.KeyboardFocusManager
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

/**
 * The phone remote in a real window, where dialogs are windows of their own and OK reaches the selected control through
 * Windows' keyboard focus. A fake phone sends a playlist, moves to Add in the question and presses it, then selects a
 * channel, plays it and goes back. Opt-in (-Ddesktop.window=true): it needs a visible desktop and takes the keyboard.
 */
class PhoneRemoteWindowTest {
    @get:Rule val temporary = TemporaryFolder()

    /** As main() does. */
    @Before fun menusAreWindows() { System.setProperty("compose.layers.type", "WINDOW") }

    private fun waitFor(what: String, timeoutMs: Long = 10_000, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!check()) { if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for $what"); Thread.sleep(50) }
    }

    @Test fun aPhoneAddsAPlaylistAndPlaysAChannel() {
        assumeTrue("Set -Ddesktop.window=true to open a real window", System.getProperty("desktop.window") == "true")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val remote = DesktopRemoteHost(File(temporary.root, "remote"), TestProtector, preferredPort = 0, computerName = { "Test PC" }, localAddress = { "127.0.0.1" })
        val playing = AtomicReference<String?>(null)
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait {
            window = ComposeWindow().apply {
                title = "Amar Iptv remote check"
                setSize(1100, 760)
                setLocation(60, 60)
                setContent {
                    MaterialTheme { DesktopApp(settings = DesktopSettings(file = null), saved = SavedPlaylists(File(temporary.root, "library"), TestProtector), openFile = { null },
                        remote = remote, player = { entry, _, _, _ ->
                            DisposableEffect(entry) { playing.set(entry.channel.title); onDispose { playing.set(null) } }
                            Text("Now playing ${entry.channel.title}")
                        }) }
                }
                isVisible = true
            }
        }
        try {
            SwingUtilities.invokeAndWait { window.toFront(); window.requestFocus() }
            waitFor("the window to take the keyboard") { KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow === window }
            waitFor("the library to take the phone's keys") { remote.startPairing() }
            val phone = RemoteClient(timeoutMs = 5_000, approvalMs = 20_000)
            val link = remote.state.value.server.offer!!.link
            val approval = scope.async { withTimeout(10_000) { remote.state.first { it.server.pending != null } }; remote.approve() }
            val tv = (runBlocking { phone.pair(link, "Window phone") } as PairOutcome.Paired).tv
            runBlocking { approval.await() }
            remote.stopPairing()
            val session = runBlocking { phone.connect(tv, scope) }

            MockWebServer().use { web ->
                web.enqueue(MockResponse(body = "#EXTM3U\n#EXTINF:-1 group-title=\"Sent\",Sent One\nhttps://example.invalid/one\n#EXTINF:-1 group-title=\"Sent\",Sent Two\nhttps://example.invalid/two\n"))
                web.start()
                val added = scope.async { session.sendSource(SentSource.Playlist(web.url("/list.m3u").toString())) }
                // The question is a window of its own and has the keyboard, on Don't add.
                waitFor("the question to take the keyboard") { KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow.let { it != null && it !== window } }
                Thread.sleep(500)
                assertNull(runBlocking { session.press(RemoteKey.RIGHT) })
                assertNull(runBlocking { session.press(RemoteKey.OK) })
                assertNull("Add was pressed", runBlocking { withTimeout(10_000) { added.await() } })
                waitFor("the playlist to be fetched") { web.requestCount == 1 }
                Thread.sleep(1_000)
            }
            waitFor("the main window to have the keyboard again") { KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow === window }
            Thread.sleep(1_000)
            // Down selects the first control below the top (All categories), then the first channel; OK plays it.
            repeat(2) { assertNull(runBlocking { session.press(RemoteKey.DOWN) }); Thread.sleep(200) }
            assertNull(runBlocking { session.press(RemoteKey.OK) })
            waitFor("the channel to play") { playing.get() != null }
            assertTrue(playing.get()!!.startsWith("Sent "))
            assertNull(runBlocking { session.press(RemoteKey.BACK) })
            waitFor("the player to close") { playing.get() == null }
            session.close()
        } finally {
            SwingUtilities.invokeAndWait { window.dispose() }
            remote.close()
            scope.cancel()
        }
    }
}

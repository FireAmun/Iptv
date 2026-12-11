package com.fireamun.iptv.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import com.fireamun.iptv.core.remote.PairOutcome
import com.fireamun.iptv.core.remote.RemoteActions
import com.fireamun.iptv.core.remote.RemoteClient
import com.fireamun.iptv.core.remote.RemoteKey
import com.fireamun.iptv.core.remote.RemoteRefusal
import com.fireamun.iptv.core.remote.SavedTv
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** The phone remote with this PC in the TV's place; a fake phone (the Android app's own client) talks to it over loopback. */
@OptIn(ExperimentalTestApi::class)
class PhoneRemoteTest {
    @get:Rule val temporary = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val phone = RemoteClient(timeoutMs = 5_000, approvalMs = 20_000)
    private val hosts = mutableListOf<DesktopRemoteHost>()
    private val inFront = RemoteKeys.inFront
    private val press = RemoteKeys.press
    private val activeWindow = RemoteKeys.activeWindow

    /** Compose's UI tests have no window of their own; a real one left by another test must not count. */
    @org.junit.Before fun noWindows() { RemoteKeys.activeWindow = { null } }

    private fun host(folder: File = temporary.root, protector: SecretProtector = TestProtector, port: Int = 0) =
        DesktopRemoteHost(folder, protector, preferredPort = port, computerName = { "Test PC" }, localAddress = { "127.0.0.1" }).also { hosts += it }

    @After fun tearDown() {
        hosts.forEach { it.close() }
        scope.cancel()
        RemoteKeys.inFront = inFront
        RemoteKeys.press = press
        RemoteKeys.activeWindow = activeWindow
    }

    private class Recorder : RemoteActions {
        val keys = CopyOnWriteArrayList<RemoteKey>()
        override suspend fun perform(key: RemoteKey): RemoteRefusal? { keys += key; return null }
    }

    /** Pairs through the host directly, approving when the phone asks. */
    private fun pair(host: DesktopRemoteHost, name: String = "Test phone"): SavedTv = runBlocking {
        assertTrue(host.startPairing())
        val link = host.state.value.server.offer!!.link
        val approval = scope.async { withTimeout(10_000) { host.state.first { it.server.pending != null } }; host.approve() }
        val outcome = phone.pair(link, name)
        approval.await()
        (outcome as PairOutcome.Paired).tv
    }

    @Test fun aPairedPhoneIsKeptSealedAndCanBeRemoved() = runBlocking {
        assumeTrue("DPAPI is Windows only", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        // Both runs listen on the same port, as the app does on its usual one.
        val port = java.net.ServerSocket(0).use { it.localPort }
        val first = host(protector = Dpapi, port = port)
        val recorder = Recorder()
        assertFalse("Nothing pairs before the library shows", first.startPairing())
        first.attach(recorder)
        val tv = pair(first)
        assertEquals("Test PC", tv.tvName)
        // A phone's pairing reaches the screen through the server's state, a moment after the phone hears.
        assertEquals(listOf("Test phone"), withTimeout(10_000) { first.state.first { it.server.phones.isNotEmpty() } }.server.phones.map { it.name })
        val stored = File(temporary.root, "remote.properties").readText()
        assertFalse("The key is sealed, never written out", stored.contains("PRIVATE KEY") || stored.contains("BEGIN"))
        assertFalse("Only a hash of the phone's secret is kept", stored.contains(tv.secret))
        first.close()

        // The next start opens the same sealed identity, so the phone reconnects without pairing again.
        val second = host(protector = Dpapi, port = port)
        assertEquals(listOf("Test phone"), second.state.value.server.phones.map { it.name })
        second.attach(recorder)
        val session = phone.connect(tv, scope)
        assertNull(session.press(RemoteKey.DOWN))
        assertEquals(listOf(RemoteKey.DOWN), recorder.keys)
        withTimeout(5_000) { second.state.first { it.server.connected.isNotEmpty() } }
        session.close()

        second.revoke(second.state.value.server.phones.single().id)
        assertTrue(second.state.value.server.phones.isEmpty())
        assertTrue("Removed phones are gone after a restart too", File(temporary.root, "remote.properties").readText().contains("phones=0"))
        // With no phone left the PC stops listening, so the removed phone cannot even connect.
        assertFalse(second.state.value.server.listening)
        val refused = runCatching { phone.connect(tv, scope).use { it.press(RemoteKey.UP) } }
        assertTrue("A removed phone cannot connect: $refused", refused.isFailure)
    }

    @Test fun turnedOffItListensForNothing() {
        val off = host()
        off.attach(Recorder())
        off.setEnabled(false)
        assertFalse(off.startPairing())
        assertFalse(off.state.value.server.listening)
        assertFalse("The choice is kept", host().state.value.enabled)
    }

    /**
     * The whole window with a phone paired through Settings: its arrows select, Back leaves Search, typing goes into the
     * search box, OK presses, and a playlist it sends is added only after Add.
     */
    @Test fun aPhoneMovesTypesAndSendsPlaylists() = runDesktopComposeUiTest(width = 1100, height = 800) {
        val remote = host(File(temporary.root, "remote"))
        RemoteKeys.inFront = { true }
        val presses = AtomicInteger()
        RemoteKeys.press = { presses.incrementAndGet(); true }
        val file = File(temporary.root, "list.m3u").apply { writeText(playlist) }
        setContent {
            MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { SavedPlaylists(File(temporary.root, "library"), TestProtector) },
                openFile = { file.path }, remote = remote, player = { _, _, _, _ -> }) }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }

        // Pairing in Settings: the code shows, the phone asks, and Allow lets it in.
        onNodeWithTag("nav_settings").performClick(); waitForIdle()
        onNodeWithTag("remote_no_phones").assertExists()
        onNodeWithTag("remote_pair").performScrollTo().performClick(); waitForIdle()
        onNodeWithTag("remote_qr").assertExists()
        onNodeWithTag("remote_pair_address").assertTextEquals("127.0.0.1:${remote.state.value.server.port}")
        val link = remote.state.value.server.offer!!.link
        val pairing = scope.async { phone.pair(link, "Test phone") }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("remote_pair_ask").fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        onNodeWithTag("remote_deny").assertIsFocused()
        onNodeWithTag("remote_allow").performClick()
        val tv = (runBlocking { pairing.await() } as PairOutcome.Paired).tv
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("remote_pair_done").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("remote_pair_close").performClick(); waitForIdle()
        onNodeWithTag("remote_phone").assertExists()
        val session = runBlocking { phone.connect(tv, scope) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("remote_phone_connected").fetchSemanticsNodes().isNotEmpty() }

        // Arrows select something on the page, and OK presses it.
        onNodeWithTag("nav_live").performClick(); waitForIdle()
        assertNull(runBlocking { session.press(RemoteKey.DOWN) }); waitForIdle()
        assertEquals(1, onAllNodes(isFocused()).fetchSemanticsNodes().size)
        assertNull(runBlocking { session.press(RemoteKey.OK) })
        assertEquals(1, presses.get())
        assertEquals("Nothing plays yet", RemoteRefusal.NO_PLAYBACK, runBlocking { session.press(RemoteKey.PLAY_PAUSE) })

        // Typing goes into the search box that has the keyboard; Back leaves Search.
        assertEquals(RemoteRefusal.NO_FIELD, runBlocking { session.type(0, "x") })
        onNodeWithTag("nav_search").performClick(); waitForIdle()
        assertNull(runBlocking { session.type(0, "Sporx") }); waitForIdle()
        assertNull(runBlocking { session.type(1, "t") }); waitForIdle()
        onNodeWithTag("search").assertTextContains("Sport")
        waitUntil(timeoutMillis = 5_000) { titles() == listOf("Sport Live") }
        assertNull(runBlocking { session.press(RemoteKey.BACK) }); waitForIdle()
        onAllNodesWithTag("search").assertCountEquals(0)

        MockWebServer().use { web ->
            web.enqueue(MockResponse(body = "#EXTM3U\n#EXTINF:-1 group-title=\"Sent\",Sent One\nhttps://example.invalid/sent\n"))
            web.start()
            val link = web.url("/list.m3u").toString()
            // Don't add has the keyboard first; choosing it tells the phone.
            val declined = scope.async { session.sendSource(SentSource.Playlist(link)) }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("remote_source_request").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("remote_source_detail").assertTextEquals("M3U playlist from ${web.url("/").host}")
            onNodeWithTag("http_notice").assertExists()
            waitForIdle()
            onNodeWithTag("remote_source_deny").assertIsFocused()
            onNodeWithTag("remote_source_deny").performClick()
            assertEquals(RemoteRefusal.DENIED, runBlocking { declined.await() })
            assertEquals("Nothing was fetched", 0, web.requestCount)

            val added = scope.async { session.sendSource(SentSource.Playlist(link)) }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("remote_source_allow").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("remote_source_allow").performClick()
            assertNull(runBlocking { added.await() })
            waitUntil(timeoutMillis = 10_000) { titles() == listOf("Sent One") }
        }
        assertEquals("A link the PC cannot use is refused", RemoteRefusal.BAD_SOURCE, runBlocking { session.sendSource(SentSource.Playlist("ftp://example.invalid/list")) })
        session.close()
    }

    /** In the player a phone's keys are the keyboard's: arrows seek and change the volume, OK pauses, Back leaves. */
    @Test fun inThePlayerAPhoneSeeksPausesChangesChannelAndGoesBack() = runDesktopComposeUiTest(width = 1100, height = 720) {
        RemoteKeys.inFront = { true }
        val shortcuts = PlayerShortcuts()
        val commands = CopyOnWriteArrayList<PlayerCommand>()
        val file = File(temporary.root, "list.m3u").apply { writeText(playlist) }
        setContent {
            MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { SavedPlaylists(File(temporary.root, "library"), TestProtector) },
                openFile = { file.path }, shortcuts = shortcuts, player = { entry, modifier, _, _ ->
                    DisposableEffect(Unit) { onDispose(shortcuts.attach { commands += it; true }) }
                    Text("Now playing ${entry.channel.title}", modifier.testTag("player"))
                }) }
        }
        fun key(key: RemoteKey) = runBlocking { RemoteKeys.perform(key) }.also { waitForIdle() }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("channel").fetchSemanticsNodes().size == 3 }
        assertEquals(RemoteRefusal.NO_PLAYBACK, key(RemoteKey.PLAY_PAUSE))
        assertEquals(RemoteRefusal.NO_PLAYBACK, key(RemoteKey.CHANNEL_UP))
        val order = titles()
        onAllNodesWithTag("channel").filterToOne(hasText(order[0])).performClick(); waitForIdle()
        onNodeWithTag("player").assertTextEquals("Now playing ${order[0]}")

        for (each in listOf(RemoteKey.RIGHT, RemoteKey.LEFT, RemoteKey.UP, RemoteKey.DOWN, RemoteKey.OK, RemoteKey.PLAY_PAUSE)) assertNull(key(each))
        assertEquals(listOf(PlayerCommand.FORWARD, PlayerCommand.BACK, PlayerCommand.LOUDER, PlayerCommand.QUIETER, PlayerCommand.PLAY_PAUSE, PlayerCommand.PLAY_PAUSE), commands)
        assertNull(key(RemoteKey.CHANNEL_UP))
        onNodeWithTag("player").assertTextEquals("Now playing ${order[1]}")
        assertNull(key(RemoteKey.CHANNEL_DOWN))
        onNodeWithTag("player").assertTextEquals("Now playing ${order[0]}")
        assertEquals("There is no channel before the first", RemoteRefusal.NO_PLAYBACK, key(RemoteKey.CHANNEL_DOWN))
        assertNull(key(RemoteKey.BACK))
        onAllNodesWithTag("player").assertCountEquals(0)

        // A dialog on top takes the keys; its Back closes it.
        onNodeWithTag("nav_settings").performClick(); waitForIdle()
        onNodeWithTag("about_terms").performScrollTo().performClick(); waitForIdle()
        onAllNodesWithTag("legal_text").assertCountEquals(1)
        assertNull(key(RemoteKey.DOWN))
        assertNull(key(RemoteKey.BACK))
        onAllNodesWithTag("legal_text").assertCountEquals(0)
    }

    @Test fun keysNeverGoToAnAppBehindAnother() = runBlocking {
        RemoteKeys.inFront = { false }
        assertEquals(RemoteRefusal.NOT_FOCUSED, RemoteKeys.perform(RemoteKey.DOWN))
        assertEquals(RemoteRefusal.NO_PLAYBACK, RemoteKeys.perform(RemoteKey.PLAY_PAUSE))
    }

    @Test fun onlyTheSiteOfASentPlaylistIsShown() {
        assertEquals("provider.example", usableSourceHost(SentSource.Playlist("https://user:pass@provider.example:8080/get.php?username=a&password=b")))
        assertEquals("provider.example", usableSourceHost(SentSource.ServerLogin("Home", "http://provider.example:8080", "amar", "secret")))
        assertNull(usableSourceHost(SentSource.Playlist("not a link")))
    }

    private fun ComposeUiTest.titles() = onAllNodesWithTag("channel").fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].first().text }

    private val playlist = """
        #EXTM3U
        #EXTINF:-1 group-title="News",News One
        https://example.invalid/news-one
        #EXTINF:-1 group-title="Sport",Sport Live
        https://example.invalid/sport
        #EXTINF:-1 group-title="News",World News
        https://example.invalid/world
    """.trimIndent() + "\n"
}

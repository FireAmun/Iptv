package com.fireamun.iptv.releasecheck

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.fireamun.iptv.core.remote.PairOutcome
import com.fireamun.iptv.core.remote.REMOTE_DEFAULT_PORT
import com.fireamun.iptv.core.remote.RemoteClient
import com.fireamun.iptv.core.remote.RemoteKey
import com.fireamun.iptv.core.remote.RemoteRefusal
import java.util.concurrent.atomic.AtomicInteger
import java.util.regex.Pattern
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val APP = "com.fireamun.amariptv"

/**
 * One journey through the parts R8 could break: the bundled Terms, a server account read from JSON, the encrypted
 * database after a cold start, the player, and on TV a phone pairing over TLS. Only for a disposable emulator: it
 * starts from a fresh install.
 */
@RunWith(AndroidJUnit4::class)
class ShrunkReleaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.context
    private val television = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    @Test fun signsInPlaysAndKeepsTheLibraryAfterAColdStart() {
        val installed = context.packageManager.getApplicationInfo(APP, 0)
        assertFalse("This must be the release build", installed.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        val downloads = AtomicInteger()
        MockWebServer().use { server ->
            server.dispatcher = provider(downloads)
            server.start()

            launch()
            // The agreement comes from the app's bundled legal texts.
            tap("I agree to the Terms of Use and have read the Privacy Policy")
            tap("Agree and continue")

            tapTag("add_url")
            val field = find(By.clazz("android.widget.EditText"))
            field.text = server.url("/get.php?username=fixture-user&password=fixture-password&type=m3u&output=ts").toString()
            tap("Load playlist")
            openedLibrary()

            play()
            assertEquals("Imported once", 1, downloads.get())

            // A new process must decrypt and read the saved library without asking the provider again.
            device.executeShellCommand("am force-stop $APP")
            launch()
            openedLibrary()
            assertEquals("The library comes from the device", 1, downloads.get())
            if (television) pairPhone()
        }
    }

    /** A phone opens on Home, whose card leads to the channels; a TV opens on them. */
    private fun openedLibrary() {
        if (!television) { find(By.res("home_live"), 30_000); tapTag("home_live") }
        find(By.text("Live fixture"), 30_000)
    }

    private fun play() {
        tapTag("nav_movies")
        find(By.text("Film fixture"))
        tapTag("nav_series")
        tap("Series fixture")
        tap("View episodes")
        tap("Episode fixture", 20_000)
        find(By.text("Playing"), 30_000)
        device.pressBack()
        assertTrue("Back closes the player", device.wait(Until.gone(By.text("Playing")), 10_000))
    }

    private fun pairPhone() = runBlocking {
        tapTag("nav_settings")
        val pair = By.res("remote_pair")
        val deadline = System.currentTimeMillis() + 60_000
        while (!device.hasObject(pair) && System.currentTimeMillis() < deadline) {
            nodes().firstOrNull { (node, _) -> node.viewIdResourceName == "library_list" }?.first?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            device.wait(Until.hasObject(pair), 1_000)
        }
        tapTag("remote_pair")
        find(By.desc("Pairing QR code"))
        val shown = find(By.text(Pattern.compile("\\d+\\.\\d+\\.\\d+\\.\\d+(:\\d+)?"))).text
        val host = shown.substringBefore(':')
        val port = shown.substringAfter(':', REMOTE_DEFAULT_PORT.toString()).toInt()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val phone = RemoteClient()
            val code = CompletableDeferred<String>()
            val pairing = scope.async { phone.pairWithCode(host, port, "Release check") { code.complete(it) } }
            withTimeout(20_000) { code.await() }
            tap("Allow")
            val outcome = withTimeout(20_000) { pairing.await() }
            assertTrue("Pairing ended as $outcome", outcome is PairOutcome.Paired)
            phone.connect((outcome as PairOutcome.Paired).tv, scope).use { session ->
                assertEquals("Nothing plays", RemoteRefusal.NO_PLAYBACK, session.press(RemoteKey.CHANNEL_UP))
                // Closes the pairing dialog, as the TV remote's Back does.
                assertNull(session.press(RemoteKey.BACK))
                assertTrue("Back reached the app", device.wait(Until.gone(By.textContains("can now control this TV")), 10_000))
            }
        } finally { scope.cancel() }
    }

    private fun launch() {
        val activity = if (television) "TvActivity" else "MobileActivity"
        context.startActivity(Intent(Intent.ACTION_MAIN).setComponent(ComponentName(APP, "com.fireamun.iptv.prototype.$activity"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue("The app opens", device.wait(Until.hasObject(By.pkg(APP)), 20_000))
    }

    private fun find(selector: BySelector, timeout: Long = 15_000): UiObject2 = device.wait(Until.findObject(selector), timeout) ?: run {
        // Everything on screen is synthetic.
        val texts = device.findObjects(By.pkg(APP)).mapNotNull { runCatching { it.text ?: it.contentDescription }.getOrNull() }
        Log.e("ReleaseCheck", "Missing $selector; on screen: $texts")
        throw AssertionError("Not on screen: $selector. Shown: $texts")
    }

    private fun tap(text: String, timeout: Long = 15_000) = press(By.text(text), timeout) { it.text?.toString() == text }

    private fun tapTag(tag: String) = press(By.res(tag), 15_000) { it.viewIdResourceName == tag }

    /** A touch on the phone. TV buttons ignore touch, so there the control is activated as a screen reader does. */
    private fun press(selector: BySelector, timeout: Long, matches: (AccessibilityNodeInfo) -> Boolean) {
        if (!television) return find(selector, timeout).click()
        val deadline = System.currentTimeMillis() + timeout
        var seen: List<String>
        do {
            val found = nodes().filter { (node, _) -> matches(node) }.toList()
            for ((_, control) in found) if (control != null && control.isEnabled && control.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            seen = found.map { (node, control) -> "${node.className} in ${control?.run { "$viewIdResourceName enabled=$isEnabled" }}" }
            Thread.sleep(250)
        } while (System.currentTimeMillis() < deadline)
        find(selector, 0)
        throw AssertionError("On screen but could not be pressed: $selector. Matches: $seen")
    }

    /** Every node in every window, also those behind the TV keyboard, each with the clickable control it belongs to. */
    private fun nodes(): Sequence<Pair<AccessibilityNodeInfo, AccessibilityNodeInfo?>> {
        // Android otherwise keeps handing out list rows from the page before.
        if (Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        return instrumentation.uiAutomation.windows.asSequence().mapNotNull { it.root }.flatMap { tree(it, null) }
    }

    private fun tree(node: AccessibilityNodeInfo, outer: AccessibilityNodeInfo?): Sequence<Pair<AccessibilityNodeInfo, AccessibilityNodeInfo?>> = sequence {
        val control = if (node.isClickable) node else outer
        yield(node to control)
        for (index in 0 until node.childCount) node.getChild(index)?.let { yieldAll(tree(it, control)) }
    }

    private fun provider(downloads: AtomicInteger): Dispatcher {
        val clip = context.assets.open("synthetic-test.mp4").use { it.readBytes() }
        return object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath == "/get.php") return MockResponse(code = 404)
                if (request.url.encodedPath.startsWith("/series/"))
                    return MockResponse.Builder().addHeader("Content-Type", "video/mp4").body(Buffer().write(clip)).build()
                val action = request.url.queryParameter("action")
                // Guide and account checks may run at any time; only a new download of the list counts.
                if (action == "get_live_streams") downloads.incrementAndGet()
                return MockResponse(body = when (action) {
                    null -> """{"user_info":{"auth":1,"status":"Active","allowed_output_formats":["ts"]}}"""
                    "get_live_streams" -> """[{"stream_id":10,"name":"Live fixture"}]"""
                    "get_vod_streams" -> """[{"stream_id":20,"name":"Film fixture","container_extension":"mp4"}]"""
                    "get_series" -> """[{"series_id":30,"name":"Series fixture"}]"""
                    "get_series_info" -> """{"episodes":{"1":[{"id":31,"title":"Episode fixture","episode_num":1,"container_extension":"mp4"}]}}"""
                    else -> "[]"
                })
            }
        }
    }
}

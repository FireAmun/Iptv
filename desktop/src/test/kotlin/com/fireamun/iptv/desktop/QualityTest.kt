package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Reading a stream's qualities, and the player's Quality menu. */
@OptIn(ExperimentalTestApi::class)
class QualityTest {
    private fun kind(address: String) = QualityReader.kindOf(MediaAddress.parse(address)!!)

    @Test fun onlyAPlaylistAddressIsAsked() {
        for (yes in listOf("https://example.com/live/a.m3u8", "http://example.com/A.M3U8?token=1", "https://example.com/play?type=m3u8", "https://example.com/film.mpd"))
            assertEquals(yes, QualityReader.Companion.kindOf(MediaAddress.parse(yes)!!), QualityReader.Kind.PLAYLIST)
        for (file in listOf("http://example.com/live/u/p/1.ts", "http://example.com/film.mkv?x=1")) assertEquals(file, QualityReader.Kind.ONE_FILE, kind(file))
        for (other in listOf("http://example.com/u/p/1", "http://example.com", "http://example.com/v1.2/stream")) assertEquals(other, QualityReader.Kind.UNKNOWN, kind(other))
    }

    /** Asking for a stream that is the video itself could stop it at a provider that allows one connection. */
    @Test fun aStreamThatIsNotAPlaylistGetsNoRequest() = MockWebServer().use { server ->
        server.start()
        runBlocking {
            assertEquals(Qualities.Listed(emptyList()), QualityReader().read(address(server, "/live/u/p/1.ts")))
            assertEquals(Qualities.Unknown, QualityReader().read(address(server, "/u/p/1")))
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun readsAnHlsListFromTheHighest() = served { server ->
        val found = runBlocking { QualityReader().read(address(server, "/player-tracks/quality-master.m3u8")) }
        assertEquals(Qualities.Listed(listOf(Quality(640, 360, 72_000), Quality(320, 180, 48_000))), found)
        // A playlist of segments is a stream in one quality.
        assertEquals(Qualities.Listed(emptyList()), runBlocking { QualityReader().read(address(server, "/player-tracks/video-180.m3u8")) })
        assertEquals(Qualities.Listed(listOf(Quality(640, 360, 96_000), Quality(320, 180, 72_000))), runBlocking { QualityReader().read(address(server, "/quality/manifest.mpd")) })
    }

    @Test fun oddListsAreReadWithCare() {
        // Commas inside quotes, no bitrate, an audio-only version, a trick-play list, and two versions of one height.
        val text = "\uFEFF#EXTM3U\r\n" +
            "#EXT-X-STREAM-INF:CODECS=\"avc1.4d401f,mp4a.40.2\",RESOLUTION=1280x720,BANDWIDTH=2500000\r\na.m3u8\r\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1280X720\r\nb.m3u8\r\n" +
            "#EXT-X-STREAM-INF:RESOLUTION=1920x1080\r\nc.m3u8\r\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS=\"mp4a.40.2\"\r\nd.m3u8\r\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=0x0\r\ne.m3u8\r\n" +
            "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=90000,RESOLUTION=640x360,URI=\"f.m3u8\"\r\n"
        assertEquals(Qualities.Listed(listOf(Quality(1920, 1080, null), Quality(1280, 720, 3_500_000))), QualityReader.parse(text))
        assertNull(QualityReader.parse("<html><body>Not found</body></html>"))
        assertNull(QualityReader.parse("<!DOCTYPE MPD [<!ENTITY x SYSTEM \"file:///c:/windows/win.ini\">]><MPD>&x;</MPD>"))
        assertNull(QualityReader.parse("<MPD"))
        assertNull(QualityReader.parse(""))
    }

    @Test fun aListThatCannotBeReadIsUnknown() = MockWebServer().use { server ->
        server.enqueue(MockResponse(code = 403))
        server.enqueue(MockResponse(body = "#EXTM3U\n" + "#".repeat(1_100_000)))
        server.start()
        runBlocking { repeat(2) { assertEquals(Qualities.Unknown, QualityReader().read(address(server, "/a.m3u8"))) } }
        val closed = address(server, "/a.m3u8")
        server.close()
        assertEquals(Qualities.Unknown, runBlocking { QualityReader().read(closed) })
    }

    /** VLC reports a live HLS channel as a half-minute video that can seek; starting it again must not seek in it. */
    @Test fun aLiveChannelHasNoPlaceToGoBackTo() {
        fun entry(kind: ContentKind, path: String = "a.m3u8") = PlaylistEntry(Channel(1, "Item", null, kind), MediaAddress.parse("https://example.com/$path"))
        val window = PlayerSnapshot.Closed.copy(state = PlaybackState.PLAYING, timeMs = 14_000, lengthMs = 32_000, seekable = true)
        val long = window.copy(lengthMs = 5_400_000)
        val live = entry(ContentKind.LIVE)
        assertEquals("a live channel shows Live, not a seek bar", false, window.playing(live).seekable)
        assertNull(placeIn(live, long.playing(live)))
        for (film in listOf(entry(ContentKind.MOVIE), entry(ContentKind.UNKNOWN, "film.mkv"))) {
            assertEquals(window, window.playing(film))
            assertEquals(14_000L, placeIn(film, window))
        }
        val unknown = entry(ContentKind.UNKNOWN)
        assertNull(placeIn(unknown, window))
        assertEquals(14_000L, placeIn(unknown, long))
        assertNull(placeIn(unknown, long.copy(seekable = false)))
    }

    @Test fun theMenuReadsWhenOpenedAndOffersTheChoices() = runDesktopComposeUiTest(width = 1100, height = 500) {
        var known by mutableStateOf<Qualities>(Qualities.Unread)
        var chosen by mutableStateOf<Quality?>(null)
        var opened = 0
        val high = Quality(1920, 1080, 6_200_000)
        val low = Quality(1280, 720, 2_500_000)
        setContent {
            Box(Modifier.fillMaxSize().background(Color.DarkGray).padding(20.dp), contentAlignment = Alignment.BottomCenter) {
                PlayerControls(null, PlayerSnapshot.Closed.copy(volume = 80), PlaybackOutcome.PLAYING, PlayerSetup(DesktopSettings(file = null), SleepTimer()), false, Modifier.fillMaxWidth(),
                    {}, {}, {}, {}, {}, {}, {}, { _, done -> done() }, {}, QualityMenu(known, chosen, { opened++ }, { chosen = it }))
            }
        }
        fun shot(name: String) {
            waitForIdle()
            val folder = System.getProperty("desktop.screenshots")?.let(::File) ?: return
            folder.mkdirs()
            ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(folder, "$name.png"))
        }
        assertEquals("nothing is read before the menu opens", 0, opened)
        onNodeWithTag("player_quality").performClick()
        onNodeWithTag("player_quality_note").assertTextEquals(Words.qualityReading.english)
        runOnIdle { assertEquals(1, opened); known = Qualities.Unknown }
        onNodeWithTag("player_quality_note").assertTextEquals(Words.qualityUnknown.english)
        runOnIdle { known = Qualities.Listed(listOf(high)) }
        onNodeWithTag("player_quality_note").assertTextEquals(Words.oneQuality.english)
        shot("80-one-quality")
        onAllNodesWithTag("player_quality_option").assertCountEquals(0)
        runOnIdle { known = Qualities.Listed(listOf(high, low)) }
        onNodeWithTag("player_quality_note").assertDoesNotExist()
        onAllNodesWithTag("player_quality_option")[1].assertTextEquals("\u20661280 × 720\u2069 · 2.50 Mb/s").performClick()
        runOnIdle { assertEquals(low, chosen) }
        onNodeWithTag("player_quality").performClick()
        shot("81-qualities")
        onNodeWithTag("player_quality_auto").performClick()
        runOnIdle { assertNull(chosen) }
    }
}

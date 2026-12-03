package com.fireamun.iptv.desktop

import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Plays the owned synthetic fixtures through libVLC over plain http on loopback: an MP4 file, an HLS
 * stream with separate audio, and a raw MPEG-TS stream. Skipped when VLC is missing, unless
 * AMAR_REQUIRE_VLC=true (CI sets it so a missing VLC fails instead of passing silently).
 */
class VlcPlayerTest {
    @Before fun needsVlc() {
        val status = VlcRuntime.status
        if (System.getenv("AMAR_REQUIRE_VLC") == "true") assertTrue("VLC is required: $status", status is VlcRuntime.Status.Ready)
        assumeTrue("VLC not available: $status", status is VlcRuntime.Status.Ready)
    }

    @Test fun playsAnMp4File() = playsFrom("/synthetic-test.mp4")
    @Test fun playsAnHlsStream() = playsFrom("/player-tracks/master.m3u8")
    @Test fun playsAnMpegTsStream() = playsFrom("/player-tracks/video-180-00.ts")

    @Test fun pausesAndResumes() = served { server ->
        headless().use { player ->
            assertTrue(player.play(address(server, "/synthetic-test.mp4")))
            await("playing") { player.state == PlaybackState.PLAYING && player.timeMs > 0 }
            player.setPaused(true)
            await("paused") { player.state == PlaybackState.PAUSED }
            val at = player.timeMs
            Thread.sleep(700)
            assertEquals(at, player.timeMs)
            player.setPaused(false)
            await("playing again") { player.state == PlaybackState.PLAYING && player.timeMs > at }
        }
    }

    /** VLC 3 reports a 404 as ENDED rather than FAILED; the app treats "ended before playing" as a failure. */
    @Test fun aMissingStreamEndsWithoutPlaying() = served { server ->
        headless().use { player ->
            var played = false
            player.play(address(server, "/missing.ts"))
            await("the end", detail = { "state ${player.state}" }) {
                if (player.state == PlaybackState.PLAYING) played = true
                player.state == PlaybackState.FAILED || player.state == PlaybackState.ENDED
            }
            assertFalse(played)
            assertTrue(PlaybackOutcome.of(player.state, played) == PlaybackOutcome.FAILED)
        }
    }

    @Test fun closingStopsAndIsSafeToRepeat() = served { server ->
        val player = headless()
        assertTrue(player.play(address(server, "/synthetic-test.mp4")))
        await("playing") { player.state == PlaybackState.PLAYING }
        player.close()
        player.close()
        assertEquals(PlaybackState.STOPPED, player.state)
        assertEquals(-1L, player.timeMs)
    }

    private fun playsFrom(path: String) = served { server ->
        headless().use { player ->
            assertTrue(player.play(address(server, path)))
            await("playing $path") { player.state == PlaybackState.PLAYING && player.timeMs >= 1000 }
        }
    }

    /** No window, sound card or graphics decoder needed: CI runners have none of them. */
    private fun headless() = VlcPlayer.create("--vout=dummy", "--aout=dummy", "--avcodec-hw=none")!!

    private fun await(what: String, timeoutMs: Long = 20_000, detail: () -> String = { "" }, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("Timed out waiting for $what ${detail()}".trim())
            Thread.sleep(50)
        }
    }
}

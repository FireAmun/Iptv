package com.fireamun.iptv.desktop

import kotlinx.coroutines.runBlocking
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

    @Test fun pausesAndResumes() = playing("/synthetic-test.mp4") { player ->
        player.setPaused(true)
        await("paused") { player.snapshot().state == PlaybackState.PAUSED }
        val at = player.snapshot().timeMs
        Thread.sleep(700)
        assertEquals(at, player.snapshot().timeMs)
        player.setPaused(false)
        await("playing again") { player.snapshot().let { it.state == PlaybackState.PLAYING && it.timeMs > at } }
    }

    /** The MP4 fixture has a known length, so it can seek; the position moves to the new place. */
    @Test fun seeksInAFile() = playing("/synthetic-test.mp4") { player ->
        val before = player.snapshot()
        assertTrue("seekable", before.seekable)
        assertTrue("length ${before.lengthMs}", before.lengthMs > 4_000)
        val target = before.lengthMs - 2_000
        player.seek(target)
        await("the new position", detail = { "at ${player.snapshot().timeMs}, wanted $target" }) {
            player.snapshot().timeMs in (target - 1_000)..before.lengthMs
        }
    }

    /** Uses the computer's real sound output, so the volume can be read back. */
    @Test fun setsVolumeAndMute() = playing("/synthetic-test.mp4", "--vout=dummy", "--avcodec-hw=none") { player ->
        // Volume needs a working sound output (VLC's dummy output has no volume). GitHub's Windows runners list a
        // device but the volume stays at 0 whatever is set (PR #60 runs 47199675834 and 47201782279), so this runs
        // on computers with sound, not in CI.
        assumeTrue("GitHub's Windows runners have no working sound output", System.getenv("GITHUB_ACTIONS") != "true")
        assumeTrue("No sound device on this computer", player.hasSoundDevice())
        player.setVolume(40)
        await("volume 40", detail = { "volume ${player.snapshot().volume}" }) { player.snapshot().volume == 40 }
        player.setMuted(true)
        await("muted") { player.snapshot().muted }
        player.setMuted(false)
        await("unmuted") { !player.snapshot().muted }
    }

    /** The HLS fixture has English and Arabic audio and English captions; both lists can be switched. */
    @Test fun listsAndSwitchesHlsTracks() = playing("/player-tracks/master.m3u8") { player ->
        await("two audio tracks", detail = { "${player.snapshot().audioTracks}" }) { player.snapshot().audioTracks.count { it.id >= 0 } >= 2 }
        val audio = player.snapshot()
        val other = audio.audioTracks.first { it.id >= 0 && it.id != audio.audioTrack }
        assertTrue(player.selectAudio(other.id))
        await("audio ${other.id}", detail = { "on ${player.snapshot().audioTrack}" }) { player.snapshot().audioTrack == other.id }
        await("a subtitle track", detail = { "${player.snapshot().subtitleTracks}" }) { player.snapshot().subtitleTracks.any { it.id >= 0 } }
        val subtitles = player.snapshot().subtitleTracks.first { it.id >= 0 }
        assertTrue(player.selectSubtitles(subtitles.id))
        await("subtitles on") { player.snapshot().subtitleTrack == subtitles.id }
        assertTrue(player.selectSubtitles(-1))
        await("subtitles off") { player.snapshot().subtitleTrack == -1 }
    }

    /** Tracks carry the stream's languages, which is what the player remembers. */
    @Test fun tracksCarryTheirLanguages() = playing("/player-tracks/master.m3u8") { player ->
        await("audio languages", detail = { "${player.snapshot().audioTracks}" }) {
            player.snapshot().audioTracks.mapNotNull { it.language }.toSet().containsAll(setOf("en", "ar"))
        }
        await("subtitle language", detail = { "${player.snapshot().subtitleTracks}" }) { player.snapshot().subtitleTracks.any { it.language == "en" } }
    }

    /** Remembered languages go in as media options: Arabic audio and English subtitles are chosen by themselves. */
    @Test fun rememberedLanguagesAreChosenWhenAStreamStarts() = playing("/player-tracks/master.m3u8",
        media = PlayerChoices(audioLanguage = "ar", subtitleLanguage = "en").mediaOptions()) { player ->
        await("Arabic audio", detail = { "${player.snapshot().let { s -> s.audioTracks to s.audioTrack }}" }) {
            player.snapshot().let { s -> s.audioTracks.firstOrNull { it.id == s.audioTrack }?.language == "ar" }
        }
        await("English subtitles", detail = { "${player.snapshot().let { s -> s.subtitleTracks to s.subtitleTrack }}" }) {
            player.snapshot().let { s -> s.subtitleTracks.firstOrNull { it.id == s.subtitleTrack }?.language == "en" }
        }
    }

    /** A picked quality plays that version of the stream and no other, with the stream's own audio tracks. */
    @Test fun aPickedQualityIsTheOneThatPlays() {
        for (path in listOf("/player-tracks/quality-master.m3u8", "/quality/manifest.mpd")) for (height in listOf(180, 360)) served { server ->
            val player = headless()
            try {
                runBlocking {
                    val quality = (QualityReader().read(address(server, path)) as Qualities.Listed).choices.single { it.height == height }
                    assertTrue(player.play(address(server, path), quality.mediaOptions()))
                    await("playing $path in $height", detail = { "state ${player.snapshot().state}" }) { player.snapshot().let { it.state == PlaybackState.PLAYING && it.timeMs >= 1000 } }
                    if (path.endsWith("m3u8")) assertEquals(2, player.snapshot().audioTracks.count { it.id >= 0 })
                }
            } finally { player.closeAndWait() }
            val segments = generateSequence { server.takeRequest(10, java.util.concurrent.TimeUnit.MILLISECONDS) }.map { it.url.encodedPath }.filter { "/video-" in it && it.endsWith(".ts") }.toList()
            assertTrue("$path in $height loaded $segments", segments.isNotEmpty() && segments.all { "/video-$height-" in it })
        }
    }

    /** Every picture mode and a custom subtitle look are accepted while a video plays. */
    @Test fun picturesAndSubtitleLooksAreAccepted() = playing("/player-tracks/master.m3u8", "--vout=dummy", "--aout=dummy", "--avcodec-hw=none",
        *SubtitleStyle(false, SubtitleSize.LARGE, SubtitleColour.YELLOW, SubtitleBackground.BOX, SubtitlePosition.RAISED).vlcOptions().toTypedArray()) { player ->
        for (mode in PictureMode.entries) player.setPicture(mode, 1280, 540)
        val at = player.snapshot().timeMs
        await("still playing", detail = { "state ${player.snapshot().state}" }) { player.snapshot().let { it.state == PlaybackState.PLAYING && it.timeMs > at } }
    }

    /** VLC 3 reports a 404 as ENDED rather than FAILED; the app treats "ended before playing" as a failure. */
    @Test fun aMissingStreamEndsWithoutPlaying() = served { server ->
        val player = headless()
        try {
            runBlocking {
                var played = false
                player.play(address(server, "/missing.ts"))
                var state = PlaybackState.IDLE
                await("the end", detail = { "state $state" }) {
                    state = player.snapshot().state
                    if (state == PlaybackState.PLAYING) played = true
                    state == PlaybackState.FAILED || state == PlaybackState.ENDED
                }
                assertFalse(played)
                assertEquals(PlaybackOutcome.FAILED, PlaybackOutcome.of(state, played))
            }
        } finally { player.closeAndWait() }
    }

    @Test fun closingStopsAndIsSafeToRepeat() = served { server ->
        val player = headless()
        runBlocking {
            assertTrue(player.play(address(server, "/synthetic-test.mp4")))
            await("playing") { player.snapshot().state == PlaybackState.PLAYING }
            player.close()
            player.close()
            assertEquals(PlayerSnapshot.Closed, player.snapshot())
            assertFalse(player.play(address(server, "/synthetic-test.mp4")))
        }
        player.closeAndWait()
    }

    private fun playsFrom(path: String) = playing(path) { }

    /** Plays [path] until it has run for a second, then hands the player to [block]; closes it afterwards. */
    private fun playing(path: String, vararg options: String, media: List<String> = emptyList(), block: suspend (VlcPlayer) -> Unit) = served { server ->
        val player = if (options.isEmpty()) headless() else VlcPlayer.create(*options)!!
        try {
            runBlocking {
                assertTrue(player.play(address(server, path), media))
                await("playing $path", detail = { "state ${player.snapshot().state}" }) { player.snapshot().let { it.state == PlaybackState.PLAYING && it.timeMs >= 1000 } }
                block(player)
            }
        } finally { player.closeAndWait() }
    }

    /** No window, sound card or graphics decoder needed: CI runners have none of them. */
    private fun headless() = VlcPlayer.create("--vout=dummy", "--aout=dummy", "--avcodec-hw=none")!!

    private suspend fun await(what: String, timeoutMs: Long = 20_000, detail: suspend () -> String = { "" }, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("Timed out waiting for $what ${detail()}".trim())
            kotlinx.coroutines.delay(50)
        }
    }
}

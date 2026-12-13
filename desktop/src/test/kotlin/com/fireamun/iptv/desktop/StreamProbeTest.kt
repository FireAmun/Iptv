package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.model.PlaybackCue
import com.fireamun.iptv.core.model.PlaybackProblem
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.ServerSocket

class StreamProbeTest {
    private fun answered(code: Int): PlaybackProblem = MockWebServer().use { server ->
        server.enqueue(MockResponse(code = code))
        server.start()
        val problem = runBlocking { StreamProbe(online = { true }).problemOf(MediaAddress.parse(server.url("/live/a/b/1.ts").toString())!!) }
        assertEquals("Only the first byte is asked for", "bytes=0-0", server.takeRequest().headers["Range"])
        problem
    }

    @Test fun theServersAnswerNamesTheProblem() {
        assertEquals(PlaybackProblem.REFUSED, answered(403))
        assertEquals(PlaybackProblem.NOT_FOUND, answered(404))
        assertEquals(PlaybackProblem.SERVER_ERROR, answered(503))
        assertEquals("A server that answers well leaves the reason unknown", PlaybackProblem.UNKNOWN, answered(206))
    }

    @Test fun noAnswerOrNoNetworkSaySo() {
        val closed = ServerSocket(0).use { it.localPort }
        val address = MediaAddress.parse("http://127.0.0.1:$closed/live/a/b/1.ts")!!
        assertEquals(PlaybackProblem.UNREACHABLE, runBlocking { StreamProbe(online = { true }).problemOf(address) })
        assertEquals(PlaybackProblem.NO_INTERNET, runBlocking { StreamProbe(online = { false }).problemOf(address) })
    }

    @Test fun cuesHaveWordsInBothLanguages() {
        assertEquals("Can’t play this", cueWords(PlaybackCue.Failed(PlaybackProblem.REFUSED)).first)
        assertEquals("Try 2 of 3", cueWords(PlaybackCue.Reconnecting(2, 3)).second)
        assertNull(cueWords(PlaybackCue.Loading).second)
        for (problem in PlaybackProblem.entries) assertEquals(true, cueWords(PlaybackCue.Failed(problem)).second?.isNotBlank())
    }
}

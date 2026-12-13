package com.fireamun.iptv.core.playback

import androidx.media3.common.PlaybackException
import com.fireamun.iptv.core.model.PlaybackProblem
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackProblemTest {
    @Test fun playerErrorsNameWhatWentWrong() {
        assertEquals("Offline beats every other reason", PlaybackProblem.NO_INTERNET, playbackProblem(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403, online = false))
        assertEquals(PlaybackProblem.REFUSED, playbackProblem(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403, true))
        assertEquals(PlaybackProblem.NOT_FOUND, playbackProblem(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404, true))
        assertEquals(PlaybackProblem.SERVER_ERROR, playbackProblem(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 503, true))
        assertEquals("Another bad answer is the server's", PlaybackProblem.SERVER_ERROR, playbackProblem(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 416, true))
        assertEquals(PlaybackProblem.UNREACHABLE, playbackProblem(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null, true))
        assertEquals(PlaybackProblem.UNREACHABLE, playbackProblem(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, null, true))
        assertEquals(PlaybackProblem.NOT_FOUND, playbackProblem(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, null, true))
        assertEquals(PlaybackProblem.UNSUPPORTED, playbackProblem(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, null, true))
        assertEquals(PlaybackProblem.UNSUPPORTED, playbackProblem(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, null, true))
        assertEquals(PlaybackProblem.UNKNOWN, playbackProblem(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null, true))
    }
}

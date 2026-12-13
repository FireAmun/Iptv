package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.model.PlaybackProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.NetworkInterface
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Finds why a stream would not play. libVLC 3 only says that it failed, so once it has, the address is asked once more
 * for its first byte: the server's answer (refused, gone, failing) or its silence names the problem. This happens only
 * after playback stopped, so it never takes a second connection while a stream plays. Nothing about the address is
 * kept or logged.
 */
internal class StreamProbe(client: OkHttpClient = OkHttpClient(), private val online: () -> Boolean = ::hasNetwork) {
    private val http = client.newBuilder().followSslRedirects(false).cache(null).retryOnConnectionFailure(false)
        .callTimeout(12, TimeUnit.SECONDS).connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()

    suspend fun problemOf(address: MediaAddress): PlaybackProblem {
        if (!online()) return PlaybackProblem.NO_INTERNET
        val scheme = runCatching { URI(address.reveal()).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        if (scheme != "http" && scheme != "https") return PlaybackProblem.UNKNOWN
        return try {
            runInterruptible(Dispatchers.IO) {
                // The body is never read: a live stream does not end.
                http.newCall(Request.Builder().url(address.reveal()).header("Range", "bytes=0-0").build()).execute().use { PlaybackProblem.ofHttpStatus(it.code) }
            }
        } catch (_: IOException) { PlaybackProblem.UNREACHABLE }
        catch (_: IllegalArgumentException) { PlaybackProblem.UNKNOWN }
    }

    companion object {
        /** Whether any network other than the computer's own loopback is up; a cable or Wi-Fi with no address does not count. */
        fun hasNetwork(): Boolean = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { it.isUp && !it.isLoopback && it.interfaceAddresses.isNotEmpty() }
        }.getOrDefault(true)
    }
}

/** [cue]'s words in the app's language: its title and the line under it. */
internal fun cueWords(cue: com.fireamun.iptv.core.model.PlaybackCue): Pair<String, String?> = when (cue) {
    com.fireamun.iptv.core.model.PlaybackCue.Opening -> Words.opening() to null
    com.fireamun.iptv.core.model.PlaybackCue.Loading -> Words.cueLoading() to null
    com.fireamun.iptv.core.model.PlaybackCue.Slow -> Words.cueSlow() to Words.cueSlowDetail()
    is com.fireamun.iptv.core.model.PlaybackCue.Reconnecting -> Words.cueReconnecting() to Words.cueReconnectTry(cue.attempt, cue.of)
    is com.fireamun.iptv.core.model.PlaybackCue.Failed -> Words.cueFailed() to when (cue.problem) {
        PlaybackProblem.NO_INTERNET -> Words.cueNoInternet()
        PlaybackProblem.UNREACHABLE -> Words.cueUnreachable()
        PlaybackProblem.REFUSED -> Words.cueRefused()
        PlaybackProblem.NOT_FOUND -> Words.cueNotFound()
        PlaybackProblem.SERVER_ERROR -> Words.cueServerError()
        PlaybackProblem.UNSUPPORTED -> Words.cueUnsupported()
        PlaybackProblem.UNKNOWN -> Words.cueUnknown()
    }
}

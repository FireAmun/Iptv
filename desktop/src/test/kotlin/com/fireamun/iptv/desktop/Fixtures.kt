package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.model.MediaAddress
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import java.io.File

/** Serves the owned fixtures (test resources) on loopback http, with byte ranges for seeking. */
fun served(block: (MockWebServer) -> Unit) = MockWebServer().use { server ->
    server.dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.url.encodedPath.removePrefix("/")
            val bytes = FixtureMarker::class.java.classLoader.getResourceAsStream(path)?.use { it.readBytes() } ?: return MockResponse(code = 404)
            val type = when (File(path).extension) { "m3u8" -> "application/vnd.apple.mpegurl"; "ts" -> "video/mp2t"; "vtt" -> "text/vtt"; else -> "video/mp4" }
            val range = request.headers["Range"]?.let { Regex("bytes=(\\d+)-(\\d*)").matchEntire(it) }
            val start = range?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val end = range?.groupValues?.get(2)?.toIntOrNull()?.coerceAtMost(bytes.lastIndex) ?: bytes.lastIndex
            if (start > bytes.lastIndex) return MockResponse(code = 416)
            return MockResponse.Builder().code(if (range == null) 200 else 206).addHeader("Content-Type", type).addHeader("Accept-Ranges", "bytes")
                .apply { if (range != null) addHeader("Content-Range", "bytes $start-$end/${bytes.size}") }
                .body(Buffer().write(bytes, start, end - start + 1)).build()
        }
    }
    server.start()
    block(server)
}

fun address(server: MockWebServer, path: String) = MediaAddress.parse(server.url(path).toString())!!

private object FixtureMarker

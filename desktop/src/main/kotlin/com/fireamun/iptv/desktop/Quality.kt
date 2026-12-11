package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.model.MediaAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/** One picture size a stream offers; [bitrate] is bits a second, or null when the stream does not say. */
data class Quality(val width: Int, val height: Int, val bitrate: Int?) {
    /**
     * VLC 3 cannot be told to play one version of a stream, but it can be limited in height and told to take the best
     * version within the limit, which comes to the same.
     */
    fun mediaOptions(): List<String> = listOf(":adaptive-logic=highest", ":adaptive-maxheight=$height")

    /** "1280 × 720 · 2.50 Mb/s". The size reads from left to right in Arabic too. */
    fun label(): String {
        val size = "\u2066$width × $height\u2069"
        return if (bitrate == null) size else Words.videoBitrate(size, String.format(Locale.ROOT, "%.2f", bitrate / 1_000_000.0))
    }
}

/** What is known about the qualities of the stream that plays. */
sealed interface Qualities {
    /** Nobody opened the menu yet. */
    data object Unread : Qualities
    data object Reading : Qualities
    /** The stream's list could not be read, or its address does not say what it is. */
    data object Unknown : Qualities
    /** From the highest to the lowest; with fewer than two there is nothing to choose. */
    data class Listed(val choices: List<Quality>) : Qualities
}

/** The Quality menu: what is [known], the [chosen] one (null is Automatic), and what to do. */
class QualityMenu(val known: Qualities = Qualities.Unread, val chosen: Quality? = null, val onOpen: () -> Unit = {}, val onSelect: (Quality?) -> Unit = {})

/**
 * Finds a stream's qualities. libVLC 3 does not list them, so the app reads the stream's own list (an HLS or DASH
 * playlist) from the address that is playing, when the Quality menu is opened.
 *
 * Only an address that says it is such a playlist is asked. Anything else may be the video itself, and some providers
 * allow one connection at a time: asking would stop what is playing.
 */
internal class QualityReader(client: OkHttpClient = OkHttpClient()) {
    private val http = client.newBuilder().followSslRedirects(false).cache(null)
        .callTimeout(15, TimeUnit.SECONDS).connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()

    suspend fun read(address: MediaAddress): Qualities = when (kindOf(address)) {
        Kind.ONE_FILE -> Qualities.Listed(emptyList())
        Kind.UNKNOWN -> Qualities.Unknown
        Kind.PLAYLIST -> try {
            runInterruptible(Dispatchers.IO) { download(address) }?.let(::parse) ?: Qualities.Unknown
        } catch (_: IOException) { Qualities.Unknown }
        catch (_: IllegalArgumentException) { Qualities.Unknown }
    }

    private fun download(address: MediaAddress): String? = http.newCall(Request.Builder().url(address.reveal()).build()).execute().use { response ->
        if (!response.isSuccessful) return null
        val source = response.body.source()
        // A list of qualities is short. Anything longer is something else.
        if (source.request(MAX_BYTES + 1)) null else source.readUtf8()
    }

    internal enum class Kind { PLAYLIST, ONE_FILE, UNKNOWN }

    companion object {
        private const val MAX_BYTES = 1024L * 1024
        private val playlists = setOf("m3u8", "mpd")
        private val files = setOf("ts", "mp4", "mkv", "avi", "mov", "m4v", "webm", "flv", "wmv", "mpg", "mpeg", "m2ts", "mp3", "aac")

        internal fun kindOf(address: MediaAddress): Kind {
            val uri = URI(address.reveal())
            val extension = uri.path.orEmpty().substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
            return when {
                extension in playlists || uri.query.orEmpty().contains("m3u8", ignoreCase = true) -> Kind.PLAYLIST
                extension in files -> Kind.ONE_FILE
                else -> Kind.UNKNOWN
            }
        }

        /** Null when [text] is neither an HLS nor a DASH playlist. */
        internal fun parse(text: String): Qualities? {
            val start = text.trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            val found = when {
                start.startsWith("#EXTM3U") -> hls(start)
                start.startsWith("<") -> dash(start) ?: return null
                else -> return null
            }
            // The limit is a height, so each height is one choice: its best version.
            return Qualities.Listed(found.groupBy { it.height }.toSortedMap(reverseOrder()).map { (_, same) -> same.maxBy { it.bitrate ?: 0 } })
        }

        private val attribute = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)")

        private fun hls(text: String): List<Quality> = text.lineSequence().filter { it.startsWith("#EXT-X-STREAM-INF:") }.mapNotNull { line ->
            val values = attribute.findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].trim() }
            val size = values["RESOLUTION"]?.lowercase(Locale.ROOT)?.split('x') ?: return@mapNotNull null
            quality(size.getOrNull(0), size.getOrNull(1), values["AVERAGE-BANDWIDTH"] ?: values["BANDWIDTH"])
        }.toList()

        private fun dash(text: String): List<Quality>? = runCatching {
            val factory = DocumentBuilderFactory.newInstance()
            // The document comes from someone else's server: it may not pull in anything of its own.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            factory.isNamespaceAware = true
            val builder = factory.newDocumentBuilder().apply { setErrorHandler(null) }
            val root = builder.parse(text.byteInputStream()).documentElement
            if (root.localName != "MPD") return null
            val all = root.getElementsByTagNameNS("*", "Representation")
            (0 until all.length).mapNotNull { index ->
                val item = all.item(index) as Element
                // A size shared by every version stands on the set around them.
                fun value(name: String) = item.getAttribute(name).ifEmpty { (item.parentNode as? Element)?.getAttribute(name).orEmpty() }
                quality(value("width"), value("height"), item.getAttribute("bandwidth"))
            }
        }.getOrNull()

        private fun quality(width: String?, height: String?, bitrate: String?): Quality? {
            val w = width?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val h = height?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            return Quality(w, h, bitrate?.trim()?.toIntOrNull()?.takeIf { it > 0 })
        }
    }
}

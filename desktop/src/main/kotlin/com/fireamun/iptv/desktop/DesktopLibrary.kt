package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.HttpPlaylistLoader
import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.M3uParser
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.MediaAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

/** Opens a playlist with the same parser and loaders the Android app uses, and filters what it found. */
class DesktopLibrary(
    private val parser: M3uParser = M3uParser(),
    private val loader: HttpPlaylistLoader = HttpPlaylistLoader(parser),
) {
    /** [input] is a web address (M3U export or server playlist link) or the path of a playlist file on this computer. */
    suspend fun open(input: String): List<PlaylistEntry> {
        val text = input.trim()
        MediaAddress.parse(text)?.let { return loader.load(it) }
        val file = File(text)
        if (text.isEmpty() || !file.isFile) throw ImportFailure(ImportError.INVALID_ADDRESS)
        return withContext(Dispatchers.IO) {
            try { file.inputStream().buffered().use { parser.parse(it) } }
            catch (failure: ImportFailure) { throw failure }
            catch (_: IOException) { throw ImportFailure(ImportError.READ_FAILED) }
        }
    }

    companion object {
        /** Group names in playlist order, without blanks or repeats. */
        fun groups(entries: List<PlaylistEntry>): List<String> =
            entries.mapNotNull { it.channel.group?.trim()?.takeIf(String::isNotEmpty) }.distinct()

        /** Channels in [group] (all when null) whose title contains [query], ignoring case. */
        fun browse(entries: List<PlaylistEntry>, group: String?, query: String): List<Channel> {
            val needle = query.trim().lowercase(Locale.ROOT)
            return entries.asSequence().map { it.channel }
                .filter { group == null || it.group?.trim() == group }
                .filter { needle.isEmpty() || it.title.orEmpty().lowercase(Locale.ROOT).contains(needle) }
                .toList()
        }

        fun message(error: ImportError): String = when (error) {
            ImportError.INVALID_ADDRESS -> "Enter a playlist web address or choose a playlist file."
            ImportError.NETWORK -> "The playlist could not be reached. Check the address and your connection."
            ImportError.HTTP_ERROR -> "The server refused the playlist request."
            ImportError.READ_FAILED -> "The file could not be read."
            ImportError.EMPTY, ImportError.NO_CONTENT -> "The playlist has no channels."
            ImportError.TOO_LARGE, ImportError.TOO_MANY_ENTRIES -> "The playlist is too large."
            ImportError.AUTH_FAILED, ImportError.INVALID_LOGIN -> "The server did not accept the login."
            ImportError.ACCOUNT_EXPIRED -> "The server account has expired."
            ImportError.ACCOUNT_DISABLED -> "The server account is disabled."
            else -> "This is not a playlist the app can read."
        }
    }
}

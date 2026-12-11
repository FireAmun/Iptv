package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.HttpPlaylistLoader
import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.M3uParser
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.XtreamLoader
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.model.ProviderAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * The Android app's Live TV, Movies and Series tabs. Items without a kind (plain M3U playlists) are Live TV and episodes
 * belong to Series, by the Android rule ([CategoryLocks.tabKind]).
 */
enum class LibrarySection(val label: Phrase, val tag: String, val kind: ContentKind) {
    LIVE(Words.live, "section_live", ContentKind.LIVE), MOVIES(Words.movies, "section_movies", ContentKind.MOVIE), SERIES(Words.series, "section_series", ContentKind.SERIES);

    companion object {
        fun of(entry: PlaylistEntry): LibrarySection = when (CategoryLocks.tabKind(entry.channel.kind)) {
            ContentKind.MOVIE -> MOVIES
            ContentKind.SERIES -> SERIES
            else -> LIVE
        }
    }
}

/** Opens a playlist with the same parser and loaders the Android app uses, and filters what it found. */
class DesktopLibrary(
    private val parser: M3uParser = M3uParser(),
    private val loader: HttpPlaylistLoader = HttpPlaylistLoader(parser),
    private val xtream: XtreamLoader = XtreamLoader(),
) {
    /** [input] is a web address (M3U export or server playlist link) or the path of a playlist file on this computer. */
    suspend fun open(input: String): List<PlaylistEntry> = load(originOf(input))

    /** Loads a playlist from [origin]: downloads a web address, or reads the file again. */
    suspend fun load(origin: PlaylistOrigin): List<PlaylistEntry> = when (origin) {
        is PlaylistOrigin.Web -> loader.load(origin.address)
        // A server login goes straight to the server's catalogue, as on Android.
        is PlaylistOrigin.Server -> xtream.load(origin.connection)
        is PlaylistOrigin.LocalFile -> withContext(Dispatchers.IO) {
            val file = File(origin.path)
            if (!file.isFile) throw ImportFailure(ImportError.READ_FAILED)
            try { file.inputStream().buffered().use { parser.parse(it) } }
            catch (failure: ImportFailure) { throw failure }
            catch (_: IOException) { throw ImportFailure(ImportError.READ_FAILED) }
        }
    }

    /**
     * The episodes of a series from a server login, or a server playlist address that holds one, as the Android app
     * loads them when a series opens. Other playlists list episodes as items of their own.
     */
    suspend fun episodes(origin: PlaylistOrigin, seriesId: Long): List<PlaylistEntry> {
        val connection = origin.xtream ?: throw ImportFailure(ImportError.NO_CONTENT)
        return xtream.episodes(connection, seriesId)
    }

    /**
     * The subscription details [origin]'s provider reports, in one short request, as the Android app asks when Check is
     * pressed. Only a server login or a server playlist address has a provider to ask.
     */
    suspend fun account(origin: PlaylistOrigin): ProviderAccount =
        xtream.account(origin.xtream ?: throw ImportFailure(ImportError.NO_CONTENT))

    companion object {
        /** A web address, or an existing file on this computer; anything else is not a playlist location. */
        fun originOf(input: String): PlaylistOrigin {
            val text = input.trim()
            MediaAddress.parse(text)?.let { return PlaylistOrigin.Web(it) }
            val file = File(text)
            if (text.isEmpty() || !file.isFile) throw ImportFailure(ImportError.INVALID_ADDRESS)
            return PlaylistOrigin.LocalFile(file.absolutePath)
        }

        /** The sections that hold something, in the Android tab order, with how many items each holds. */
        fun sections(entries: List<PlaylistEntry>): List<Pair<LibrarySection, Int>> {
            val counts = entries.groupingBy(LibrarySection::of).eachCount()
            return LibrarySection.entries.mapNotNull { section -> counts[section]?.let { section to it } }
        }

        /**
         * Group names without blanks or repeats: from A to Z, as the Android app lists categories (ignoring case here), or
         * in the order the playlist gives them.
         */
        fun groups(entries: List<PlaylistEntry>, order: GroupOrder = GroupOrder.A_TO_Z): List<String> {
            val names = entries.mapNotNull { it.channel.group?.trim()?.takeIf(String::isNotEmpty) }.distinct()
            return if (order == GroupOrder.PLAYLIST) names else names.sortedWith(String.CASE_INSENSITIVE_ORDER.thenBy { it })
        }

        /** The [groups] of each section, for choosing which to hide. */
        fun categories(entries: List<PlaylistEntry>, order: GroupOrder): Map<LibrarySection, List<String>> {
            val bySection = entries.groupBy(LibrarySection::of)
            return LibrarySection.entries.associateWith { groups(bySection[it].orEmpty(), order) }
        }

        /** [entries] without the ones in a category [hidden] from its section. */
        fun withoutHidden(entries: List<PlaylistEntry>, hidden: CategoryLocks): List<PlaylistEntry> =
            if (hidden.isEmpty) entries else entries.filterNot { hidden.blocks(it.channel.kind, it.channel.group?.trim()) }

        /** Entries in [group] (all when null) whose title contains [query], ignoring case. */
        fun browse(entries: List<PlaylistEntry>, group: String?, query: String): List<PlaylistEntry> {
            val needle = query.trim().lowercase(Locale.ROOT)
            return entries.filter { entry ->
                (group == null || entry.channel.group?.trim() == group) &&
                    (needle.isEmpty() || entry.channel.title.orEmpty().lowercase(Locale.ROOT).contains(needle))
            }
        }

        fun message(error: ImportError): Phrase = when (error) {
            ImportError.INVALID_ADDRESS -> Words.invalidAddress
            ImportError.NETWORK -> Words.networkFailed
            ImportError.HTTP_ERROR -> Words.httpRefused
            ImportError.READ_FAILED -> Words.readFailed
            ImportError.EMPTY, ImportError.NO_CONTENT -> Words.noChannels
            ImportError.TOO_LARGE, ImportError.TOO_MANY_ENTRIES -> Words.tooLarge
            ImportError.AUTH_FAILED, ImportError.INVALID_LOGIN -> Words.loginFailed
            ImportError.ACCOUNT_EXPIRED -> Words.accountExpired
            ImportError.ACCOUNT_DISABLED -> Words.accountDisabled
            ImportError.STORAGE -> Words.storageFailed
            ImportError.INVALID_NAME -> Words.invalidName
            else -> Words.notPlaylist
        }
    }
}

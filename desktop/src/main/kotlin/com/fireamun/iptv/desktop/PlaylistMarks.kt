package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.WatchProgress
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.ContentKind
import java.security.MessageDigest
import java.util.IdentityHashMap

/**
 * A saved playlist's favourites, recently watched channels and where films and episodes stopped ([progress]), by keys
 * from [keysOf]. Keys follow the Android app's rule for a channel's identity, so all of them survive refreshing the
 * playlist. Recently watched is newest first. The categories the person chose not to see ([hidden]) are kept with them,
 * by the playlist's own names; as on Android they only tidy the lists and are not a lock.
 */
data class PlaylistMarks(
    val favourites: Set<String> = emptySet(),
    val recent: List<String> = emptyList(),
    val progress: Map<String, WatchProgress> = emptyMap(),
    val hidden: CategoryLocks = CategoryLocks(),
) {
    fun favourite(key: String, on: Boolean): PlaylistMarks = when {
        on && key !in favourites -> copy(favourites = favourites + key)
        !on && key in favourites -> copy(favourites = favourites - key)
        else -> this
    }

    fun watched(key: String): PlaylistMarks = copy(recent = (listOf(key) + recent.filter { it != key }).take(MAX_RECENT))
    /** Forgets what was watched: the recent list and where films and episodes stopped. Favourites and hidden categories stay. */
    fun forgetRecent(): PlaylistMarks = copy(recent = emptyList(), progress = emptyMap())

    /** Keeps where [key] stopped; only the [MAX_PROGRESS] most recently watched are kept. */
    fun progressed(key: String, value: WatchProgress): PlaylistMarks {
        val next = LinkedHashMap(progress).apply { remove(key); put(key, value) }
        if (next.size > MAX_PROGRESS) next.entries.sortedBy { it.value.watchedAtMs }.take(next.size - MAX_PROGRESS).forEach { next.remove(it.key) }
        return copy(progress = next)
    }

    /** Where to start [key] again, or null when it was not stopped part way (as on Android: finished or under a second). */
    fun resumeAt(key: String?): Long? = progress[key]?.takeIf { !it.completed && it.positionMs >= 1_000 }
        ?.let { com.fireamun.iptv.core.model.resumeOffset(it.positionMs, it.durationMs) }

    /** Takes category [name] out of [section]'s lists, or ([on] false) brings it back. */
    fun hide(section: LibrarySection, name: String, on: Boolean): PlaylistMarks = copy(hidden = hidden.with(section.kind, name, on))

    override fun toString() = "[playlist favourites and history]"

    companion object {
        const val MAX_RECENT = 20
        const val MAX_PROGRESS = 500
        internal val KEY = Regex("[0-9a-f]{64}:[0-9]{1,9}")

        /**
         * Each entry's key: a SHA-256 of its provider key, or else of its address (the Android rule), with the
         * occurrence number for repeats. Entries with neither cannot be marked. The keys hold no readable address.
         */
        fun keysOf(entries: List<PlaylistEntry>): Map<PlaylistEntry, String> {
            val digest = MessageDigest.getInstance("SHA-256")
            val seen = HashMap<String, Int>()
            val keys = IdentityHashMap<PlaylistEntry, String>(entries.size)
            for (entry in entries) {
                val identity = entry.providerKey?.let { "provider:$it" } ?: entry.address?.let { "locator:${it.reveal()}" } ?: continue
                val hash = digest.digest(identity.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
                val occurrence = seen.getOrDefault(hash, 0)
                seen[hash] = occurrence + 1
                keys[entry] = "$hash:$occurrence"
            }
            return keys
        }
    }
}

/** The favourite entries of [entries], in playlist order. */
fun favouritesIn(entries: List<PlaylistEntry>, keys: Map<PlaylistEntry, String>, marks: PlaylistMarks): List<PlaylistEntry> =
    entries.filter { keys[it] in marks.favourites }

/** The recently watched entries of [entries], newest first; ones no longer in the playlist are left out. */
fun recentIn(entries: List<PlaylistEntry>, keys: Map<PlaylistEntry, String>, marks: PlaylistMarks): List<PlaylistEntry> {
    val byKey = HashMap<String, PlaylistEntry>(keys.size)
    for (entry in entries) keys[entry]?.let { byKey[it] = entry }
    return marks.recent.mapNotNull(byKey::get)
}

private val VOD_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "m4v", "webm", "wmv", "flv", "mpg", "mpeg", "3gp", "ogv")

/**
 * Whether the app keeps where [entry] stopped. Android keeps it for films and episodes. Plain M3U playlists do not say
 * what an item is, so on Windows an item also counts when its address looks like a film or episode: a `/movie/` or
 * `/series/` path, as server playlists use, or a video file name. Live channels never count. The player also reports
 * only streams that can seek and have a length.
 */
fun tracksProgress(entry: PlaylistEntry): Boolean = when (entry.channel.kind) {
    ContentKind.MOVIE, ContentKind.EPISODE -> true
    ContentKind.UNKNOWN -> entry.address?.reveal()?.let { address ->
        val path = runCatching { java.net.URI(address).path }.getOrNull().orEmpty()
        val segments = path.split('/')
        "movie" in segments || "series" in segments || path.substringAfterLast('/').substringAfterLast('.', "").lowercase() in VOD_EXTENSIONS
    } == true
    else -> false
}

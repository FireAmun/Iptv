package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.PlaylistEntry
import java.security.MessageDigest
import java.util.IdentityHashMap

/**
 * A saved playlist's favourites and recently watched channels, as keys from [keysOf]. Keys follow the Android app's
 * rule for a channel's identity, so both survive refreshing the playlist. Recently watched is newest first.
 */
data class PlaylistMarks(val favourites: Set<String> = emptySet(), val recent: List<String> = emptyList()) {
    fun favourite(key: String, on: Boolean): PlaylistMarks = when {
        on && key !in favourites -> copy(favourites = favourites + key)
        !on && key in favourites -> copy(favourites = favourites - key)
        else -> this
    }

    fun watched(key: String): PlaylistMarks = copy(recent = (listOf(key) + recent.filter { it != key }).take(MAX_RECENT))
    fun forgetRecent(): PlaylistMarks = copy(recent = emptyList())

    override fun toString() = "[playlist favourites and history]"

    companion object {
        const val MAX_RECENT = 20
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

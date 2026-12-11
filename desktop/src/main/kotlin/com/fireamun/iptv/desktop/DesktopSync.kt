package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.SourceSpec
import com.fireamun.iptv.core.data.SyncKeys
import com.fireamun.iptv.core.data.WatchProgress
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.remote.RemoteSync
import com.fireamun.iptv.core.remote.SyncBatch
import com.fireamun.iptv.core.remote.SyncedFavourite
import com.fireamun.iptv.core.remote.SyncedProgress
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest

/**
 * Favourites and Continue Watching shared with a paired phone, as the Android TV shares them. An item matches when both
 * devices have the same playlist: the same server and user name for a server login, otherwise the same stream link
 * ([SyncKeys], the Android rule). The newer change wins on both sides. A phone's change is applied through [apply]
 * (set while the library shows, so the screen changes at once), or straight to [saved] otherwise.
 */
class DesktopSync(private val saved: SavedPlaylists) : RemoteSync {
    /** Changes the marks of saved playlist `id`; the library sets it to its own way of changing them. */
    @Volatile var apply: suspend (String, (PlaylistMarks) -> PlaylistMarks) -> Unit = { id, change -> saved.updateMarks(id, change) }

    override val changes: StateFlow<Long> get() = saved.marksChanges

    /**
     * One saved playlist's items by key: the shared key of each entry (by the part of the PC's key before its occurrence
     * number) and back, with how many entries share it and what kind they are.
     */
    private class Index(val shared: Map<String, String>, val local: Map<String, List<String>>, val occurrences: Map<String, Int>,
        val series: Set<String>, val playable: Set<String>)

    // Kept for the playlists seen last, until a playlist is saved again; the largest playlists are big.
    private val indexes = object : LinkedHashMap<String, Pair<Long, Index>>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, Index>>?) = size > CACHED_PLAYLISTS
    }

    private suspend fun index(source: SavedPlaylists.SyncSource): Index? {
        synchronized(indexes) { indexes[source.id]?.takeIf { it.first == source.savedAtMillis }?.let { return it.second } }
        val entries = saved.entriesOf(source.id) ?: return null
        val spec = specOf(source.origin)
        val digest = MessageDigest.getInstance("SHA-256")
        val shared = HashMap<String, String>(); val local = HashMap<String, MutableList<String>>(); val occurrences = HashMap<String, Int>()
        val series = HashSet<String>(); val playable = HashSet<String>()
        for (entry in entries) {
            val hash = PlaylistMarks.hashOf(entry, digest) ?: continue
            occurrences[hash] = (occurrences[hash] ?: 0) + 1
            if (entry.channel.kind == ContentKind.SERIES) series += hash
            if (tracksProgress(entry)) playable += hash
            if (hash in shared) continue
            val key = SyncKeys.forItem(spec, entry.providerKey, entry.address) ?: continue
            shared[hash] = key
            local.getOrPut(key) { ArrayList(1) } += hash
        }
        val index = Index(shared, local, occurrences, series, playable)
        synchronized(indexes) { indexes[source.id] = source.savedAtMillis to index }
        return index
    }

    override suspend fun changesAfter(cursor: Long): Pair<SyncBatch, Long> {
        val (next, touched) = saved.touchedAfter(cursor)
        val favourites = ArrayList<SyncedFavourite>(); val progress = ArrayList<SyncedProgress>()
        for (source in saved.syncSources()) {
            val marks = source.marks
            val wanted = touched?.filter { it.id == source.id }
            if (wanted != null && wanted.isEmpty()) continue
            val index = index(source) ?: continue
            fun shared(key: String) = index.shared[key.substringBefore(':')]
            val favouriteKeys = wanted?.filter { it.favourite }?.map { it.key } ?: (marks.favourites + marks.changedAt.keys)
            for (key in favouriteKeys.toSet()) {
                val on = key in marks.favourites
                // A favourite from before sync kept no time: it counts as the oldest change.
                val at = marks.changedAt[key] ?: if (on) 0L else continue
                shared(key)?.let { favourites += SyncedFavourite(it, on, at) }
            }
            val progressKeys = wanted?.filterNot { it.favourite }?.map { it.key } ?: marks.progress.keys
            for (key in progressKeys.toSet()) {
                val value = marks.progress[key] ?: continue
                val episode = marks.episodes[key]
                // The phone drops a connection whose sync it cannot read, so values it would refuse are never sent.
                if (value.positionMs > MAX_POSITION_MS || (value.durationMs ?: 1) > MAX_POSITION_MS) continue
                progress += if (episode != null) {
                    val series = shared(episode.series) ?: continue
                    if (!EPISODE_NUMBER.matches(episode.providerKey)) continue
                    SyncedProgress(series, value.positionMs, value.durationMs, value.completed, value.watchedAtMs, episode.providerKey,
                        episode.title?.take(EPISODE_TITLE), episode.season?.takeIf { it in 0..MAX_NUMBER }, episode.episode?.takeIf { it in 0..MAX_NUMBER })
                } else {
                    val shared = shared(key) ?: continue
                    SyncedProgress(shared, value.positionMs, value.durationMs, value.completed, value.watchedAtMs)
                }
            }
        }
        // Repeats across playlists keep the newest; a first exchange sends the newest few, as on Android.
        val newestFavourites = favourites.groupBy { it.key }.values.map { same -> same.maxBy { it.changedAtMs } }
            .sortedByDescending { it.changedAtMs }.take(MAX_FAVOURITES)
        val newestProgress = progress.groupBy { it.key to it.episodeKey }.values.map { same -> same.maxBy { it.watchedAtMs } }
            .sortedByDescending { it.watchedAtMs }.take(MAX_PROGRESS)
        return SyncBatch(newestFavourites, newestProgress) to next
    }

    override suspend fun receive(batch: SyncBatch) {
        if (batch.isEmpty) return
        for (source in saved.syncSources()) {
            val index = index(source) ?: continue
            fun local(shared: String, wanted: Set<String>? = null): List<String> = index.local[shared].orEmpty()
                .filter { wanted == null || it in wanted }
                .flatMap { hash -> List(index.occurrences[hash] ?: 1) { "$hash:$it" } }
            val favourites = batch.favourites.mapNotNull { change -> local(change.key).takeIf { it.isNotEmpty() }?.let { change to it } }
            // Oldest first, so the newest watched series ends up first in Recently watched.
            val progress = ArrayList<(PlaylistMarks) -> PlaylistMarks>()
            for (change in batch.progress.sortedBy { it.watchedAtMs }) {
                val value = runCatching { WatchProgress(change.positionMs, change.durationMs, change.completed, change.watchedAtMs) }.getOrNull() ?: continue
                val episodeKey = change.episodeKey
                if (episodeKey == null) {
                    val keys = local(change.key, index.playable).takeIf { it.isNotEmpty() } ?: continue
                    progress += { marks -> keys.fold(marks) { m, key -> m.syncedProgress(key, value) } }
                } else {
                    val series = local(change.key, index.series).firstOrNull() ?: continue
                    val key = PlaylistMarks.episodeKey(episodeKey)
                    val ref = EpisodeRef(series, episodeKey, change.episodeTitle, change.season, change.episode)
                    progress += { marks ->
                        val next = marks.syncedProgress(key, value, ref)
                        // The series shows in Continue Watching on the Series page, as one watched here does: first when
                        // nothing was watched here since, otherwise after what was.
                        val newest = marks.progress.values.maxOfOrNull { it.watchedAtMs } ?: 0
                        when {
                            next === marks -> marks
                            value.watchedAtMs >= newest -> next.watched(series)
                            series in next.recent -> next
                            else -> next.copy(recent = (next.recent + series).take(PlaylistMarks.MAX_RECENT))
                        }
                    }
                }
            }
            if (favourites.isEmpty() && progress.isEmpty()) continue
            apply(source.id) { start ->
                val withFavourites = favourites.fold(start) { marks, (change, keys) -> marks.syncedFavourite(keys, change.favourite, change.changedAtMs) }
                progress.fold(withFavourites) { marks, change -> change(marks) }
            }
        }
    }

    companion object {
        // Enough for every saved playlist most people have, so a phone's changes do not read them all again each time.
        private const val CACHED_PLAYLISTS = 8
        private const val MAX_FAVOURITES = 2_000
        private const val MAX_PROGRESS = 300
        private const val EPISODE_TITLE = 512
        private const val MAX_NUMBER = 100_000
        private const val MAX_POSITION_MS = 1_000L * 60 * 60 * 24 * 30
        private val EPISODE_NUMBER = Regex("EPISODE:[1-9][0-9]{0,18}")

        /** The Android app's description of where a playlist came from, which shared keys are made from. */
        internal fun specOf(origin: PlaylistOrigin): SourceSpec = when (origin) {
            is PlaylistOrigin.Web -> SourceSpec.url(origin.address)
            is PlaylistOrigin.LocalFile -> SourceSpec.file()
            // The name does not take part in the key; any valid one does.
            is PlaylistOrigin.Server -> SourceSpec.xtream("Server", origin.connection)
        }
    }
}

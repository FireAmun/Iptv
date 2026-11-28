package com.fireamun.iptv.prototype

import com.fireamun.iptv.core.data.EpisodeNeed
import com.fireamun.iptv.core.data.EpisodeSnapshot
import com.fireamun.iptv.core.data.EpisodeSync
import com.fireamun.iptv.core.data.FavouriteSync
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.ProgressSync
import com.fireamun.iptv.core.data.SyncPersistence
import com.fireamun.iptv.core.data.SyncSnapshot
import com.fireamun.iptv.core.data.WatchProgress
import com.fireamun.iptv.core.data.XtreamConnection
import com.fireamun.iptv.core.data.XtreamLoader
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.remote.RemoteSync
import com.fireamun.iptv.core.remote.SyncBatch
import com.fireamun.iptv.core.remote.SyncedFavourite
import com.fireamun.iptv.core.remote.SyncedProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Connects the phone remote's sync messages to this device's favourites and Continue Watching. Items in a category
 * locked by parental controls never leave the device. [applied] runs after a received change altered something here,
 * so open screens can reload; its argument is true when a favourite changed, not only a watch position.
 */
class RemoteLibrarySync(
    private val store: SyncPersistence,
    private val locks: (String) -> CategoryLocks,
    private val scope: CoroutineScope,
    private val applied: (favourites: Boolean) -> Unit,
    private val loadEpisodes: suspend (XtreamConnection, Long) -> List<PlaylistEntry> = XtreamLoader()::episodes,
) : RemoteSync {
    override val changes: StateFlow<Long> get() = store.localChanges

    // Series whose episode list is being fetched, so a repeated batch does not fetch it twice.
    private val lookingUp = HashSet<Pair<String, Long>>()
    private val lookups = Semaphore(LOOKUPS_AT_ONCE)

    override suspend fun changesAfter(cursor: Long): Pair<SyncBatch, Long> {
        val known = HashMap<String, CategoryLocks>()
        val changes = store.syncChanges(cursor) { item -> !known.getOrPut(item.sourceId) { locks(item.sourceId) }.blocks(item.kind, item.group) }
        val snapshot = changes.snapshot
        val batch = SyncBatch(
            snapshot.favourites.map { SyncedFavourite(it.key, it.favourite, it.changedAtMs) },
            snapshot.progress.map { item ->
                SyncedProgress(item.key, item.progress.positionMs, item.progress.durationMs, item.progress.completed, item.progress.watchedAtMs,
                    item.episode?.providerKey, item.episode?.title, item.episode?.season, item.episode?.episode)
            },
        )
        return batch to changes.cursor
    }

    override suspend fun receive(batch: SyncBatch) {
        // A value this app would not accept from its own screens is dropped rather than failing the whole batch.
        val snapshot = SyncSnapshot(
            batch.favourites.mapNotNull { runCatching { FavouriteSync(it.key, it.favourite, it.changedAtMs) }.getOrNull() },
            batch.progress.mapNotNull { item ->
                runCatching {
                    val episode = item.episodeKey?.let { EpisodeSync(it, item.episodeTitle, item.season, item.episode) }
                    ProgressSync(item.key, episode, WatchProgress(item.positionMs, item.durationMs, item.completed, item.watchedAtMs))
                }.getOrNull()
            },
        )
        if (snapshot.isEmpty) return
        val result = store.applySync(snapshot)
        if (result.changed) applied(result.favouritesChanged)
        if (result.needsEpisodes.isNotEmpty()) lookUp(result.needsEpisodes)
    }

    /** Finds links for episodes this device has never opened; one request per series, a few series at a time. */
    private fun lookUp(needs: List<EpisodeNeed>) {
        val bySeries = needs.groupBy { it.sourceId to it.seriesId }
        for ((series, wanted) in bySeries.entries.take(MAX_SERIES_PER_BATCH)) {
            if (!synchronized(lookingUp) { lookingUp.add(series) }) continue
            scope.launch {
                try {
                    lookups.withPermit {
                        val episodes = loadEpisodes(wanted.first().connection, series.second)
                        var changed = false
                        for (need in wanted) {
                            val episode = need.change.episode ?: continue
                            val entry = episodes.firstOrNull { it.providerKey == episode.providerKey } ?: continue
                            val address = entry.address ?: continue
                            val found = runCatching {
                                EpisodeSnapshot(episode.providerKey, entry.channel.title, entry.channel.season, entry.channel.episode, address)
                            }.getOrNull() ?: continue
                            if (store.applyEpisode(need, found)) changed = true
                        }
                        if (changed) applied(false)
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                // The server may be offline or the series gone; this episode simply stays on the other device.
                catch (_: Exception) { }
                finally { synchronized(lookingUp) { lookingUp.remove(series) } }
            }
        }
    }

    private companion object {
        const val LOOKUPS_AT_ONCE = 2
        const val MAX_SERIES_PER_BATCH = 20
    }
}

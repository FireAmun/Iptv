package com.fireamun.iptv.prototype

import com.fireamun.iptv.core.data.*
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.remote.SyncBatch
import com.fireamun.iptv.core.remote.SyncedFavourite
import com.fireamun.iptv.core.remote.SyncedProgress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class RemoteLibrarySyncTest {
    private val key = "a".repeat(64)
    private val connection = XtreamConnection.create("https://xtream.example.invalid", "family", "secret")!!

    private class FakeStore(val outgoing: SyncSnapshot = SyncSnapshot(), val result: (SyncSnapshot) -> SyncApplied = { SyncApplied(false) }) : SyncPersistence {
        override val localChanges: StateFlow<Long> = MutableStateFlow(3)
        val shared = ArrayList<SyncItemInfo>()
        val received = ArrayList<SyncSnapshot>()
        val episodes = ArrayList<EpisodeSnapshot>()
        override suspend fun syncChanges(after: Long, share: (SyncItemInfo) -> Boolean): SyncChanges {
            val items = listOf(SyncItemInfo("one", ContentKind.MOVIE, "Films"), SyncItemInfo("one", ContentKind.MOVIE, "Adults"))
            shared += items.filter(share)
            return SyncChanges(outgoing, 9)
        }
        override suspend fun applySync(snapshot: SyncSnapshot): SyncApplied { received += snapshot; return result(snapshot) }
        override suspend fun applyEpisode(need: EpisodeNeed, snapshot: EpisodeSnapshot): Boolean { episodes += snapshot; return true }
    }

    @Test fun lockedItemsStayHereAndChangesAreMappedBothWays() = runTest {
        val store = FakeStore(SyncSnapshot(listOf(FavouriteSync(key, true, 5)),
            listOf(ProgressSync(key, EpisodeSync("EPISODE:3", "Pilot", 1, 2), WatchProgress(10, 100, false, 7)))))
        val sync = RemoteLibrarySync(store, { CategoryLocks().with(ContentKind.MOVIE, "Adults", true) }, this, {})
        val (batch, cursor) = sync.changesAfter(0)
        assertEquals(9L, cursor)
        assertEquals(listOf("Films"), store.shared.map { it.group })
        assertEquals(SyncedFavourite(key, true, 5), batch.favourites.single())
        val progress = batch.progress.single()
        assertEquals("EPISODE:3", progress.episodeKey); assertEquals("Pilot", progress.episodeTitle); assertEquals(7L, progress.watchedAtMs)
    }

    @Test fun valuesThisAppWouldRefuseAreDroppedNotTheWholeBatch() = runTest {
        var reloads = ArrayList<Boolean>()
        val store = FakeStore(result = { SyncApplied(true, favouritesChanged = true) })
        val sync = RemoteLibrarySync(store, { CategoryLocks() }, this, { reloads += it })
        sync.receive(SyncBatch(listOf(SyncedFavourite(key, true, 5), SyncedFavourite("bad", true, 5)),
            listOf(SyncedProgress(key, 10, 0, false, 7), SyncedProgress(key, 10, 100, false, 8))))
        val applied = store.received.single()
        assertEquals(1, applied.favourites.size)
        assertEquals("A zero duration is refused", 1, applied.progress.size)
        assertEquals(listOf(true), reloads)
        sync.receive(SyncBatch(listOf(SyncedFavourite("bad", true, 5))))
        assertEquals("Nothing valid is not applied", 1, store.received.size)
    }

    @Test fun missingEpisodesAreLookedUpOncePerSeries() = runTest {
        val change = ProgressSync(key, EpisodeSync("EPISODE:31", "Pilot", 1, 1), WatchProgress(10, 100, false, 7))
        val other = change.copy(episode = EpisodeSync("EPISODE:32", null, 1, 2))
        val needs = listOf(EpisodeNeed("one", 4, 7, connection, change), EpisodeNeed("one", 4, 7, connection, other))
        val store = FakeStore(result = { SyncApplied(false, needs) })
        val gate = CompletableDeferred<Unit>()
        var requests = 0
        val reloads = ArrayList<Boolean>()
        val lookups = TestScope(StandardTestDispatcher(testScheduler))
        val sync = RemoteLibrarySync(store, { CategoryLocks() }, lookups, { reloads += it }) { _, series ->
            requests++; assertEquals(7L, series); gate.await()
            listOf(31L, 33L).map { id ->
                PlaylistEntry(Channel(0, "Episode $id", null, ContentKind.EPISODE, 1, id.toInt()), MediaAddress.parse("https://example.invalid/series/$id.mp4"), 7, "EPISODE:$id")
            }
        }
        sync.receive(SyncBatch(progress = listOf(SyncedProgress(key, 10, 100, false, 7, "EPISODE:31"))))
        sync.receive(SyncBatch(progress = listOf(SyncedProgress(key, 10, 100, false, 7, "EPISODE:31"))))
        lookups.advanceUntilIdle()
        assertEquals("A series already being looked up is not fetched again", 1, requests)
        gate.complete(Unit)
        lookups.advanceUntilIdle()
        assertEquals("Only the episode the server still lists is saved", listOf("EPISODE:31"), store.episodes.map { it.providerKey })
        assertEquals("Episode 31", store.episodes.single().title)
        assertEquals(listOf(false), reloads)
    }
}

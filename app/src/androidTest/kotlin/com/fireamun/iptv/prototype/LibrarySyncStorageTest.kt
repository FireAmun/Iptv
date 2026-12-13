package com.fireamun.iptv.prototype

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fireamun.iptv.core.data.*
import com.fireamun.iptv.core.model.*
import com.fireamun.iptv.core.storage.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Two libraries on one emulator stand in for the TV and the phone: what one shares, the other applies by the newer change. */
@RunWith(AndroidJUnit4::class)
class LibrarySyncStorageTest {
    @get:Rule val diagnostics = TestDiagnostics()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val everything: (SyncItemInfo) -> Boolean = { true }

    private var tvDatabase = ""
    private fun pair(test: suspend (RoomLibraryStore, RoomLibraryStore) -> Unit) = runBlocking {
        val names = listOf("sync-tv-${UUID.randomUUID()}.db", "sync-phone-${UUID.randomUUID()}.db")
        val protectors = names.map { KeystoreEnvelope("iptv.test.$it") }
        tvDatabase = names[0]
        val stores = names.zip(protectors).map { (name, protector) -> RoomLibraryStore.open(context, name, protector) }
        try { test(stores[0], stores[1]) }
        finally { stores.forEach { it.close() }; names.forEach(context::deleteDatabase); protectors.forEach { it.clear() } }
    }
    private fun link(path: String) = MediaAddress.parse("https://example.invalid/$path")!!
    private fun entry(title: String, kind: ContentKind, group: String? = null, address: MediaAddress? = link(title.lowercase().replace(' ', '-')),
        seriesId: Long? = null, key: String? = null) = PlaylistEntry(Channel(0, title, group, kind), address, seriesId, key)
    private val fileList = listOf(entry("Sync movie", ContentKind.MOVIE, "Films"), entry("Locked movie", ContentKind.MOVIE, "Adults"), entry("Sync channel", ContentKind.LIVE, "News"))
    private fun login(password: String) = SourceSpec.xtream("Home", XtreamConnection.create("https://xtream.example.invalid", "family", password)!!)
    private val serverList = listOf(
        entry("Server movie", ContentKind.MOVIE, "Films", link("movie/5.mp4"), key = "MOVIE:5"),
        entry("Server series", ContentKind.SERIES, "Shows", null, seriesId = 7, key = "SERIES:7"),
    )

    private suspend fun RoomLibraryStore.idOf(sourceId: String, title: String): Int {
        val session = openSession()!!
        return page(BrowseRequest(sourceId, session.generation, query = title), 0, 60).items.single { it.title == title }.id
    }
    private suspend fun RoomLibraryStore.favourite(sourceId: String, title: String, on: Boolean) =
        setFavourite(sourceId, openSession()!!.generation, idOf(sourceId, title), on)
    private suspend fun RoomLibraryStore.favourites(sourceId: String): List<String?> =
        page(BrowseRequest(sourceId, openSession()!!.generation, favouritesOnly = true), 0, 60).items.map { it.title }

    @Test fun favouritesTravelAndTheNewestAddOrRemoveWins() = pair { tv, phone ->
        val tvSource = tv.save(SourceSpec.file(), fileList).sourceId!!
        val phoneSource = phone.save(SourceSpec.url(link("list.m3u")), fileList.reversed()).sourceId!!
        tv.favourite(tvSource, "Sync movie", true)
        tv.favourite(tvSource, "Sync channel", true)
        val first = tv.syncChanges(0, everything)
        assertEquals(2, first.snapshot.favourites.size)
        assertTrue(phone.applySync(first.snapshot).changed)
        assertEquals(setOf("Sync movie", "Sync channel"), phone.favourites(phoneSource).toSet())
        assertFalse("The same changes again change nothing", phone.applySync(first.snapshot).changed)

        // A later removal on the phone reaches the TV through the phone's own cursor.
        val phoneStart = phone.syncChanges(0, everything).cursor
        phone.favourite(phoneSource, "Sync channel", false)
        val removal = phone.syncChanges(phoneStart, everything)
        assertEquals(listOf(false), removal.snapshot.favourites.map { it.favourite })
        assertTrue(tv.applySync(removal.snapshot).favouritesChanged)
        assertEquals(listOf("Sync movie"), tv.favourites(tvSource))
        assertTrue("Nothing changed after the last cursor", phone.syncChanges(removal.cursor, everything).snapshot.isEmpty)

        // An older change from elsewhere loses to the newer one already here.
        val stale = SyncSnapshot(removal.snapshot.favourites.map { it.copy(favourite = true, changedAtMs = 1) })
        assertFalse(tv.applySync(stale).changed)
        assertEquals(listOf("Sync movie"), tv.favourites(tvSource))
        val newer = SyncSnapshot(removal.snapshot.favourites.map { it.copy(favourite = true, changedAtMs = System.currentTimeMillis() + 60_000) })
        assertTrue(tv.applySync(newer).changed)
        assertEquals(setOf("Sync movie", "Sync channel"), tv.favourites(tvSource).toSet())
    }

    @Test fun lockedCategoriesStayOnTheDeviceAndKeysRevealNothing() = pair { tv, phone ->
        val tvSource = tv.save(SourceSpec.file(), fileList).sourceId!!
        phone.save(SourceSpec.file(), fileList)
        tv.favourite(tvSource, "Sync movie", true)
        tv.favourite(tvSource, "Locked movie", true)
        val locks = CategoryLocks().with(ContentKind.MOVIE, "Adults", true)
        val shared = tv.syncChanges(0) { !locks.blocks(it.kind, it.group) }.snapshot
        assertEquals(1, shared.favourites.size)
        assertEquals(SyncKeys.forItem(SourceSpec.file(), null, link("sync-movie")), shared.favourites.single().key)
        assertEquals(2, tv.syncChanges(0, everything).snapshot.favourites.size)
        val phoneSource = phone.openSession()!!.sourceId!!
        phone.applySync(shared)
        assertEquals(listOf("Sync movie"), phone.favourites(phoneSource))
        // Stored keys are sealed with each playlist's key, so the database alone cannot tell which item is which.
        SQLiteDatabase.openDatabase(context.getDatabasePath(tvDatabase).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT syncKey FROM item_identities", null).use { cursor ->
                var rows = 0
                while (cursor.moveToNext()) { rows++; assertNotEquals(shared.favourites.single().key, cursor.getString(0)) }
                assertEquals(3, rows)
            }
        }
    }

    @Test fun moviePositionsFollowTheNewestWatchAndEpisodesAreLookedUp() = pair { tv, phone ->
        val tvSource = tv.save(login("tv-password"), serverList).sourceId!!
        val phoneSource = phone.save(login("phone-password"), serverList.reversed()).sourceId!!
        val tvMovie = ProgressTarget(tvSource, tv.idOf(tvSource, "Server movie"), ContentKind.MOVIE)
        val tvEpisode = ProgressTarget(tvSource, tv.idOf(tvSource, "Server series"), ContentKind.EPISODE, "EPISODE:31")
        tv.save(tvMovie, WatchProgress(12_000, 60_000, false, 1_000))
        tv.save(tvEpisode, WatchProgress(20_000, 60_000, false, 2_000), EpisodeSnapshot("EPISODE:31", "Pilot", 1, 1, link("series/31.mp4")))

        val shared = tv.syncChanges(0, everything).snapshot
        assertEquals(2, shared.progress.size)
        val sentEpisode = shared.progress.single { it.episode != null }.episode!!
        assertEquals("EPISODE:31", sentEpisode.providerKey)
        val applied = phone.applySync(shared)
        assertTrue(applied.changed)
        val phoneMovie = ProgressTarget(phoneSource, phone.idOf(phoneSource, "Server movie"), ContentKind.MOVIE)
        assertEquals(12_000L, phone.read(phoneMovie)!!.progress.positionMs)

        // The phone never opened the episode, so it is told to look up its own link for it.
        val need = applied.needsEpisodes.single()
        assertEquals(7L, need.seriesId)
        assertTrue(phone.applyEpisode(need, EpisodeSnapshot("EPISODE:31", "Pilot", 1, 1, link("series/phone/31.mp4"))))
        val recent = phone.recent(phoneSource, ContentKind.EPISODE).single()
        assertEquals(20_000L, phone.read(recent.reference)!!.progress.positionMs)
        assertEquals("Pilot", recent.title)
        assertEquals("https://example.invalid/series/phone/31.mp4", phone.read(recent.reference)!!.snapshot!!.address.reveal())

        // A newer watch on the phone is kept; an older one sent again changes nothing.
        phone.save(phoneMovie, WatchProgress(40_000, 60_000, false, 5_000))
        assertFalse(phone.applySync(shared).changed)
        assertEquals(40_000L, phone.read(phoneMovie)!!.progress.positionMs)
        val back = phone.syncChanges(0, everything).snapshot
        assertTrue(tv.applySync(back).changed)
        assertEquals(40_000L, tv.read(tvMovie)!!.progress.positionMs)
        assertEquals("The TV keeps its own episode link", "https://example.invalid/series/31.mp4", tv.read(tvEpisode)!!.snapshot!!.address.reveal())
    }

    @Test fun anotherAccountOrServerDoesNotMatch() = pair { tv, phone ->
        val tvSource = tv.save(login("same"), serverList).sourceId!!
        phone.save(SourceSpec.xtream("Home", XtreamConnection.create("https://xtream.example.invalid", "guest", "same")!!), serverList)
        tv.favourite(tvSource, "Server movie", true)
        assertFalse(phone.applySync(tv.syncChanges(0, everything).snapshot).changed)
    }

    /** One device added the account by its login, the other by its playlist link: the same films and channels match. */
    @Test fun anAccountAddedByLinkAndByLoginShareFavouritesAndPositions() = pair { tv, phone ->
        val tvSource = tv.save(login("same"), serverList).sourceId!!
        // The link names the server another way (http, a port, another option) and streams from another host; the
        // account in each stream link is what counts.
        val export = listOf(entry("Export movie", ContentKind.MOVIE, "Films", MediaAddress.parse("http://cdn.example.invalid:8080/movie/family/same/5.mkv")))
        val byLink = SourceSpec.url(MediaAddress.parse("http://xtream.example.invalid:8080/get.php?username=family&password=same&type=m3u_plus&output=mpegts")!!)
        val phoneSource = phone.save(byLink, export).sourceId!!
        tv.favourite(tvSource, "Server movie", true)
        assertTrue(phone.applySync(tv.syncChanges(0, everything).snapshot).favouritesChanged)
        assertEquals(listOf("Export movie"), phone.favourites(phoneSource))

        // And back: the phone's removal reaches the login copy.
        val start = phone.syncChanges(0, everything).cursor
        phone.favourite(phoneSource, "Export movie", false)
        assertTrue(tv.applySync(phone.syncChanges(start, everything).snapshot).favouritesChanged)
        assertEquals(emptyList<String?>(), tv.favourites(tvSource))
    }
}

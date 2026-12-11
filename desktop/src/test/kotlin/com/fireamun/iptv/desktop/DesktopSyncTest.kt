package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.SourceSpec
import com.fireamun.iptv.core.data.SyncKeys
import com.fireamun.iptv.core.data.WatchProgress
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.remote.PairOutcome
import com.fireamun.iptv.core.remote.RemoteActions
import com.fireamun.iptv.core.remote.RemoteClient
import com.fireamun.iptv.core.remote.RemoteKey
import com.fireamun.iptv.core.remote.RemoteRefusal
import com.fireamun.iptv.core.remote.RemoteSync
import com.fireamun.iptv.core.remote.SavedTv
import com.fireamun.iptv.core.remote.SyncBatch
import com.fireamun.iptv.core.remote.SyncedFavourite
import com.fireamun.iptv.core.remote.SyncedProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

/** Favourites and Continue Watching shared with a paired phone; the Android app's own client is the phone, over loopback. */
@OptIn(ExperimentalTestApi::class)
class DesktopSyncTest {
    @get:Rule val temporary = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hosts = mutableListOf<DesktopRemoteHost>()

    @After fun tearDown() { hosts.forEach { it.close() }; scope.cancel() }

    private val login = PlaylistOrigin.Server.create("http://provider.example", "viewer", "secret")!!
    private val web = PlaylistOrigin.Web(MediaAddress.parse("http://lists.example/list.m3u")!!)
    private val film = PlaylistEntry(Channel(1, "Film", "Films", ContentKind.MOVIE), MediaAddress.parse("http://provider.example/movie/viewer/secret/1.mp4"), providerKey = "MOVIE:1")
    private val show = PlaylistEntry(Channel(2, "Show", "Shows", ContentKind.SERIES), null, seriesId = 2, providerKey = "SERIES:2")
    private val news = PlaylistEntry(Channel(3, "News", "Live", ContentKind.LIVE), MediaAddress.parse("http://provider.example/live/viewer/secret/3.ts"), providerKey = "LIVE:3")
    private val clip = PlaylistEntry(Channel(1, "Clip", null), MediaAddress.parse("http://videos.example/clip.mp4"))
    private val spec = SourceSpec.xtream("Any name", login.connection)
    private fun shared(entry: PlaylistEntry, source: SourceSpec = spec) = SyncKeys.forItem(source, entry.providerKey, entry.address)!!

    /** The phone's side: what it has to share, and what the PC sent it. */
    private class Phone(initial: SyncBatch) : RemoteSync {
        val outgoing = MutableStateFlow(initial)
        val received = CopyOnWriteArrayList<SyncBatch>()
        override val changes: StateFlow<Long> = MutableStateFlow(1L)
        override suspend fun changesAfter(cursor: Long): Pair<SyncBatch, Long> = (if (cursor == 0L) outgoing.value else SyncBatch()) to 1L
        override suspend fun receive(batch: SyncBatch) { received += batch }
    }

    private object Idle : RemoteActions {
        override suspend fun perform(key: RemoteKey): RemoteRefusal? = null
    }

    private suspend fun pairedTv(sync: DesktopSync): SavedTv {
        val host = DesktopRemoteHost(temporary.newFolder(), TestProtector, preferredPort = 0, computerName = { "Test PC" }, localAddress = { "127.0.0.1" }).also { hosts += it }
        host.attach(Idle, sync)
        assertTrue(host.startPairing())
        val link = host.state.value.server.offer!!.link
        val approval = scope.async { withTimeout(10_000) { host.state.first { it.server.pending != null } }; host.approve() }
        val outcome = RemoteClient(timeoutMs = 5_000, approvalMs = 20_000).pair(link, "Test phone")
        approval.await()
        return (outcome as PairOutcome.Paired).tv
    }

    private suspend fun waitFor(what: String, condition: suspend () -> Boolean) {
        withTimeout(10_000) { while (!condition()) delay(25) }
            .also { assertTrue(what, condition()) }
    }

    @Test fun keysMatchTheAndroidAppsAndOnlyTheNewerChangeWins() {
        val keys = PlaylistMarks.keysOf(listOf(film, show))
        val filmKey = keys.getValue(film)
        val marks = PlaylistMarks().favourite(filmKey, true, at = 100)
        assertEquals(100L, marks.changedAt[filmKey])
        assertEquals("An older removal from the phone is ignored", marks, marks.syncedFavourite(listOf(filmKey), false, 50))
        val removed = marks.syncedFavourite(listOf(filmKey), false, 200)
        assertFalse(filmKey in removed.favourites)
        assertEquals("The removal is remembered with its time", 200L, removed.changedAt[filmKey])
        // A favourite from before sync has no time, so any change from the phone is newer.
        assertFalse(filmKey in PlaylistMarks(favourites = setOf(filmKey)).syncedFavourite(listOf(filmKey), false, 0).favourites)

        val watched = PlaylistMarks().progressed(filmKey, WatchProgress(5_000, 60_000, false, 300))
        assertEquals(watched, watched.syncedProgress(filmKey, WatchProgress(9_000, 60_000, false, 299)))
        assertEquals(9_000L, watched.syncedProgress(filmKey, WatchProgress(9_000, 60_000, false, 301)).progress.getValue(filmKey).positionMs)

        // The PC's episode keys come from the server's episode number alone, as its episode list makes them.
        val episode = PlaylistEntry(Channel(0, "Pilot", null, ContentKind.EPISODE, 1, 1), null, providerKey = "EPISODE:77")
        assertEquals(PlaylistMarks.keysOf(listOf(episode)).getValue(episode), PlaylistMarks.episodeKey("EPISODE:77"))
        assertEquals("A server playlist address and its login make the same keys", shared(film), shared(film, DesktopSync.specOf(
            PlaylistOrigin.Web(MediaAddress.parse("http://provider.example/get.php?username=viewer&password=secret&type=m3u_plus")!!))))
    }

    @Test fun syncDetailsAreKeptAndEarlierMarksStillOpen() {
        val keys = PlaylistMarks.keysOf(listOf(film, show))
        val marks = PlaylistMarks().favourite(keys.getValue(film), true, at = 10).favourite(keys.getValue(show), true, at = 11).favourite(keys.getValue(show), false, at = 12)
            .progressed(PlaylistMarks.episodeKey("EPISODE:5"), WatchProgress(1_500, null, false, 13), EpisodeRef(keys.getValue(show), "EPISODE:5", "Pilot", 1, 2))
        assertEquals(marks, SavedPlaylists.decodeMarks(SavedPlaylists.encodeMarks(marks)))
        // Version 3, before sync: favourites, recent, progress and hidden categories with nothing after them.
        val older = java.io.ByteArrayOutputStream().also { out ->
            java.io.DataOutputStream(out).use { output ->
                output.writeByte(3)
                fun text(value: String) { val bytes = value.toByteArray(); output.writeInt(bytes.size); output.write(bytes) }
                output.writeInt(1); text(keys.getValue(film)); output.writeInt(0); output.writeInt(0); output.writeInt(0)
            }
        }.toByteArray()
        assertEquals(PlaylistMarks(favourites = setOf(keys.getValue(film))), SavedPlaylists.decodeMarks(older))
    }

    @Test fun valuesAPhoneWouldRefuseAreNeverSent() = runBlocking {
        val folder = temporary.newFolder()
        val saved = SavedPlaylists(folder, TestProtector)
        val id = saved.save(login, listOf(film, show)).playlist.id
        val keys = PlaylistMarks.keysOf(listOf(film, show))
        saved.updateMarks(id) { marks ->
            marks.progressed(keys.getValue(film), WatchProgress(5_000, 1_000L * 60 * 60 * 24 * 40, false, 10))
                .progressed(PlaylistMarks.episodeKey("EPISODE:4"), WatchProgress(5_000, 60_000, false, 11), EpisodeRef(keys.getValue(show), "EPISODE:4", "Odd", 2_024_000, -3))
        }
        val (batch, _) = DesktopSync(saved).changesAfter(0)
        // A film longer than the phone accepts stays here; the episode goes without the numbers the phone would refuse.
        assertEquals(listOf(SyncedProgress(shared(show), 5_000, 60_000, false, 11, "EPISODE:4", "Odd", null, null).toList()), batch.progress.map { it.toList() })

        // Marks that cannot be read are replaced by the next change, even one that leaves them empty.
        java.io.File(folder, "marks-$id.bin").writeBytes(byteArrayOf(1, 2, 3))
        assertNull(saved.syncSources().singleOrNull { it.id == id })
        saved.updateMarks(id) { it.forgetRecent() }
        assertEquals(PlaylistMarks(), saved.syncSources().single { it.id == id }.marks)
    }

    private fun SyncedProgress.toList() = listOf(key, positionMs, durationMs, completed, watchedAtMs, episodeKey, episodeTitle, season, episode)

    @Test fun aPairedPhoneAndThePcShareFavouritesAndWhereThingsWereLeft() = runBlocking {
        val saved = SavedPlaylists(temporary.newFolder(), TestProtector)
        val server = saved.save(login, listOf(film, show, news)).playlist.id
        val list = saved.save(web, listOf(clip)).playlist.id
        val keys = PlaylistMarks.keysOf(listOf(film, show, news))
        val clipKey = PlaylistMarks.keysOf(listOf(clip)).getValue(clip)
        saved.updateMarks(server) { marks ->
            marks.favourite(keys.getValue(film), true, at = 1_000).favourite(keys.getValue(news), true, at = 1_100)
                .progressed(keys.getValue(film), WatchProgress(20_000, 90_000, false, 2_000))
                .progressed(PlaylistMarks.episodeKey("EPISODE:9"), WatchProgress(30_000, 50_000, false, 2_100), EpisodeRef(keys.getValue(show), "EPISODE:9", "Second", 1, 2))
        }
        saved.updateMarks(list) { it.progressed(clipKey, WatchProgress(4_000, 10_000, false, 2_200)) }

        val sync = DesktopSync(saved)
        val tv = pairedTv(sync)
        val webSpec = DesktopSync.specOf(web)
        val phone = Phone(SyncBatch(
            favourites = listOf(
                SyncedFavourite(shared(film), false, 900), // older than the PC's own: ignored
                SyncedFavourite(shared(show), true, 3_000),
                SyncedFavourite(shared(news), false, 3_100),
                SyncedFavourite("a".repeat(64), true, 3_200), // an item the PC does not have
            ),
            progress = listOf(
                SyncedProgress(shared(clip, webSpec), 6_000, 10_000, false, 3_300),
                SyncedProgress(shared(show), 12_000, 48_000, false, 3_400, "EPISODE:10", "Third", 1, 3),
                SyncedProgress(shared(film), 1_000, 90_000, false, 1_500), // watched earlier than on the PC: ignored
            ),
        ))
        val session = RemoteClient(timeoutMs = 5_000, approvalMs = 20_000).connect(tv, scope, phone)
        session.use {
            // On connecting the PC sends everything it has, under the keys the Android app makes.
            waitFor("the PC's favourites and positions reach the phone") { phone.received.any { it.progress.size >= 3 } }
            val first = phone.received.first { it.progress.size >= 3 }
            assertEquals(setOf(SyncedFavourite(shared(film), true, 1_000), SyncedFavourite(shared(news), true, 1_100)), first.favourites.toSet())
            assertEquals(20_000L, first.progress.single { it.key == shared(film) }.positionMs)
            assertEquals(4_000L, first.progress.single { it.key == shared(clip, webSpec) }.positionMs)
            val episode = first.progress.single { it.key == shared(show) }
            assertEquals(listOf("EPISODE:9", "Second", 1, 2, 30_000L), listOf(episode.episodeKey, episode.episodeTitle, episode.season, episode.episode, episode.positionMs))

            // The phone's newer changes arrive on the PC; older ones do not undo the PC's.
            waitFor("the phone's changes are applied") { saved.syncSources().single { it.id == server }.marks.favourites.contains(keys.getValue(show)) }
            val serverMarks = saved.syncSources().single { it.id == server }.marks
            assertEquals(setOf(keys.getValue(film), keys.getValue(show)), serverMarks.favourites)
            assertEquals(3_100L, serverMarks.changedAt[keys.getValue(news)])
            assertEquals(20_000L, serverMarks.progress.getValue(keys.getValue(film)).positionMs)
            val third = PlaylistMarks.episodeKey("EPISODE:10")
            assertEquals(12_000L, serverMarks.progress.getValue(third).positionMs)
            assertEquals(EpisodeRef(keys.getValue(show), "EPISODE:10", "Third", 1, 3), serverMarks.episodes[third])
            assertEquals("The series is in Continue Watching", keys.getValue(show), serverMarks.recent.first())
            waitFor("the playlist without the series gets its own position") { saved.syncSources().single { it.id == list }.marks.progress[clipKey]?.positionMs == 6_000L }

            // What the phone changed comes back once, as on Android; the phone keeps its own, which is as new.
            waitFor("the applied changes are shared again") { phone.received.any { batch -> batch.favourites.any { it.key == shared(show) } } }
            // A change made on the PC afterwards goes to the phone on its own.
            phone.received.clear()
            saved.updateMarks(server) { it.favourite(keys.getValue(film), false, at = 5_000) }
            waitFor("the PC's later change reaches the phone") { phone.received.any { batch -> batch.favourites.any { it.key == shared(film) && !it.favourite } } }
            val later = phone.received.first { batch -> batch.favourites.any { it.key == shared(film) } }
            assertEquals(listOf(SyncedFavourite(shared(film), false, 5_000)), later.favourites)
            assertTrue("Nothing else is sent again", later.progress.isEmpty())
        }
        assertNull(saved.syncSources().single { it.id == server }.marks.progress[PlaylistMarks.episodeKey("EPISODE:11")])
    }

    @Test fun aPhonesFavouriteShowsOnTheScreenAndAClickHereReachesThePhone() = runDesktopComposeUiTest(width = 1100, height = 900) {
        val file = temporary.newFile("Family.m3u").apply {
            writeText("#EXTM3U\n#EXTINF:-1 group-title=\"News\",News One\nhttps://example.invalid/news\n#EXTINF:-1 group-title=\"Sport\",Sport Live\nhttps://example.invalid/sport\n")
        }
        val host = DesktopRemoteHost(temporary.newFolder(), TestProtector, preferredPort = 0, computerName = { "Test PC" }, localAddress = { "127.0.0.1" }).also { hosts += it }
        setContent {
            MaterialTheme { DesktopApp(settings = remember { DesktopSettings(file = null) }, saved = remember { SavedPlaylists(temporary.newFolder(), TestProtector) },
                openFile = { file.path }, remote = host, player = { _, _, _, _ -> }) }
        }
        onNodeWithTag("choose_file").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("favourite_toggle").fetchSemanticsNodes().size == 2 }
        val sport = SyncKeys.forItem(SourceSpec.file(), null, MediaAddress.parse("https://example.invalid/sport"))!!
        val news = SyncKeys.forItem(SourceSpec.file(), null, MediaAddress.parse("https://example.invalid/news"))!!
        val phone = Phone(SyncBatch(favourites = listOf(SyncedFavourite(sport, true, System.currentTimeMillis()))))
        val session = runBlocking {
            assertTrue(host.startPairing())
            val link = host.state.value.server.offer!!.link
            val approval = scope.async { withTimeout(10_000) { host.state.first { it.server.pending != null } }; host.approve() }
            val tv = (RemoteClient(timeoutMs = 5_000, approvalMs = 20_000).pair(link, "Test phone") as PairOutcome.Paired).tv
            approval.await()
            RemoteClient(timeoutMs = 5_000, approvalMs = 20_000).connect(tv, scope, phone)
        }
        session.use {
            waitUntil(timeoutMillis = 10_000) {
                onAllNodesWithTag("favourite_toggle").fetchSemanticsNodes().count { node ->
                    node.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { emptyList() }.contains("Remove from favourites")
                } == 1
            }
            onAllNodesWithTag("favourite_toggle")[1].assertContentDescriptionEquals("Remove from favourites")
            onAllNodesWithTag("favourite_toggle")[0].assertContentDescriptionEquals("Add to favourites").performClick()
            waitUntil(timeoutMillis = 10_000) { phone.received.any { batch -> batch.favourites.any { it.key == news && it.favourite } } }
        }
    }
}

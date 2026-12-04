package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.model.SourceKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.GeneralSecurityException

/** Stands in for DPAPI where a test is about the store's own logic: reversible, but bound to its context. */
internal object TestProtector : SecretProtector {
    override fun seal(plain: ByteArray, context: String) = "test:$context:".toByteArray() + plain
    override fun open(sealed: ByteArray, context: String): ByteArray {
        val prefix = "test:$context:".toByteArray()
        if (sealed.size < prefix.size || !sealed.copyOf(prefix.size).contentEquals(prefix)) throw GeneralSecurityException("wrong context")
        return sealed.copyOfRange(prefix.size, sealed.size)
    }
}

class SavedPlaylistsTest {
    @get:Rule val temporary = TemporaryFolder()

    private val web = PlaylistOrigin.Web(MediaAddress.parse("https://provider.example/get.php?username=amar&password=secret-password&type=m3u")!!)
    private fun store(folder: File = temporary.root, protector: SecretProtector = TestProtector, now: Long = 1_000) = SavedPlaylists(folder, protector) { now }

    private fun entries(vararg titles: String) = titles.mapIndexed { index, title ->
        PlaylistEntry(Channel(index + 1, title, "News"), MediaAddress.parse("https://stream.example/live/$index.ts"))
    }

    @Test fun everyFieldSurvivesARestart() = runBlocking {
        val full = PlaylistEntry(
            Channel(7, "Visible Title", "Films", ContentKind.EPISODE, season = 2, episode = 5, categoryKey = "cat-9", year = 2024, rating = 7.5, hasArtwork = true),
            MediaAddress.parse("https://stream.example/series/amar/secret-password/77.mkv"), seriesId = 77L, providerKey = "series:77",
            artwork = MediaAddress.parse("https://images.example/77.jpg"), guideId = "films.example",
        )
        val bare = PlaylistEntry(Channel(8, null, null), null)
        store().save(web, listOf(full, bare))

        val restored = store().restore()!!
        assertEquals(2, restored.entries.size)
        val (a, b) = restored.entries
        assertEquals(full.channel, a.channel)
        assertEquals(full.address!!.reveal(), a.address!!.reveal())
        assertEquals(77L, a.seriesId); assertEquals("series:77", a.providerKey)
        assertEquals("https://images.example/77.jpg", a.artwork!!.reveal()); assertEquals("films.example", a.guideId)
        assertEquals(bare.channel, b.channel); assertNull(b.address); assertNull(b.artwork); assertNull(b.guideId)
        assertEquals(SavedPlaylist(restored.playlist.id, "provider.example", SourceKind.URL, 1_000, 2, unencrypted = false), restored.playlist)
    }

    @Test fun openingTheSameAddressAgainUpdatesItAndKeepsItsName() = runBlocking {
        val first = store().save(web, entries("One"))
        store().rename(first.playlist.id, "My provider")
        val again = store(now = 2_000).save(web, entries("One", "Two"))
        val directory = store().directory()
        assertEquals(1, directory.playlists.size)
        assertEquals(first.playlist.id, again.playlist.id)
        assertEquals("My provider", directory.playlists.single().name)
        assertEquals(2, directory.playlists.single().count)
        assertEquals(2_000, directory.playlists.single().savedAtMillis)
    }

    @Test fun switchingAndRemovingMoveTheOpenPlaylist() = runBlocking {
        val file = temporary.newFile("Family list.m3u")
        val a = store().save(PlaylistOrigin.LocalFile(file.path), entries("A1"))
        val b = store().save(PlaylistOrigin.Web(MediaAddress.parse("http://plain.example/list.m3u")!!), entries("B1", "B2"))
        assertEquals(listOf("Family list", "plain.example"), store().directory().playlists.map { it.name })
        assertTrue(store().directory().playlists[1].unencrypted)
        assertEquals(b.playlist.id, store().directory().activeId)

        assertEquals(listOf("A1"), store().activate(a.playlist.id).entries.map { it.channel.title })
        assertEquals(a.playlist.id, store().restore()!!.playlist.id)

        // Removing the open one opens the next; removing one that is not open changes nothing else.
        assertEquals(b.playlist.id, store().remove(a.playlist.id)!!.playlist.id)
        assertEquals(b.playlist.id, store().directory().activeId)
        assertNull(store().remove(b.playlist.id))
        assertEquals(PlaylistDirectory(), store().directory())
        assertNull(store().restore())
        assertEquals(listOf("key.bin", "library.bin"), temporary.root.list()!!.filter { it.endsWith(".bin") }.sorted())
    }

    @Test fun namesAreChecked() = runBlocking {
        val saved = store().save(web, entries("One"))
        val failure = assertThrows(ImportFailure::class.java) { runBlocking { store().rename(saved.playlist.id, "   ") } }
        assertEquals(ImportError.INVALID_NAME, failure.code)
        store().rename(saved.playlist.id, "  Trimmed  ")
        assertEquals("Trimmed", store().directory().playlists.single().name)
    }

    /** No address, login, file path, name or title is readable in the files on disk. */
    @Test fun nothingIsStoredInTheClear() = runBlocking {
        val folder = temporary.newFolder("library")
        val file = temporary.newFile("private-family-list.m3u")
        store(folder).save(web, entries("Visible Title"))
        store(folder).save(PlaylistOrigin.LocalFile(file.path), entries("Other Title"), name = "Private Name")
        val everything = folder.listFiles()!!.filter { it.name != "key.bin" }.map { it.readBytes().toString(Charsets.ISO_8859_1) }
        assertEquals(3, everything.size)
        for (secret in listOf("secret-password", "provider.example", "stream.example", "private-family-list", "Private Name", "Visible Title", "News")) {
            assertTrue("'$secret' is readable on disk", everything.none { it.contains(secret) })
        }
    }

    @Test fun damagedFilesAreReportedNotTrusted() = runBlocking {
        val saved = store().save(web, entries("One"))
        val playlistFile = File(temporary.root, "playlist-${saved.playlist.id}.bin")
        playlistFile.writeBytes(playlistFile.readBytes().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        assertEquals(ImportError.STORAGE, assertThrows(ImportFailure::class.java) { runBlocking { store().restore() } }.code)

        File(temporary.root, "library.bin").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(ImportError.STORAGE, assertThrows(ImportFailure::class.java) { runBlocking { store().directory() } }.code)

        // A key sealed for something else does not open.
        File(temporary.root, "key.bin").writeBytes(TestProtector.seal(ByteArray(32), "another purpose"))
        assertEquals(ImportError.STORAGE, assertThrows(ImportFailure::class.java) { runBlocking { store().directory() } }.code)

        // Clearing is the way out: everything goes, and saving works again with a new key.
        store().clear()
        assertEquals(emptyList<String>(), temporary.root.list()!!.toList())
        store().save(web, entries("Again"))
        assertEquals(listOf("Again"), store().restore()!!.entries.map { it.channel.title })
    }

    @Test fun windowsProtectsTheKey() = runBlocking {
        assumeTrue("DPAPI is Windows only", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val secret = "the library key".toByteArray()
        val sealed = Dpapi.seal(secret, "context-a")
        assertFalse(sealed.toString(Charsets.ISO_8859_1).contains("the library key"))
        assertArrayEquals(secret, Dpapi.open(sealed, "context-a"))
        assertThrows(GeneralSecurityException::class.java) { Dpapi.open(sealed, "context-b") }

        val folder = temporary.newFolder("dpapi")
        SavedPlaylists(folder).save(web, entries("One", "Two"))
        assertEquals(2, SavedPlaylists(folder).restore()!!.entries.size)
        assertNotEquals(32, File(folder, "key.bin").length())
    }

    @Test fun removingStillWorksWhenTheNextPlaylistIsDamaged() = runBlocking {
        val a = store().save(web, entries("A1"))
        val b = store().save(PlaylistOrigin.Web(MediaAddress.parse("https://other.example/list.m3u")!!), entries("B1"))
        store().activate(b.playlist.id)
        File(temporary.root, "playlist-${a.playlist.id}.bin").writeBytes(byteArrayOf(1, 2, 3))
        assertNull(store().remove(b.playlist.id))
        assertEquals(PlaylistDirectory(listOf(a.playlist.copy(savedAtMillis = 1_000)), a.playlist.id), store().directory())
        assertEquals(ImportError.STORAGE, assertThrows(ImportFailure::class.java) { runBlocking { store().restore() } }.code)
    }

    /** Favourites and history are kept per playlist, survive a refresh and a restart, and go with the playlist. */
    @Test fun favouritesAndHistoryAreKeptWithThePlaylist() = runBlocking {
        val first = store().save(web, entries("One", "Two"))
        assertEquals(PlaylistMarks(), first.marks)
        val keys = PlaylistMarks.keysOf(first.entries)
        val two = keys.getValue(first.entries[1])
        store().updateMarks(first.playlist.id) { it.favourite(two, true) }
        assertEquals(PlaylistMarks(setOf(two), listOf(two)), store().updateMarks(first.playlist.id) { it.watched(two) })

        // A refresh with a new channel in front keeps the marks on the same channel.
        val refreshed = store().save(web, listOf(PlaylistEntry(Channel(1, "New", "News"), MediaAddress.parse("https://stream.example/live/new.ts"))) + entries("One", "Two"))
        val again = PlaylistMarks.keysOf(refreshed.entries)
        assertEquals(listOf("Two"), favouritesIn(refreshed.entries, again, refreshed.marks!!).map { it.channel.title })
        val restored = store().restore()!!
        assertEquals(listOf("Two"), recentIn(restored.entries, PlaylistMarks.keysOf(restored.entries), restored.marks!!).map { it.channel.title })

        // Another playlist has its own.
        val other = store().save(PlaylistOrigin.Web(MediaAddress.parse("https://other.example/list.m3u")!!), entries("One", "Two"))
        assertEquals(PlaylistMarks(), other.marks)
        assertEquals(PlaylistMarks(setOf(two), listOf(two)), store().activate(first.playlist.id).marks)

        store().remove(first.playlist.id)
        assertFalse(File(temporary.root, "marks-${first.playlist.id}.bin").exists())
        assertEquals(ImportError.STORAGE, assertThrows(ImportFailure::class.java) { runBlocking { store().updateMarks(first.playlist.id) { it.watched(two) } } }.code)
    }

    @Test fun damagedMarksDoNotStopThePlaylistAndAreReplaced() = runBlocking {
        val saved = store().save(web, entries("One"))
        val key = PlaylistMarks.keysOf(saved.entries).values.single()
        store().updateMarks(saved.playlist.id) { it.favourite(key, true) }
        val file = File(temporary.root, "marks-${saved.playlist.id}.bin")
        assertFalse("nothing readable on disk", file.readBytes().toString(Charsets.ISO_8859_1).contains(key))
        file.writeBytes(byteArrayOf(1, 2, 3))
        val restored = store().restore()!!
        assertEquals(1, restored.entries.size)
        assertNull(restored.marks)
        assertEquals(PlaylistMarks(recent = listOf(key)), store().updateMarks(saved.playlist.id) { it.watched(key) })
        assertEquals(PlaylistMarks(recent = listOf(key)), store().restore()!!.marks)

        store().clear()
        assertEquals(emptyList<String>(), temporary.root.list()!!.toList())
    }
}

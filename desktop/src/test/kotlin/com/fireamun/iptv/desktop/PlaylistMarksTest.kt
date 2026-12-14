package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.WatchProgress
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.MediaAddress
import org.junit.Assert.*
import org.junit.Test

class PlaylistMarksTest {
    private fun entry(id: Int, address: String?, providerKey: String? = null) =
        PlaylistEntry(Channel(id, "Channel $id", "News"), address?.let(MediaAddress::parse), providerKey = providerKey)

    @Test fun keysFollowTheAndroidIdentityRule() {
        val a = entry(1, "https://stream.example/live/amar/secret-password/1.ts")
        val repeat = entry(2, "https://stream.example/live/amar/secret-password/1.ts")
        val provider = entry(3, "https://stream.example/a.ts", providerKey = "live:7")
        val sameProviderNewAddress = entry(4, "https://other.example/b.ts", providerKey = "live:7")
        val nothing = entry(5, null)
        val keys = PlaylistMarks.keysOf(listOf(a, repeat, provider, nothing))
        assertEquals(3, keys.size)
        assertNull(keys[nothing])
        assertTrue(keys.values.all { it.matches(PlaylistMarks.KEY) })
        assertTrue(keys.getValue(a).endsWith(":0")); assertTrue(keys.getValue(repeat).endsWith(":1"))
        assertEquals(keys.getValue(a).substringBefore(':'), keys.getValue(repeat).substringBefore(':'))
        assertFalse("keys hold no address or login", keys.values.any { "secret" in it || "stream" in it })

        // A refresh that changes a provider item's address keeps its key; the same address gives the same key again.
        val sameAddress = entry(9, "https://stream.example/live/amar/secret-password/1.ts")
        val refreshed = PlaylistMarks.keysOf(listOf(sameProviderNewAddress, sameAddress))
        assertEquals(keys.getValue(provider), refreshed.getValue(sameProviderNewAddress))
        assertEquals(keys.getValue(a), refreshed.getValue(sameAddress))
    }

    @Test fun favouritesAndHistoryChange() {
        val marks = PlaylistMarks().favourite("a", true).favourite("b", true).favourite("a", true)
        assertEquals(setOf("a", "b"), marks.favourites)
        assertSame(marks, marks.favourite("c", false))
        assertEquals(setOf("b"), marks.favourite("a", false).favourites)

        var history = PlaylistMarks()
        repeat(25) { history = history.watched("k$it") }
        history = history.watched("k10")
        assertEquals(PlaylistMarks.MAX_RECENT, history.recent.size)
        assertEquals(listOf("k10", "k24", "k23"), history.recent.take(3))
        assertEquals(1, history.recent.count { it == "k10" })
        assertEquals(emptyList<String>(), history.forgetRecent().recent)
    }

    @Test fun listsShowWhatIsStillInThePlaylist() {
        val entries = (1..4).map { entry(it, "https://stream.example/$it.ts") }
        val keys = PlaylistMarks.keysOf(entries)
        val marks = PlaylistMarks(favourites = setOf(keys.getValue(entries[2]), keys.getValue(entries[0]), "f".repeat(64) + ":0"),
            recent = listOf(keys.getValue(entries[3]), "0".repeat(64) + ":0", keys.getValue(entries[1])))
        assertEquals(listOf(1, 3), favouritesIn(entries, keys, marks).map { it.channel.id })
        assertEquals(listOf(4, 2), recentIn(entries, keys, marks).map { it.channel.id })
    }

    @Test fun eachKeyFindsItsEntry() {
        val entries = listOf(1, 2, 2).mapIndexed { index, id -> PlaylistEntry(Channel(index, "Item $index", "Group"), MediaAddress.parse("https://example.test/$id.ts")) }
        val keys = PlaylistMarks.keysOf(entries)
        val byKey = entriesByKey(keys)
        assertEquals(3, byKey.size)
        // Repeats of one address have keys of their own, so each still finds itself.
        for (entry in entries) assertSame(entry, byKey.getValue(keys.getValue(entry)))
    }

    @Test fun progressResumesAsOnAndroid() {
        var marks = PlaylistMarks(favourites = setOf("f"), recent = listOf("r"))
        marks = marks.progressed("film", WatchProgress(754_000, 6_000_000, false, 1))
            .progressed("short", WatchProgress(900, 6_000_000, false, 2))
            .progressed("done", WatchProgress(6_000_000, 6_000_000, true, 3))
            .progressed("past", WatchProgress(9_000, 5_000, false, 4))
        assertEquals(754_000L, marks.resumeAt("film"))
        assertNull("under a second", marks.resumeAt("short"))
        assertNull("finished", marks.resumeAt("done"))
        assertEquals("never past the end", 4_999L, marks.resumeAt("past"))
        assertNull(marks.resumeAt(null))

        // Forgetting what was watched keeps favourites.
        assertEquals(PlaylistMarks(favourites = setOf("f")), marks.forgetRecent())

        // Only the most recently watched are kept.
        var many = PlaylistMarks()
        repeat(PlaylistMarks.MAX_PROGRESS + 3) { many = many.progressed("k$it", WatchProgress(5_000, null, false, it.toLong())) }
        assertEquals(PlaylistMarks.MAX_PROGRESS, many.progress.size)
        assertFalse("k0" in many.progress); assertTrue("k${PlaylistMarks.MAX_PROGRESS + 2}" in many.progress)
        // Watching again moves it to the newest.
        assertEquals(listOf("k3"), many.progressed("k3", WatchProgress(6_000, null, false, 10_000)).progress.keys.toList().takeLast(1))
    }

    @Test fun progressIsKeptForFilmsAndEpisodesOnly() {
        fun kind(kind: ContentKind, address: String?) = tracksProgress(PlaylistEntry(Channel(1, "x", null, kind), address?.let(MediaAddress::parse)))
        assertTrue(kind(ContentKind.MOVIE, "https://s.example/a"))
        assertTrue(kind(ContentKind.EPISODE, "https://s.example/a"))
        assertFalse(kind(ContentKind.LIVE, "https://s.example/movie/u/p/1.mkv"))
        assertFalse(kind(ContentKind.SERIES, null))
        // Plain M3U items count when the address looks like a film or episode.
        assertTrue(kind(ContentKind.UNKNOWN, "https://s.example/movie/u/p/1.mkv"))
        assertTrue(kind(ContentKind.UNKNOWN, "https://s.example/series/u/p/31.mp4"))
        assertTrue(kind(ContentKind.UNKNOWN, "https://files.example/films/Holiday.MP4?token=1"))
        assertFalse(kind(ContentKind.UNKNOWN, "https://s.example/live/u/p/10.ts"))
        assertFalse(kind(ContentKind.UNKNOWN, "https://s.example/news/index.m3u8"))
        assertFalse(kind(ContentKind.UNKNOWN, "https://s.example/movies-channel"))
    }

    @Test fun hiddenCategoriesAreKeptByKindAndStayWhenHistoryIsForgotten() {
        val marks = PlaylistMarks(recent = listOf("r")).hide(LibrarySection.MOVIES, "Drama", true)
        assertEquals(setOf("Drama"), marks.hidden.labels(ContentKind.MOVIE))
        assertEquals("a series category of the same name is another one", emptySet<String>(), marks.hidden.labels(ContentKind.SERIES))
        assertEquals(PlaylistMarks(hidden = marks.hidden), marks.forgetRecent())
        assertTrue(marks.hide(LibrarySection.MOVIES, "Drama", false).hidden.isEmpty)
        assertFalse("never in a log", "Drama" in marks.toString())
    }

    @Test fun marksKeepTheirFormat() {
        val key = "a".repeat(64) + ":0"
        val marks = PlaylistMarks(setOf(key), listOf(key), mapOf(key to WatchProgress(5_000, null, false, 7), "b".repeat(64) + ":1" to WatchProgress(9, 10, true, 8)))
            .hide(LibrarySection.LIVE, "News", true).hide(LibrarySection.LIVE, "رياضة", true).hide(LibrarySection.SERIES, "Drama", true)
        assertEquals(marks, SavedPlaylists.decodeMarks(SavedPlaylists.encodeMarks(marks)))
        // So does a file from the previews before hidden categories (version 2): the same, without the last three parts
        // (hidden categories, and the sync details that version 4 added).
        val shown = marks.copy(hidden = CategoryLocks())
        val second = SavedPlaylists.encodeMarks(shown).let { it.copyOf(it.size - 12) }.also { it[0] = 2 }
        assertEquals(shown, SavedPlaylists.decodeMarks(second))
        // A file from the first Windows preview (version 1, no progress) still opens.
        val first = java.io.ByteArrayOutputStream().also { out ->
            java.io.DataOutputStream(out).use { data ->
                data.writeByte(1)
                repeat(2) { data.writeInt(1); key.toByteArray().let { data.writeInt(it.size); data.write(it) } }
            }
        }.toByteArray()
        assertEquals(PlaylistMarks(setOf(key), listOf(key)), SavedPlaylists.decodeMarks(first))
        assertThrows(IllegalArgumentException::class.java) { SavedPlaylists.decodeMarks(byteArrayOf(5)) }
    }
}

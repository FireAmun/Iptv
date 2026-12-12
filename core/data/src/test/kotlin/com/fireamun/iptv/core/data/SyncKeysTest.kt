package com.fireamun.iptv.core.data

import com.fireamun.iptv.core.model.MediaAddress
import org.junit.Assert.*
import org.junit.Test

/** Two devices with the same playlist name the same item with the same key, and nothing else does. */
class SyncKeysTest {
    private fun login(server: String = "https://tv.example.test", user: String = "family", pass: String = "secret-one") =
        SourceSpec.xtream("Home", XtreamConnection.create(server, user, pass)!!)
    private val link = MediaAddress.parse("https://lists.example.test/live/1.ts")!!

    @Test fun theSameServerItemOnTheSameAccountMatches() {
        val tv = SyncKeys.forItem(login(), "MOVIE:42", link)!!
        assertTrue(SyncKeys.valid(tv))
        assertEquals("The playlist name and password do not matter", tv,
            SyncKeys.forItem(SourceSpec.xtream("Phone copy", XtreamConnection.create("https://tv.example.test", "family", "secret-two")!!), "MOVIE:42", null))
        assertNotEquals("Another item", tv, SyncKeys.forItem(login(), "MOVIE:43", link))
        assertNotEquals("Another account", tv, SyncKeys.forItem(login(user = "guest"), "MOVIE:42", link))
        assertNotEquals("Another kind", tv, SyncKeys.forItem(login(), "LIVE:42", link))
        for (server in listOf("http://tv.example.test", "http://tv.example.test:8080", "https://mirror.example.test/"))
            assertEquals("The same account however its server is named: $server", tv, SyncKeys.forItem(login(server = server), "MOVIE:42", link))
    }

    @Test fun linkPlaylistsMatchByTheirStreamLink() {
        val file = SyncKeys.forItem(SourceSpec.file(), null, link)!!
        assertEquals("A file and a link playlist with the same stream agree", file,
            SyncKeys.forItem(SourceSpec.url(MediaAddress.parse("https://lists.example.test/list.m3u")!!), null, link))
        assertNotEquals(file, SyncKeys.forItem(SourceSpec.file(), null, MediaAddress.parse("https://lists.example.test/live/2.ts")))
        assertFalse("The key does not contain the link", file.contains("lists"))
        assertNull("Nothing to match", SyncKeys.forItem(SourceSpec.file(), null, null))
    }

    @Test fun anAccountAddedByItsLinkMatchesTheSameAccountAddedByLogin() {
        val byLink = SourceSpec.url(MediaAddress.parse("https://tv.example.test/get.php?username=family&password=secret-one&type=m3u_plus&output=ts")!!)
        fun stream(path: String) = MediaAddress.parse("https://cdn.example.test/$path")
        // The export streams from another host; the account in the link is what counts.
        assertEquals(SyncKeys.forItem(login(), "MOVIE:42", null), SyncKeys.forItem(byLink, null, stream("movie/family/secret-one/42.mkv")))
        assertEquals(SyncKeys.forItem(login(), "LIVE:7", null), SyncKeys.forItem(byLink, null, stream("live/family/secret-one/7.ts")))
        assertEquals(SyncKeys.forItem(login(), "LIVE:7", null), SyncKeys.forItem(byLink, null, stream("family/secret-one/7")))
        assertEquals(SyncKeys.forItem(login(), "EPISODE:9", null), SyncKeys.forItem(byLink, null, stream("series/family/secret-one/9.mp4")))
        // Links that name the server another way, carry other options or are not the strict export still match.
        for (list in listOf("http://tv.example.test:8080/get.php?username=family&password=secret-one&type=m3u_plus&output=mpegts",
                "https://short.example.test/abc123", "https://tv.example.test/playlist/family/secret-one/m3u_plus?output=hls")) {
            val other = SourceSpec.url(MediaAddress.parse(list)!!)
            assertEquals(list, SyncKeys.forItem(login(), "MOVIE:42", null), SyncKeys.forItem(other, null, stream("movie/family/secret-one/42.mkv")))
        }
        // A file playlist with the account's streams matches as well.
        assertEquals(SyncKeys.forItem(login(), "MOVIE:42", null), SyncKeys.forItem(SourceSpec.file(), null, stream("movie/family/secret-one/42.mkv")))
        // Another account's stream is another item; the old channel form needs the account it belongs to.
        assertNotEquals(SyncKeys.forItem(login(), "MOVIE:42", null), SyncKeys.forItem(byLink, null, stream("movie/guest/secret-one/42.mkv")))
        assertNotEquals(SyncKeys.forItem(login(), "LIVE:7", null), SyncKeys.forItem(SourceSpec.file(), null, stream("family/secret-one/7")))
        // Anything that is not an account's stream keeps its link: an odd path or a name that is no number.
        for (other in listOf("radio/family/secret-one/42.mp3", "movie/family/secret-one/intro.mkv", "movie/family/secret-one/0.mkv", "movie/family//42.mkv")) {
            val address = stream(other)
            assertEquals(other, SyncKeys.forItem(SourceSpec.file(), null, address), SyncKeys.forItem(byLink, null, address))
            assertNotEquals(other, SyncKeys.forItem(login(), "MOVIE:42", null), SyncKeys.forItem(byLink, null, address))
        }
    }

    @Test fun syncedValuesAreValidatedAndDoNotPrintDetails() {
        val key = "a".repeat(64)
        assertThrows(IllegalArgumentException::class.java) { FavouriteSync("A".repeat(64), true, 1) }
        assertThrows(IllegalArgumentException::class.java) { FavouriteSync(key, true, -1) }
        assertThrows(IllegalArgumentException::class.java) { EpisodeSync("MOVIE:1", null, null, null) }
        assertThrows(IllegalArgumentException::class.java) { EpisodeSync("EPISODE:1", "x".repeat(513), null, null) }
        val progress = ProgressSync(key, EpisodeSync("EPISODE:7", "Secret title", 1, 2), WatchProgress(5_000, 60_000, false, 9))
        assertFalse(progress.toString().contains("Secret") || progress.episode.toString().contains("Secret"))
    }
}

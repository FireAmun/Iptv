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
        assertNotEquals("Another server", tv, SyncKeys.forItem(login(server = "https://other.example.test"), "MOVIE:42", link))
    }

    @Test fun linkPlaylistsMatchByTheirStreamLink() {
        val file = SyncKeys.forItem(SourceSpec.file(), null, link)!!
        assertEquals("A file and a link playlist with the same stream agree", file,
            SyncKeys.forItem(SourceSpec.url(MediaAddress.parse("https://lists.example.test/list.m3u")!!), null, link))
        assertNotEquals(file, SyncKeys.forItem(SourceSpec.file(), null, MediaAddress.parse("https://lists.example.test/live/2.ts")))
        assertFalse("The key does not contain the link", file.contains("lists"))
        assertNull("Nothing to match", SyncKeys.forItem(SourceSpec.file(), null, null))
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

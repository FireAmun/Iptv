package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.PlaylistEntry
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
}

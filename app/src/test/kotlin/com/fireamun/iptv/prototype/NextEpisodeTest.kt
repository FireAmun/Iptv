package com.fireamun.iptv.prototype

import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import org.junit.Assert.*
import org.junit.Test

class NextEpisodeTest {
    private fun episode(id: Int, group: String?, season: Int?, number: Int?) = Channel(id, "Episode $id", group, ContentKind.EPISODE, season, number)

    @Test fun theFollowingEpisodeOfTheSameSeriesIsNext() {
        val list = listOf(episode(1, null, 1, 1), episode(2, null, 1, 2), episode(3, null, 2, 1))
        assertEquals(2, nextEpisode(list, 1)?.id)
        assertEquals("A new season follows the last episode", 3, nextEpisode(list, 2)?.id)
        assertNull("Nothing follows the last episode", nextEpisode(list, 3))
        assertNull("An item that is not in the list has no next", nextEpisode(list, 9))
    }

    @Test fun unnumberedEpisodesFollowTheListOrder() {
        val list = listOf(episode(1, "Show", null, null), episode(2, "Show", null, null))
        assertEquals(2, nextEpisode(list, 1)?.id)
    }

    @Test fun otherSeriesEarlierEpisodesAndOtherKindsAreNotNext() {
        assertNull("Another series group", nextEpisode(listOf(episode(1, "A", 1, 5), episode(2, "B", 1, 6)), 1))
        assertNull("An earlier episode", nextEpisode(listOf(episode(1, "A", 1, 5), episode(2, "A", 1, 2)), 1))
        assertNull("A season that skips ahead", nextEpisode(listOf(episode(1, "A", 1, 5), episode(2, "A", 3, 1)), 1))
        assertNull("A movie after the episode", nextEpisode(listOf(episode(1, "A", 1, 5), Channel(2, "Film", "A", ContentKind.MOVIE)), 1))
        assertNull("Live channels never autoplay", nextEpisode(listOf(Channel(1, "One", "A", ContentKind.LIVE), Channel(2, "Two", "A", ContentKind.LIVE)), 1))
    }
}

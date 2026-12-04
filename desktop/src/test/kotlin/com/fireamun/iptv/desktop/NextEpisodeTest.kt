package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import org.junit.Assert.*
import org.junit.Test

/** The Android app's next-episode rule (its `NextEpisodeTest`), on Windows playlist entries. */
class NextEpisodeTest {
    private fun episode(id: Int, group: String?, season: Int?, number: Int?, playable: Boolean = true) =
        PlaylistEntry(Channel(id, "Episode $id", group, ContentKind.EPISODE, season, number), if (playable) MediaAddress.parse("https://s.example/series/u/p/$id.mp4") else null)

    @Test fun theFollowingEpisodeOfTheSameSeriesIsNext() {
        val list = listOf(episode(1, null, 1, 1), episode(2, null, 1, 2), episode(3, null, 2, 1))
        assertSame(list[1], nextEpisode(list, list[0]))
        assertSame("A new season follows the last episode", list[2], nextEpisode(list, list[1]))
        assertNull("Nothing follows the last episode", nextEpisode(list, list[2]))
        assertNull("An entry that is not in the list has no next", nextEpisode(list, episode(9, null, 1, 1)))
    }

    @Test fun unnumberedEpisodesFollowTheListOrder() {
        val list = listOf(episode(1, "Show", null, null), episode(2, "Show", null, null))
        assertSame(list[1], nextEpisode(list, list[0]))
    }

    @Test fun otherSeriesEarlierEpisodesAndOtherKindsAreNotNext() {
        fun next(vararg list: PlaylistEntry) = nextEpisode(list.toList(), list[0])
        assertNull("Another series group", next(episode(1, "A", 1, 5), episode(2, "B", 1, 6)))
        assertNull("An earlier episode", next(episode(1, "A", 1, 5), episode(2, "A", 1, 2)))
        assertNull("A season that skips ahead", next(episode(1, "A", 1, 5), episode(2, "A", 3, 1)))
        assertNull("An episode with nothing to play", next(episode(1, "A", 1, 5), episode(2, "A", 1, 6, playable = false)))
        assertNull("A film after the episode", next(episode(1, "A", 1, 5), PlaylistEntry(Channel(2, "Film", "A", ContentKind.MOVIE), MediaAddress.parse("https://s.example/f.mp4"))))
        val live = listOf(PlaylistEntry(Channel(1, "One", "A", ContentKind.LIVE), MediaAddress.parse("https://s.example/1.ts")),
            PlaylistEntry(Channel(2, "Two", "A", ContentKind.LIVE), MediaAddress.parse("https://s.example/2.ts")))
        assertNull("Live channels never autoplay", nextEpisode(live, live[0]))
    }
}

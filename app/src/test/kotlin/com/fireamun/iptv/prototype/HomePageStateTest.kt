package com.fireamun.iptv.prototype

import com.fireamun.iptv.core.data.*
import com.fireamun.iptv.core.designsystem.StartPage
import com.fireamun.iptv.core.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomePageStateTest {
    @Before fun mainDispatcher() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun resetDispatcher() { Dispatchers.resetMain() }

    private fun watched(title: String, kind: ContentKind, at: Long) = RecentWatch(ProgressReference("source", title.first().toString().repeat(64)), kind, title, null, at.toInt(),
        null, null, WatchProgress(1_000, 90_000, false, at), null)

    @Test fun homeMixesFilmsAndEpisodesLatestFirstAndOtherTabsDoNot() = runTest {
        val store = ProgressMemoryStore().apply { recentItems = listOf(watched("a", ContentKind.MOVIE, 10), watched("b", ContentKind.EPISODE, 30), watched("c", ContentKind.MOVIE, 20)) }
        val coordinator = PlaybackProgressCoordinator(backgroundScope, store, PlaybackProgressRecorder(backgroundScope, store), { _, _, _ -> null }) { _, _ -> }
        coordinator.context("source", "generation", LibraryTab.HOME, false, "", null); runCurrent()
        assertTrue(coordinator.state.value.home)
        assertEquals(setOf(ContentKind.MOVIE, ContentKind.EPISODE), store.recentQueries.map { it.first }.toSet())
        assertEquals(listOf("b", "c", "a"), coordinator.state.value.items.map { it.title }.distinct())
        coordinator.context("source", "generation", LibraryTab.MOVIES, false, "", null); runCurrent()
        assertFalse(coordinator.state.value.home)
        assertEquals(listOf("a", "c"), coordinator.state.value.items.map { it.title })
        coordinator.context("source", "generation", LibraryTab.LIVE, false, "", null); runCurrent()
        assertTrue(coordinator.state.value.items.isEmpty())
    }

    @Test fun homeCountsEachPartOfTheOpenPlaylist() = runTest {
        val model = LibraryViewModel(ioDispatcher = StandardTestDispatcher(testScheduler), startTab = { LibraryTab.HOME })
        val list = "#EXTM3U\n" + listOf("live/1", "live/2", "movie/3.mp4").joinToString("") { "#EXTINF:-1 group-title=\"News\",Item $it\nhttps://example.invalid/$it\n" }
        model.importFile { list.byteInputStream() }; advanceUntilIdle()
        val state = model.state.value
        assertEquals(LibraryTab.HOME, state.tab)
        fun held(kind: ContentKind) = state.channels.count { matchesKind(it.kind, kind) }
        assertEquals(HomeCounts(held(ContentKind.LIVE), held(ContentKind.MOVIE), held(ContentKind.SERIES), 0), state.homeCounts)
        assertEquals(3, state.homeCounts!!.run { live + movies + series })
        model.toggleFavourite(state.channels.first()); advanceUntilIdle()
        assertEquals(1, model.state.value.homeCounts!!.favourites)
        model.selectTab(LibraryTab.SEARCH); model.closeSearch(); advanceUntilIdle()
        assertEquals("Closing Search goes back to Home", LibraryTab.HOME, model.state.value.tab)
    }

    @Test fun onlyThePhoneOpensOnHome() {
        assertEquals(LibraryTab.HOME, StartPage.HOME.tab(television = false))
        assertEquals(LibraryTab.LIVE, StartPage.HOME.tab(television = true))
        assertEquals(LibraryTab.MOVIES, StartPage.MOVIES.tab(television = false))
    }

    @Test fun minutesLeftRoundUpAndNeverReachZero() {
        assertEquals(38, minutesLeft(0, 38 * 60_000L)); assertEquals(38, minutesLeft(1, 38 * 60_000L))
        assertEquals(1, minutesLeft(59_000, 60_000)); assertEquals(1, minutesLeft(70_000, 60_000))
    }
}

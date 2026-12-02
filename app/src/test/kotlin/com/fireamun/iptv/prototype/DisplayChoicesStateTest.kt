package com.fireamun.iptv.prototype

import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.LibraryTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DisplayChoicesStateTest {
    @Before fun mainDispatcher() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun resetDispatcher() { Dispatchers.resetMain() }
    private fun playlist(title: String) = "#EXTM3U\n#EXTINF:-1 group-title=\"News\",$title\nhttps://example.invalid/live\n"

    private class MemoryStore : HiddenCategoryStore {
        val saved = mutableMapOf<String, CategoryLocks>()
        override fun load(sourceId: String) = saved[sourceId] ?: CategoryLocks()
        override fun save(sourceId: String, value: CategoryLocks) { if (value.isEmpty) saved.remove(sourceId) else saved[sourceId] = value }
        override fun clear(sourceId: String?) { if (sourceId == null) saved.clear() else saved.remove(sourceId) }
    }

    @Test fun firstPlaylistOpensOnTheChosenPageAndLaterImportsKeepThePageInUse() = runTest {
        var start = LibraryTab.MOVIES
        val model = LibraryViewModel(ioDispatcher = StandardTestDispatcher(testScheduler), startTab = { start })
        model.importFile { playlist("First").byteInputStream() }
        advanceUntilIdle()
        assertEquals(LibraryTab.MOVIES, model.state.value.tab)
        model.selectTab(LibraryTab.SERIES)
        start = LibraryTab.FAVOURITES
        model.importFile { playlist("Second").byteInputStream() }
        advanceUntilIdle()
        assertEquals("A loaded library keeps the page the person is on", LibraryTab.SERIES, model.state.value.tab)
    }

    @Test fun hiddenLabelsArePerPlaylistAndPerTabAndBounded() {
        val hidden = HiddenCategories(MemoryStore())
        val before = hidden.revision.value
        hidden.set("a", ContentKind.LIVE, "News", true)
        hidden.set("a", ContentKind.UNKNOWN, "Sport", true)
        hidden.set("a", ContentKind.EPISODE, "Drama", true)
        assertTrue(hidden.revision.value > before)
        assertEquals(setOf("News", "Sport"), hidden.labels("a").labels(ContentKind.LIVE))
        assertEquals(setOf("Drama"), hidden.labels("a").labels(ContentKind.SERIES))
        assertTrue(hidden.labels("b").isEmpty)
        assertTrue(hidden.labels(null).isEmpty)
        hidden.set("a", ContentKind.LIVE, "News", false)
        assertEquals(setOf("Sport"), hidden.labels("a").labels(ContentKind.LIVE))
        repeat(HiddenCategories.MAX_PER_KIND + 5) { hidden.set("b", ContentKind.MOVIE, "Group $it", true) }
        assertEquals(HiddenCategories.MAX_PER_KIND, hidden.labels("b").labels(ContentKind.MOVIE).size)
        hidden.sourceRemoved("a")
        assertTrue(hidden.labels("a").isEmpty)
        hidden.clear()
        assertTrue(hidden.labels("b").isEmpty)
    }

    @Test fun parentalLocksAlwaysWinAndTheMergeStaysWithinTheStoreLimit() {
        var parental = CategoryLocks()
        repeat(ParentalControls.MAX_LOCKS_PER_KIND - 2) { parental = parental.with(ContentKind.LIVE, "Locked $it", true) }
        var hidden = CategoryLocks().with(ContentKind.LIVE, "Locked 0", true)
        listOf("A", "B", "C", "D").forEach { hidden = hidden.with(ContentKind.LIVE, it, true) }
        hidden = hidden.with(ContentKind.MOVIE, "Films", true)
        val merged = HiddenCategories.merge(parental, hidden)
        assertTrue("Every parental lock stays", merged.labels(ContentKind.LIVE).containsAll(parental.labels(ContentKind.LIVE)))
        assertEquals(ParentalControls.MAX_LOCKS_PER_KIND, merged.labels(ContentKind.LIVE).size)
        assertTrue(merged.labels(ContentKind.LIVE).containsAll(setOf("A", "B")))
        assertEquals(setOf("Films"), merged.labels(ContentKind.MOVIE))
        assertEquals(hidden, HiddenCategories.merge(CategoryLocks(), hidden))
    }
}

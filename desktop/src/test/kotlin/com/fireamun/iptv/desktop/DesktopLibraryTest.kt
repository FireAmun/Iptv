package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.ImportError
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DesktopLibraryTest {
    private val playlist = """
        #EXTM3U
        #EXTINF:-1 group-title="News",News One
        https://example.invalid/news-one
        #EXTINF:-1 group-title="Sport",Sport Live
        https://example.invalid/sport
        #EXTINF:-1 group-title="News",World News
        https://example.invalid/world
        #EXTINF:-1,No group
        https://example.invalid/plain
    """.trimIndent() + "\n"

    @Test fun opensAPlaylistFileAndFiltersIt() = runBlocking {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        val entries = DesktopLibrary().open(file.path)
        assertEquals(4, entries.size)
        assertEquals(listOf("News", "Sport"), DesktopLibrary.groups(entries))
        assertEquals(listOf("News", "Sport"), DesktopLibrary.groups(entries, GroupOrder.PLAYLIST))
        assertEquals(listOf("News One", "World News"), DesktopLibrary.browse(entries, "News", "").map { it.channel.title })
        assertEquals(listOf("World News"), DesktopLibrary.browse(entries, null, "WORLD").map { it.channel.title })
        assertEquals(4, DesktopLibrary.browse(entries, null, "  ").size)
    }

    /** Groups go from A to Z, as on Android, ignoring case; or as the playlist gives them. */
    @Test fun groupsAreSortedOrKeptInPlaylistOrder() {
        val entries = listOf("Zeta", "alpha", " Beta ", "", "alpha", "Alpha").mapIndexed { index, group ->
            PlaylistEntry(Channel(index, "Item $index", group), null)
        }
        assertEquals(listOf("Alpha", "alpha", "Beta", "Zeta"), DesktopLibrary.groups(entries))
        assertEquals(listOf("Zeta", "alpha", "Beta", "Alpha"), DesktopLibrary.groups(entries, GroupOrder.PLAYLIST))
    }

    /** A hidden category leaves its own section only, by the trimmed name that the app lists. Items without one stay. */
    @Test fun hiddenCategoriesLeaveTheLists() {
        fun item(id: Int, group: String?, kind: ContentKind) = PlaylistEntry(Channel(id, "Item $id", group, kind), null)
        val entries = listOf(item(1, "News", ContentKind.UNKNOWN), item(2, " News ", ContentKind.LIVE), item(3, "Sport", ContentKind.LIVE), item(4, null, ContentKind.LIVE),
            item(5, "News", ContentKind.MOVIE), item(6, "Drama", ContentKind.SERIES), item(7, "Drama", ContentKind.EPISODE))
        fun left(marks: PlaylistMarks) = DesktopLibrary.withoutHidden(entries, marks.hidden).map { it.channel.id }
        assertEquals(mapOf(LibrarySection.LIVE to listOf("News", "Sport"), LibrarySection.MOVIES to listOf("News"), LibrarySection.SERIES to listOf("Drama")),
            DesktopLibrary.categories(entries, GroupOrder.A_TO_Z))
        assertSame(entries, DesktopLibrary.withoutHidden(entries, PlaylistMarks().hidden))
        assertEquals(listOf(3, 4, 5, 6, 7), left(PlaylistMarks().hide(LibrarySection.LIVE, "News", true)))
        assertEquals(listOf(1, 2, 3, 4, 5), left(PlaylistMarks().hide(LibrarySection.SERIES, "Drama", true)))
    }

    /** Only a playlist with a provider login has a subscription to ask about. */
    @Test fun aPlaylistFileHasNoSubscription() = runBlocking {
        val file = File.createTempFile("desktop-fixture", ".m3u").apply { deleteOnExit(); writeText(playlist) }
        val failure = assertThrows(ImportFailure::class.java) { runBlocking { DesktopLibrary().account(PlaylistOrigin.LocalFile(file.path)) } }
        assertEquals(ImportError.NO_CONTENT, failure.code)
    }

    @Test fun opensAPlaylistAddress() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(body = playlist))
            server.start()
            val entries = DesktopLibrary().open(" ${server.url("/list.m3u")} ")
            assertEquals(listOf("News One", "Sport Live", "World News", "No group"), entries.map { it.channel.title })
        }
    }

    /** A server login asks the server's API for its catalogue and a series' episodes, never a playlist export. */
    @Test fun opensAServerLogin() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : mockwebserver3.Dispatcher() {
                override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                    if (!request.url.encodedPath.endsWith("/base/player_api.php")) return MockResponse(code = 404)
                    if (request.url.queryParameter("password") != "secret") return MockResponse(body = """{"user_info":{"auth":0}}""")
                    return MockResponse(body = when (request.url.queryParameter("action")) {
                        null -> """{"user_info":{"auth":"1","status":"Active","exp_date":null}}"""
                        "get_live_categories" -> """[{"category_id":"1","category_name":"Live group"}]"""
                        "get_live_streams" -> """[{"stream_id":10,"name":"Live fixture","category_id":"1"}]"""
                        "get_series" -> """[{"series_id":30,"name":"Series fixture","category_id":"3"}]"""
                        "get_series_categories" -> """[{"category_id":"3","category_name":"Series group"}]"""
                        "get_series_info" -> """{"episodes":{"1":[{"id":"31","title":"Pilot","season":1,"episode_num":1,"container_extension":"mp4"}]}}"""
                        else -> "[]"
                    })
                }
            }
            server.start()
            val login = PlaylistOrigin.Server.create(server.url("/base").toString(), "amar", "secret")!!
            val entries = DesktopLibrary().load(login)
            assertEquals(listOf("Live fixture", "Series fixture"), entries.map { it.channel.title })
            assertTrue(entries[0].address!!.reveal().endsWith("/base/live/amar/secret/10.ts"))
            val episodes = DesktopLibrary().episodes(login, entries[1].seriesId!!)
            assertEquals(listOf("Pilot"), episodes.map { it.channel.title })
            assertTrue(episodes[0].address!!.reveal().endsWith("/base/series/amar/secret/31.mp4"))

            val refused = runCatching { DesktopLibrary().load(PlaylistOrigin.Server.create(server.url("/base").toString(), "amar", "wrong")!!) }.exceptionOrNull()
            assertEquals(ImportError.AUTH_FAILED, (refused as ImportFailure).code)
        }
    }

    /** The Android tabs: no kind (plain M3U) is Live TV, episodes are Series, and empty sections are left out. */
    @Test fun sectionsFollowTheAndroidTabs() {
        fun entry(kind: ContentKind) = PlaylistEntry(Channel(kind.ordinal + 1, kind.name, null, kind), null)
        val mixed = listOf(ContentKind.SERIES, ContentKind.UNKNOWN, ContentKind.MOVIE, ContentKind.LIVE, ContentKind.EPISODE).map(::entry)
        assertEquals(listOf(LibrarySection.LIVE to 2, LibrarySection.MOVIES to 1, LibrarySection.SERIES to 2), DesktopLibrary.sections(mixed))
        assertEquals(listOf(LibrarySection.MOVIES to 1), DesktopLibrary.sections(listOf(entry(ContentKind.MOVIE))))
        assertEquals(emptyList<Pair<LibrarySection, Int>>(), DesktopLibrary.sections(emptyList()))
        assertEquals(listOf("Live TV", "Movies", "Series"), LibrarySection.entries.map { it.label() })
    }

    @Test fun refusesTextThatIsNeitherAnAddressNorAFile() = runBlocking {
        for (input in listOf("", "   ", "not a playlist", "ftp://example.invalid/list.m3u")) {
            val failure = runCatching { DesktopLibrary().open(input) }.exceptionOrNull()
            assertEquals(input, ImportError.INVALID_ADDRESS, (failure as ImportFailure).code)
        }
    }

    @Test fun reportsAFileThatIsNotAPlaylist() = runBlocking {
        val file = File.createTempFile("desktop-fixture", ".txt").apply { deleteOnExit(); writeText("hello\n") }
        val failure = runCatching { DesktopLibrary().open(file.path) }.exceptionOrNull()
        assertTrue(failure is ImportFailure)
        assertNotEquals(ImportError.INVALID_ADDRESS, (failure as ImportFailure).code)
    }
}

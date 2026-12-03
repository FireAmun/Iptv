package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.ImportFailure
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
        assertEquals(listOf("News One", "World News"), DesktopLibrary.browse(entries, "News", "").map { it.channel.title })
        assertEquals(listOf("World News"), DesktopLibrary.browse(entries, null, "WORLD").map { it.channel.title })
        assertEquals(4, DesktopLibrary.browse(entries, null, "  ").size)
    }

    @Test fun opensAPlaylistAddress() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(body = playlist))
            server.start()
            val entries = DesktopLibrary().open(" ${server.url("/list.m3u")} ")
            assertEquals(listOf("News One", "Sport Live", "World News", "No group"), entries.map { it.channel.title })
        }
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

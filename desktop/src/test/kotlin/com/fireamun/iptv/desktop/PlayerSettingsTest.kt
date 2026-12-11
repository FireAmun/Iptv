package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.designsystem.StartPage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlayerSettingsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun pictureModesBecomeLibVlcGeometry() {
        assertEquals(PictureGeometry(null, null), PictureMode.FIT.geometry(1280, 720))
        assertEquals(PictureGeometry(crop = "16:9", aspect = null), PictureMode.FILL.geometry(1280, 720))
        assertEquals(PictureGeometry(crop = null, aspect = "64:27"), PictureMode.STRETCH.geometry(1280, 540))
        // Before the video area has a size, libVLC keeps its own.
        assertEquals(PictureGeometry(null, null), PictureMode.FILL.geometry(0, 0))
    }

    @Test fun subtitleLookBecomesLibVlcOptions() {
        assertEquals(emptyList<String>(), SubtitleStyle().vlcOptions())
        assertEquals(listOf("--sub-text-scale=100", "--freetype-color=16777215", "--freetype-outline-thickness=4"), SubtitleStyle(standard = false).vlcOptions())
        assertEquals(
            listOf("--sub-text-scale=175", "--freetype-color=16769357", "--freetype-outline-thickness=0", "--freetype-background-opacity=204", "--freetype-background-color=0", "--sub-margin=48"),
            SubtitleStyle(false, SubtitleSize.EXTRA_LARGE, SubtitleColour.YELLOW, SubtitleBackground.BOX, SubtitlePosition.RAISED).vlcOptions(),
        )
    }

    @Test fun rememberedLanguagesBecomeMediaOptions() {
        assertEquals(emptyList<String>(), PlayerChoices().mediaOptions())
        assertEquals(listOf(":audio-language=ar", ":sub-language=en"), PlayerChoices(audioLanguage = "ar", subtitleLanguage = "en").mediaOptions())
        assertEquals(listOf(":audio-language=ar"), PlayerChoices(audioLanguage = "ar", subtitleLanguage = "en", subtitlesOff = true).mediaOptions())
    }

    @Test fun languageTagsFollowTheAndroidRule() {
        assertEquals("en", languageTag(" en "))
        assertEquals("pt-BR", languageTag("pt_BR"))
        assertNull(languageTag("und"))
        assertNull(languageTag(""))
        assertNull(languageTag("en;rm -rf"))
        assertNull(languageTag(null))
    }

    @Test fun choicesAreRememberedAndKeptForTheNextLaunch() {
        val file = File(temporary.root, "Amar Iptv/settings.properties")
        val settings = DesktopSettings(file)
        settings.setPicture(PictureMode.STRETCH)
        settings.audioChosen(Track(2, "Arabic", "ar"))
        settings.audioChosen(Track(3, "Track 3", null)) // no language: nothing changes
        settings.audioChosen(Track(-1, "Disable"))
        settings.subtitlesChosen(Track(5, "English", "en"))
        settings.setSubtitleStyle { it.copy(standard = false, colour = SubtitleColour.YELLOW) }
        val expected = PlayerChoices(PictureMode.STRETCH, "ar", "en", false, SubtitleStyle(standard = false, colour = SubtitleColour.YELLOW))
        assertEquals(expected, settings.choices)
        assertEquals(expected, DesktopSettings(file).choices)

        settings.subtitlesChosen(Track(-1, "Disable"))
        assertEquals(PlayerChoices(PictureMode.STRETCH, "ar", null, true, expected.subtitleStyle), DesktopSettings(file).choices)
        // A subtitle track without a language turns them back on.
        settings.subtitlesChosen(Track(6, "Track 6", null))
        assertFalse(DesktopSettings(file).choices.subtitlesOff)

        settings.forgetLanguages()
        assertFalse(DesktopSettings(file).choices.remembersLanguages)

        // The next episode plays by itself unless turned off, as on Android.
        assertTrue(DesktopSettings(file).choices.autoplayNext)
        settings.setAutoplayNext(false)
        assertFalse(DesktopSettings(file).choices.autoplayNext)
        settings.setAutoplayNext(true)
        assertTrue(DesktopSettings(file).choices.autoplayNext)

        // Playlists open on Live TV with groups from A to Z, as on Android, until chosen otherwise.
        assertEquals(StartPage.LIVE to GroupOrder.A_TO_Z, DesktopSettings(file).choices.let { it.startPage to it.groupOrder })
        settings.setStartPage(StartPage.FAVOURITES)
        settings.setGroupOrder(GroupOrder.PLAYLIST)
        assertEquals(StartPage.FAVOURITES to GroupOrder.PLAYLIST, DesktopSettings(file).choices.let { it.startPage to it.groupOrder })
        assertEquals(listOf("settings.properties"), file.parentFile.list()!!.toList())
    }

    @Test fun unreadableOrStrangeValuesFallBackToTheDefaults() {
        val file = temporary.newFile("settings.properties")
        file.writeText("picture=HUGE\naudio_language=\\u0000\nsubtitle_style_size=GIANT\nsubtitle_style_standard=false\nautoplay_next=maybe\n")
        assertEquals(PlayerChoices(subtitleStyle = SubtitleStyle(standard = false)), DesktopSettings(file).choices)
        file.writeText("\\uZZZZ")
        assertEquals(PlayerChoices(), DesktopSettings(file).choices)
        assertEquals(PlayerChoices(), DesktopSettings(File(temporary.root, "missing/settings.properties")).choices)
    }

    @Test fun sleepTimerCountsDownInWholeMinutes() {
        var now = 1_000L
        val timer = SleepTimer { now }
        assertNull(timer.minutesLeft())
        timer.start(15)
        assertEquals(15, timer.minutesLeft())
        now += 60_001
        assertEquals(14, timer.minutesLeft())
        now += 14 * 60_000
        assertEquals(0, timer.minutesLeft())
        assertEquals(0L, timer.remainingMillis())
        timer.cancel()
        assertNull(timer.endsAt)
        assertThrows(IllegalArgumentException::class.java) { timer.start(0) }
    }
}

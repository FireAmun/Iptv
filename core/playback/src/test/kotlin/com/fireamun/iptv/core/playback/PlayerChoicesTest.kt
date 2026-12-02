package com.fireamun.iptv.core.playback

import org.junit.Assert.*
import org.junit.Test

class PlayerChoicesTest {
    @Test fun onlyRealLanguageTagsAreRemembered() {
        assertEquals("ar", trackLanguage(" ar "))
        assertEquals("en-US", trackLanguage("en_US"))
        assertEquals("fr", trackLanguage("fr"))
        listOf(null, "", "und", "MUL", "zxx", "mis", "عربي", "a b", "x".repeat(36)).forEach {
            assertNull("$it is not a language to remember", trackLanguage(it))
        }
    }

    // applyTo uses Media3 language helpers that need the Android framework; the player device test covers it.
    @Test fun onlyAChosenLanguageOrOffCountsAsRemembered() {
        assertFalse(PlayerChoices().remembersLanguages)
        assertFalse(PlayerChoices(picture = PictureMode.STRETCH).remembersLanguages)
        assertTrue(PlayerChoices(audioLanguage = "ar").remembersLanguages)
        assertTrue(PlayerChoices(subtitlesOff = true).remembersLanguages)
        assertFalse("Next-episode autoplay is not a language choice", PlayerChoices(autoplayNext = false).remembersLanguages)
    }

    @Test fun nextEpisodePlaysByItselfUnlessTurnedOff() {
        assertTrue(PlayerChoices().autoplayNext)
    }
}

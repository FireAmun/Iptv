package com.fireamun.iptv.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.fireamun.iptv.core.model.AccountState
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.ProviderAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.util.Locale

/** The app's texts in English and Arabic. */
@OptIn(ExperimentalTestApi::class)
class WordsTest {
    @get:Rule val temporary = TemporaryFolder()

    /** Runs [check] while a window in Arabic (or English) shows. */
    private fun inLanguage(arabic: Boolean, check: () -> Unit) = runComposeUiTest {
        setContent { AppLanguage.Follow(androidx.compose.runtime.remember { DesktopSettings(file = null).apply { setArabic(arabic) } }) }
        runOnIdle { assertEquals(arabic, AppLanguage.arabic); check() }
    }

    @Test fun everyTextIsInBothLanguages() {
        val phrases = Words::class.java.declaredMethods.filter { it.returnType == Phrase::class.java && it.parameterCount == 0 }.associate { it.name to it.invoke(Words) as Phrase }
        assertTrue("found ${phrases.size} texts", phrases.size > 150)
        val values = Regex("%(\\d+\\$)?s")
        phrases.forEach { (name, phrase) ->
            assertTrue("$name has no Arabic", phrase.arabic.any { it in '\u0600'..'\u06FF' })
            assertTrue("$name has Arabic in its English", phrase.english.none { it in '\u0600'..'\u06FF' })
            assertEquals("$name takes other values in Arabic", values.findAll(phrase.english).count(), values.findAll(phrase.arabic).count())
            // A part with its own direction is closed again, or the rest of the line would follow it.
            assertEquals(name, phrase.arabic.count { it in '\u2066'..'\u2068' }, phrase.arabic.count { it == '\u2069' })
        }
    }

    @Test fun numbersFollowArabicGrammar() {
        inLanguage(arabic = true) {
            assertEquals(listOf("لا توجد عناصر", "عنصر واحد", "عنصران", "3 عناصر", "10 عناصر", "11 عنصرًا", "99 عنصرًا", "100 عنصر", "103 عناصر", "1111 عنصرًا"),
                listOf(0, 1, 2, 3, 10, 11, 99, 100, 103, 1111).map { Words.entries(it) })
        }
        inLanguage(arabic = false) { assertEquals(listOf("0 entries", "1 entry", "2 entries"), listOf(0, 1, 2).map { Words.entries(it) }) }
    }

    @Test fun namesKeepTheirOwnDirectionInArabic() {
        inLanguage(arabic = true) {
            assertEquals("\u2068News One!\u2069", named("News One!"))
            assertEquals("", named(""))
            assertEquals("إزالة \u2068Living room\u2069؟", Words.removeNamed("Living room"))
            assertEquals("الموسم 2", Words.season(2))
        }
        inLanguage(arabic = false) { assertEquals("News One!", named("News One!")); assertEquals("Remove Living room?", Words.removeNamed("Living room")) }
    }

    @Test fun messagesAndDatesFollowTheLanguage() {
        val day = 86_400_000L
        val now = 1_780_000_000_000
        val account = ProviderAccount(AccountState.ACTIVE, expiresAtMs = now + 5 * day + 1, trial = true, activeConnections = 1, maxConnections = 2)
        inLanguage(arabic = true) {
            assertEquals("القائمة كبيرة جدًا.", DesktopLibrary.message(ImportError.TOO_LARGE)())
            assertEquals("المسلسلات", LibrarySection.SERIES.label())
            assertEquals("ar", AppLanguage.locale.language)
            val lines = accountLines(account, now, ZoneId.of("UTC"))
            assertEquals("فعّال (تجريبي)", lines.state)
            assertTrue(lines.expiry, lines.expiry.startsWith("ينتهي في ") && "يتبقّى 5 أيام" in lines.expiry)
            assertEquals("الاتصالات المستخدمة: 1 من 2", lines.connections)
        }
        inLanguage(arabic = false) { assertEquals(Locale.ENGLISH, AppLanguage.locale); assertTrue(AppLanguage.dates.language != "ar"); assertTrue(accountLines(account, now, ZoneId.of("UTC"), Locale.UK).expiry.endsWith("5 days left")) }
    }

    @Test fun languagesAreNamedInTheAppsLanguage() {
        val tags = listOf("ar", "ara", "en", "eng", null)
        inLanguage(arabic = true) { assertEquals(listOf("العربية", "العربية", "الإنجليزية", "الإنجليزية", "تلقائي"), tags.map(::languageName)) }
        inLanguage(arabic = false) { assertEquals(listOf("Arabic", "Arabic", "English", "English", "Automatic"), tags.map(::languageName)) }
    }

    @Test fun theChosenLanguageIsKept() {
        val file = File(temporary.root, "settings.properties")
        assertEquals(null, DesktopSettings(file).choices.arabic) // follows Windows
        DesktopSettings(file).setArabic(true)
        assertEquals(true, DesktopSettings(file).choices.arabic)
        DesktopSettings(file).setArabic(false)
        assertEquals(false, DesktopSettings(file).choices.arabic)
    }
}

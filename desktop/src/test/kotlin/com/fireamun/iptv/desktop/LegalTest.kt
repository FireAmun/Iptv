package com.fireamun.iptv.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import com.fireamun.iptv.core.designsystem.AmarLegal
import com.fireamun.iptv.core.designsystem.LegalBlock
import com.fireamun.iptv.core.designsystem.LegalDocument
import com.fireamun.iptv.core.designsystem.parseLegalMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.imageio.ImageIO
import androidx.compose.ui.graphics.toAwtImage

/** The Windows app's legal documents and the question on the first start. */
@OptIn(ExperimentalTestApi::class)
class LegalTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        val folder = System.getProperty("desktop.screenshots")?.let(::File) ?: return
        folder.mkdirs()
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(folder, "$name.png"))
    }

    /** The Terms are Android's except for the date and the kind of device, so a change there is not forgotten here. */
    @Test fun theTermsAreAndroidsApartFromTheDevice() {
        for (arabic in listOf(false, true)) {
            val android = parseLegalMarkdown(File("../core/designsystem/src/main/assets/legal/${if (arabic) "ar" else "en"}/terms.md").readText())
            val windows = loadLegalDocument(LegalDocument.TERMS, arabic).blocks
            assertEquals(android.size, windows.size)
            val changed = android.indices.filter { android[it] != windows[it] }
            assertEquals("only the date and the introduction differ", listOf(1, 2), changed)
            assertTrue("${AmarLegal.TERMS_VERSION} " in windows[1].text)
            assertTrue("Windows" in windows[2].text)
        }
    }

    @Test fun englishAndArabicMatchSectionForSection() {
        for (document in listOf(LegalDocument.TERMS, LegalDocument.PRIVACY)) {
            val english = loadLegalDocument(document, arabic = false).blocks
            val arabic = loadLegalDocument(document, arabic = true).blocks
            assertEquals("$document", english.map { it::class }, arabic.map { it::class })
            for (text in listOf(english, arabic)) assertTrue("$document gives the support contact", text.last().text.contains(AmarLegal.SUPPORT_EMAIL))
        }
    }

    /**
     * What is true on Android only must not be promised on Windows: usage statistics, the camera, the Keystore and the
     * TV. The phone remote itself is on both, with favourites shared with a phone and the computer announced on the
     * network.
     */
    @Test fun thePrivacyPolicyIsAboutWindows() {
        val text = loadLegalDocument(LegalDocument.PRIVACY, arabic = false).blocks.joinToString("\n", transform = LegalBlock::text)
        for (other in listOf("PostHog", "camera", " TV", "key store")) assertFalse("mentions $other", other in text)
        assertTrue("the computer asks before adding them" in text)
        assertTrue("share your favourites and where you stopped films and episodes" in text)
        assertTrue("Windows announces the computer's name" in text)
        assertTrue("collects no usage statistics" in text)
        assertTrue("%LOCALAPPDATA%" in text)
    }

    @Test fun theAppOpensOnlyAfterTheTermsAreAccepted() = runDesktopComposeUiTest(width = 1280, height = 800) {
        val file = File(temporary.root, "settings.properties")
        val settings = DesktopSettings(file).apply { setArabic(false); setDark(true) }
        var declined = 0
        setContent { MaterialTheme { TermsGate(settings, { declined++ }) { Text("The library", Modifier.testTag("app")) } } }
        onNodeWithTag("legal_gate").assertExists()
        onNodeWithTag("app").assertDoesNotExist()
        shot("70-terms")
        onNodeWithTag("legal_continue").assertIsNotEnabled()
        onNodeWithTag("legal_decline").performClick()
        assertEquals(1, declined)
        assertFalse(settings.choices.termsAccepted)
        onNodeWithTag("legal_read_terms").performClick()
        onNodeWithText("1. A player only").assertExists()
        shot("71-terms-text")
        onNodeWithTag("legal_close").performClick()
        onNodeWithTag("legal_read_privacy").performClick()
        onNodeWithText("Information stored on your computer").assertExists()
        shot("72-privacy-text")
        onNodeWithTag("legal_close").performClick()
        onNodeWithTag("legal_agree").performClick()
        // Changing the language keeps the answer given so far.
        onNodeWithTag("language_ar", useUnmergedTree = true).performClick()
        onNodeWithText("قبل أن تبدأ").assertExists()
        shot("73-ar-terms")
        onNodeWithTag("legal_read_privacy").performClick()
        onNodeWithText("المعلومات المحفوظة على الكمبيوتر").assertExists()
        shot("74-ar-privacy-text")
        onNodeWithTag("legal_close").performClick()
        onNodeWithTag("legal_continue").assertIsEnabled().performClick()
        onNodeWithTag("app").assertExists()
        onNodeWithTag("legal_gate").assertDoesNotExist()
        // The language is still followed once the question is gone, and the answer is kept for the next start.
        runOnIdle { assertTrue(AppLanguage.arabic) }
        assertTrue(DesktopSettings(file).choices.termsAccepted)
        assertNotNull(DesktopSettings(file).choices.termsAcceptedAtMs)
    }

    @Test fun anAnswerIsNotAskedForAgainUntilTheTermsChange() {
        val file = File(temporary.root, "settings.properties")
        DesktopSettings(file).acceptTerms()
        runComposeUiTest {
            setContent { TermsGate(androidx.compose.runtime.remember { DesktopSettings(file) }, {}) { Text("The library", Modifier.testTag("app")) } }
            onNodeWithTag("app").assertExists()
        }
        file.writeText("terms_version=${AmarLegal.TERMS_VERSION - 1}\n")
        assertFalse(DesktopSettings(file).choices.termsAccepted)
        file.writeText("terms_version=soon\n")
        assertFalse(DesktopSettings(file).choices.termsAccepted)
    }

    @Test fun theSmallestWindowShowsTheWholeQuestion() = runDesktopComposeUiTest(width = 860, height = 600) {
        setContent { MaterialTheme { TermsGate(androidx.compose.runtime.remember { DesktopSettings(file = null).apply { setArabic(false); setDark(false) } }, {}) {} } }
        shot("75-small-terms")
        for (tag in listOf("legal_agree", "legal_decline", "legal_continue", "legal_read_terms", "language_switch")) onNodeWithTag(tag).assertIsDisplayed()
    }
}

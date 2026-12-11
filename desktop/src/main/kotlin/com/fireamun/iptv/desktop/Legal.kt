package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fireamun.iptv.core.designsystem.*
import com.fireamun.iptv.ui.mobile.MobileLegalBlock

/**
 * The Terms of Use or Privacy Policy of the Windows app, from its own files (`resources/legal`): Windows keeps and sends
 * other things than Android does, so it has its own Privacy Policy.
 */
internal fun loadLegalDocument(document: LegalDocument, arabic: Boolean): LegalText {
    val path = "/legal/${if (arabic) "ar" else "en"}/${document.file}.md"
    val source = checkNotNull(LegalText::class.java.getResourceAsStream(path)) { "$path is missing" }.use { it.readBytes().toString(Charsets.UTF_8) }
    return LegalText(parseLegalMarkdown(source), arabic)
}

/** One of the app's legal documents, to read without the internet. */
@Composable
internal fun LegalDialog(document: LegalDocument, onClose: () -> Unit) {
    if (document == LegalDocument.NOTICES) return LicencesDialog(onClose)
    val arabic = AppLanguage.arabic
    // The dialog's title already names the document.
    val blocks = remember(document, arabic) { loadLegalDocument(document, arabic).blocks.filterNot { it is LegalBlock.Title } }
    CinemaDialog(if (document == LegalDocument.TERMS) Words.terms() else Words.privacy(), onClose, width = 720.dp, actions = {
        CinemaButton(Words.close(), onClose, Modifier.testTag("legal_close"))
    }) {
        SelectionContainer(Modifier.testTag("legal_text")) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) { blocks.forEach { MobileLegalBlock(it) } }
        }
    }
}

/**
 * Asks for the Terms of Use before [app] shows for the first time, and again when they change in a way that matters
 * ([AmarLegal.TERMS_VERSION]). Until then nothing is opened or loaded. As on Android, but without usage statistics,
 * which the Windows app does not collect.
 */
@Composable
fun TermsGate(settings: DesktopSettings, onDecline: () -> Unit, app: @Composable () -> Unit) {
    AppLanguage.Follow(settings)
    if (settings.choices.termsAccepted) app() else DesktopTheme(settings.choices) { Terms(settings, onDecline) }
}

@Composable
private fun Terms(settings: DesktopSettings, onDecline: () -> Unit) {
    val p = cinemaPalette()
    var agreed by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf<LegalDocument?>(null) }
    Surface(Modifier.fillMaxSize().testTag("legal_gate"), color = p.background, contentColor = p.text) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // In the middle of a tall window; in a low one it scrolls.
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            AmarWordmark(p.focus)
                            Spacer(Modifier.weight(1f))
                            LanguageSwitch(settings)
                        }
                        Text(Words.beforeYouStart(), Modifier.semantics { heading() }, fontSize = 30.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
                        listOf(Words.gatePlayerOnly, Words.gateAuthorized, Words.gatePrivate).forEach { point ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CinemaIcon(CinemaSymbol.CHECK, Modifier.padding(top = 2.dp).size(20.dp), p.focus)
                                Text(point(), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CinemaButton(Words.terms(), { reading = LegalDocument.TERMS }, Modifier.weight(1f).testTag("legal_read_terms"))
                            CinemaButton(Words.privacy(), { reading = LegalDocument.PRIVACY }, Modifier.weight(1f).testTag("legal_read_privacy"))
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(p.panel).padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth().toggleable(agreed, role = Role.Checkbox, onValueChange = { agreed = it }).padding(vertical = 8.dp).testTag("legal_agree"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Checkbox(checked = agreed, onCheckedChange = null)
                        Text(Words.gateAgree())
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(Words.gateDeclineHint(), Modifier.weight(1f), color = p.muted, style = MaterialTheme.typography.bodySmall)
                        CinemaButton(Words.decline(), onDecline, Modifier.testTag("legal_decline"))
                        CinemaButton(Words.agreeAndContinue(), settings::acceptTerms, Modifier.testTag("legal_continue"), enabled = agreed, primary = true)
                    }
                }
            }
        }
    }
    reading?.let { LegalDialog(it) { reading = null } }
}

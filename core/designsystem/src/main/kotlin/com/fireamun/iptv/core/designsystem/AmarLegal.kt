package com.fireamun.iptv.core.designsystem

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

private val noticeLicenses = listOf(
    "Apache License 2.0" to "licenses/Apache-2.0.txt",
    "Manrope · SIL Open Font License 1.1" to "licenses/Manrope-OFL.txt",
    "Cairo · SIL Open Font License 1.1" to "licenses/Cairo-OFL.txt",
)

/** True when the app is shown in Arabic; picks the Arabic legal text and website pages. */
@Composable
fun legalArabic(): Boolean = LocalConfiguration.current.locales[0].language == "ar"

/** Arabic falls back to English where no translation is bundled (the open-source notices). */
fun loadLegalDocument(context: Context, document: LegalDocument, arabic: Boolean): LegalText {
    val assets = context.assets
    fun read(path: String) = assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    val translated = arabic && runCatching { assets.list("legal/ar")?.contains("${document.file}.md") == true }.getOrDefault(false)
    val blocks = parseLegalMarkdown(read("legal/${if (translated) "ar" else "en"}/${document.file}.md")).toMutableList()
    if (document == LegalDocument.NOTICES) noticeLicenses.forEach { (title, path) ->
        blocks += LegalBlock.Heading(title)
        blocks += licenseBlocks(read(path))
    }
    return LegalText(blocks, translated)
}

package com.fireamun.iptv.core.designsystem

/** Bundled, offline-readable legal documents. The same text is published on the project's website. */
enum class LegalDocument(internal val file: String) { TERMS("terms"), PRIVACY("privacy"), NOTICES("notices") }

object AmarLegal {
    /** Raise when the Terms change meaningfully; users then accept the new version once. */
    const val TERMS_VERSION = 1
    const val SUPPORT_EMAIL = "gamerammar343@gmail.com"
    /** The project website (GitHub Pages) publishes the same documents; Play Console links the privacy page. */
    const val WEBSITE = "https://fireamun.github.io/Iptv/"
    fun privacyPolicyUrl(arabic: Boolean): String = WEBSITE + if (arabic) "ar/privacy/" else "privacy/"
}

sealed interface LegalBlock {
    val text: String
    data class Title(override val text: String) : LegalBlock
    data class Heading(override val text: String) : LegalBlock
    data class Paragraph(override val text: String) : LegalBlock
    data class Bullet(override val text: String) : LegalBlock
    /** One paragraph of a bundled license file. */
    data class License(override val text: String) : LegalBlock
}

/** Reads the small Markdown subset used by the bundled documents: `#`, `##`, `- ` and paragraphs. */
fun parseLegalMarkdown(source: String): List<LegalBlock> {
    val blocks = mutableListOf<LegalBlock>()
    val paragraph = mutableListOf<String>()
    fun flush() {
        if (paragraph.isNotEmpty()) blocks += LegalBlock.Paragraph(paragraph.joinToString(" "))
        paragraph.clear()
    }
    source.lineSequence().map { it.trim() }.forEach { line ->
        when {
            line.isEmpty() -> flush()
            line.startsWith("## ") -> { flush(); blocks += LegalBlock.Heading(line.removePrefix("## ").trim()) }
            line.startsWith("# ") -> { flush(); blocks += LegalBlock.Title(line.removePrefix("# ").trim()) }
            line.startsWith("- ") -> { flush(); blocks += LegalBlock.Bullet(line.removePrefix("- ").trim()) }
            else -> paragraph += line
        }
    }
    flush()
    return blocks
}

/** Splits a plain license file at blank lines and reflows each paragraph to fit any screen; the words are unchanged. */
fun licenseBlocks(source: String): List<LegalBlock> =
    source.replace("\r\n", "\n").split(Regex("\n\\s*\n")).map { it.trim().replace(Regex("\\s+"), " ") }
        .filter { it.isNotEmpty() }.map { LegalBlock.License(it) }

/** [arabic] is true only when the Arabic text was found; English fallback text must be laid out left to right. */
class LegalText(val blocks: List<LegalBlock>, val arabic: Boolean)

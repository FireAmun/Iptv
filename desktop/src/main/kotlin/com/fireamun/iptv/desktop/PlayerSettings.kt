package com.fireamun.iptv.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.fireamun.iptv.core.designsystem.AccentColour
import com.fireamun.iptv.core.designsystem.AmarLegal
import com.fireamun.iptv.core.designsystem.LiveLayout
import com.fireamun.iptv.core.designsystem.StartPage
import com.fireamun.iptv.core.designsystem.TextSize
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.Properties

/** How the picture fills the video area, as on Android. */
enum class PictureMode {
    /** The whole picture, with black bars when shapes differ. */
    FIT,
    /** Fills the area and crops the edges. */
    FILL,
    /** Fills the area and may distort the picture. */
    STRETCH;

    /** libVLC's crop geometry and aspect ratio for a video area of [width] x [height] (null leaves libVLC's own). */
    fun geometry(width: Int, height: Int): PictureGeometry {
        if (this == FIT || width <= 0 || height <= 0) return PictureGeometry(null, null)
        val divisor = gcd(width, height)
        val ratio = "${width / divisor}:${height / divisor}"
        return if (this == FILL) PictureGeometry(crop = ratio, aspect = null) else PictureGeometry(crop = null, aspect = ratio)
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}

data class PictureGeometry(val crop: String?, val aspect: String?)

enum class SubtitleSize(val percent: Int) { SMALL(75), NORMAL(100), LARGE(135), EXTRA_LARGE(175) }
enum class SubtitleColour(val rgb: Int) { WHITE(0xFFFFFF), YELLOW(0xFFE14D) }
enum class SubtitleBackground { NONE, OUTLINE, BOX }
/** Space below the subtitles in video pixels; Raised lifts them clear of on-screen captions and tickers. */
enum class SubtitlePosition(val margin: Int) { NORMAL(0), RAISED(48) }

/**
 * How text subtitles look. [standard] (the default) keeps VLC's own look and a stream's own colours, as Android's
 * default follows the device's caption style; otherwise the choices here are used. Picture-based subtitles (such as
 * DVB bitmaps) are drawn as they come.
 */
data class SubtitleStyle(
    val standard: Boolean = true,
    val size: SubtitleSize = SubtitleSize.NORMAL,
    val colour: SubtitleColour = SubtitleColour.WHITE,
    val background: SubtitleBackground = SubtitleBackground.OUTLINE,
    val position: SubtitlePosition = SubtitlePosition.NORMAL,
) {
    /**
     * libVLC options for a player with this look. libVLC reads them when the player's instance starts, so a new look
     * needs a new player (see [VlcPlayer.create]).
     */
    fun vlcOptions(): List<String> = if (standard) emptyList() else buildList {
        // Inside buildList, plain `size` would be the list's own size.
        add("--sub-text-scale=${this@SubtitleStyle.size.percent}")
        add("--freetype-color=${colour.rgb}")
        add("--freetype-outline-thickness=${if (background == SubtitleBackground.OUTLINE) 4 else 0}")
        if (background == SubtitleBackground.BOX) { add("--freetype-background-opacity=204"); add("--freetype-background-color=0") }
        if (position.margin > 0) add("--sub-margin=${position.margin}")
    }
}

/** How the app looks, as the Android app's Display choices. Live channels start as a grid here: a window has the room. */
data class DisplayLook(
    val textSize: TextSize = TextSize.NORMAL,
    val accent: AccentColour = AccentColour.SAFFRON,
    val liveLayout: LiveLayout = LiveLayout.GRID,
    val liveLogos: Boolean = true,
)

/** How the group list is ordered: from A to Z, as on Android, or as the playlist gives them. */
enum class GroupOrder { A_TO_Z, PLAYLIST }

/**
 * Choices kept for every video on this computer, and how the library opens ([startPage], [groupOrder]). Languages are what was last picked in the player: null means
 * automatic; [subtitlesOff] keeps subtitles off until a track is chosen again. [autoplayNext] starts a series' next
 * episode after a countdown when one ends (on unless turned off, as on Android).
 */
data class PlayerChoices(
    val picture: PictureMode = PictureMode.FIT,
    val audioLanguage: String? = null,
    val subtitleLanguage: String? = null,
    val subtitlesOff: Boolean = false,
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    val autoplayNext: Boolean = true,
    val startPage: StartPage = StartPage.LIVE,
    val groupOrder: GroupOrder = GroupOrder.A_TO_Z,
    /** Dark or light colours; null follows Windows until the switch in Settings is pressed. */
    val dark: Boolean? = null,
    val display: DisplayLook = DisplayLook(),
    /** Arabic or English; null follows Windows until the switch in Settings is pressed. */
    val arabic: Boolean? = null,
    /** The version of the Terms of Use that was accepted (0 for none) and when. */
    val termsVersion: Int = 0,
    val termsAcceptedAtMs: Long? = null,
) {
    val termsAccepted get() = termsVersion >= AmarLegal.TERMS_VERSION

    /** libVLC media options that pick the remembered languages when a stream starts. */
    fun mediaOptions(): List<String> = buildList {
        audioLanguage?.let { add(":audio-language=$it") }
        if (!subtitlesOff) subtitleLanguage?.let { add(":sub-language=$it") }
    }

    val remembersLanguages get() = audioLanguage != null || subtitleLanguage != null || subtitlesOff
}

/** A track's language as a short tag, or null when the stream does not say (the Android app's rule). */
fun languageTag(language: String?): String? {
    val tag = language?.trim()?.takeIf { it.isNotEmpty() && it.length <= 35 } ?: return null
    if (tag.lowercase(Locale.ROOT) in setOf("und", "mul", "zxx", "mis")) return null
    if (!tag.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }) return null
    return Locale.forLanguageTag(tag.replace('_', '-')).toLanguageTag().takeIf { it != "und" }
}

/**
 * The player choices, kept in `settings.properties` next to the saved library (`%LOCALAPPDATA%\Amar Iptv`). They hold
 * no addresses or logins. [file] null keeps them in memory only (tests and previews). A file that cannot be written
 * leaves the choices working for this session.
 */
class DesktopSettings(private val file: File? = defaultFile()) {
    var choices by mutableStateOf(read())
        private set

    private fun read(): PlayerChoices {
        val stored = Properties()
        try { file?.takeIf(File::isFile)?.inputStream()?.use(stored::load) } catch (_: IOException) { return PlayerChoices() } catch (_: IllegalArgumentException) { return PlayerChoices() }
        return PlayerChoices(
            enumOr(stored.getProperty(PICTURE), PictureMode.FIT),
            languageTag(stored.getProperty(AUDIO)),
            languageTag(stored.getProperty(SUBTITLES)),
            stored.getProperty(SUBTITLES_OFF) == "true",
            SubtitleStyle(
                stored.getProperty(STYLE_STANDARD) != "false",
                enumOr(stored.getProperty(STYLE_SIZE), SubtitleSize.NORMAL),
                enumOr(stored.getProperty(STYLE_COLOUR), SubtitleColour.WHITE),
                enumOr(stored.getProperty(STYLE_BACKGROUND), SubtitleBackground.OUTLINE),
                enumOr(stored.getProperty(STYLE_POSITION), SubtitlePosition.NORMAL),
            ),
            stored.getProperty(AUTOPLAY_NEXT) != "false",
            enumOr(stored.getProperty(START_PAGE), StartPage.LIVE),
            enumOr(stored.getProperty(GROUP_ORDER), GroupOrder.A_TO_Z),
            stored.getProperty(DARK)?.let { it == "true" },
            DisplayLook(
                enumOr(stored.getProperty(TEXT_SIZE), TextSize.NORMAL),
                enumOr(stored.getProperty(ACCENT), AccentColour.SAFFRON),
                enumOr(stored.getProperty(LIVE_LAYOUT), LiveLayout.GRID),
                stored.getProperty(LIVE_LOGOS) != "false",
            ),
            stored.getProperty(LANGUAGE)?.let { it == "ar" },
            stored.getProperty(TERMS_VERSION)?.toIntOrNull() ?: 0,
            stored.getProperty(TERMS_ACCEPTED_AT)?.toLongOrNull(),
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T = enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private fun save(change: (PlayerChoices) -> PlayerChoices) {
        val next = change(choices)
        if (next == choices) return
        choices = next
        val target = file ?: return
        val stored = Properties().apply {
            setProperty(PICTURE, next.picture.name)
            next.audioLanguage?.let { setProperty(AUDIO, it) }
            next.subtitleLanguage?.let { setProperty(SUBTITLES, it) }
            setProperty(SUBTITLES_OFF, next.subtitlesOff.toString())
            setProperty(STYLE_STANDARD, next.subtitleStyle.standard.toString())
            setProperty(STYLE_SIZE, next.subtitleStyle.size.name)
            setProperty(STYLE_COLOUR, next.subtitleStyle.colour.name)
            setProperty(STYLE_BACKGROUND, next.subtitleStyle.background.name)
            setProperty(STYLE_POSITION, next.subtitleStyle.position.name)
            setProperty(AUTOPLAY_NEXT, next.autoplayNext.toString())
            setProperty(START_PAGE, next.startPage.name)
            setProperty(GROUP_ORDER, next.groupOrder.name)
            next.dark?.let { setProperty(DARK, it.toString()) }
            setProperty(TEXT_SIZE, next.display.textSize.name)
            setProperty(ACCENT, next.display.accent.name)
            setProperty(LIVE_LAYOUT, next.display.liveLayout.name)
            setProperty(LIVE_LOGOS, next.display.liveLogos.toString())
            next.arabic?.let { setProperty(LANGUAGE, if (it) "ar" else "en") }
            if (next.termsVersion > 0) setProperty(TERMS_VERSION, next.termsVersion.toString())
            next.termsAcceptedAtMs?.let { setProperty(TERMS_ACCEPTED_AT, it.toString()) }
        }
        try {
            target.parentFile?.mkdirs()
            val temporary = File.createTempFile(target.name + ".", ".tmp", target.parentFile)
            try {
                temporary.outputStream().use { stored.store(it, null) }
                try { Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
                catch (_: IOException) { Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            } finally {
                temporary.delete()
            }
        } catch (_: IOException) {
            // The choice still applies until the app closes.
        }
    }

    fun setPicture(mode: PictureMode) = save { it.copy(picture = mode) }
    fun setSubtitleStyle(change: (SubtitleStyle) -> SubtitleStyle) = save { it.copy(subtitleStyle = change(it.subtitleStyle)) }
    fun setAutoplayNext(on: Boolean) = save { it.copy(autoplayNext = on) }
    fun setStartPage(page: StartPage) = save { it.copy(startPage = page) }
    fun setDark(on: Boolean) = save { it.copy(dark = on) }
    fun setArabic(on: Boolean) = save { it.copy(arabic = on) }
    fun acceptTerms() = save { it.copy(termsVersion = AmarLegal.TERMS_VERSION, termsAcceptedAtMs = System.currentTimeMillis()) }
    fun setDisplay(change: (DisplayLook) -> DisplayLook) = save { it.copy(display = change(it.display)) }
    fun setGroupOrder(order: GroupOrder) = save { it.copy(groupOrder = order) }

    /** A picked audio track's language. A track without a language, or "Disable", changes nothing. */
    fun audioChosen(track: Track) {
        if (track.id < 0) return
        track.language?.let { tag -> save { it.copy(audioLanguage = tag) } }
    }

    /** Off is kept until a subtitle track is chosen again; a track without a language turns them on but keeps no language. */
    fun subtitlesChosen(track: Track) = save {
        if (track.id < 0) it.copy(subtitleLanguage = null, subtitlesOff = true)
        else it.copy(subtitleLanguage = track.language ?: it.subtitleLanguage, subtitlesOff = false)
    }

    fun forgetLanguages() = save { it.copy(audioLanguage = null, subtitleLanguage = null, subtitlesOff = false) }

    companion object {
        private const val PICTURE = "picture"
        private const val AUDIO = "audio_language"
        private const val SUBTITLES = "subtitle_language"
        private const val SUBTITLES_OFF = "subtitles_off"
        private const val STYLE_STANDARD = "subtitle_style_standard"
        private const val STYLE_SIZE = "subtitle_style_size"
        private const val STYLE_COLOUR = "subtitle_style_colour"
        private const val STYLE_BACKGROUND = "subtitle_style_background"
        private const val STYLE_POSITION = "subtitle_style_position"
        private const val AUTOPLAY_NEXT = "autoplay_next"
        private const val START_PAGE = "start_page"
        private const val GROUP_ORDER = "group_order"
        private const val DARK = "dark"
        private const val TEXT_SIZE = "text_size"
        private const val ACCENT = "accent"
        private const val LIVE_LAYOUT = "live_layout"
        private const val LIVE_LOGOS = "live_logos"
        private const val LANGUAGE = "language"
        private const val TERMS_VERSION = "terms_version"
        private const val TERMS_ACCEPTED_AT = "terms_accepted_at"

        fun defaultFile(): File = File(SavedPlaylists.defaultFolder().parentFile, "settings.properties")
    }
}

/**
 * Stops playback after a chosen time, as on Android. One per window, so it keeps counting when the channel changes;
 * the window closes the player when it ends. Times are on [now], a clock that only moves forward.
 */
class SleepTimer(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    /** When playback stops, on [now]; null while the timer is off. */
    var endsAt by mutableStateOf<Long?>(null)
        private set

    fun start(minutes: Int) = startMillis(minutes * 60_000L)
    /** Also used by tests to run a short timer. */
    fun startMillis(duration: Long) { require(duration > 0); endsAt = now() + duration }
    fun cancel() { endsAt = null }
    fun remainingMillis(): Long? = endsAt?.let { (it - now()).coerceAtLeast(0) }
    /** Whole minutes left, rounded up, or null while off. */
    fun minutesLeft(): Int? = remainingMillis()?.let { ((it + 59_999) / 60_000).toInt() }

    companion object {
        val CHOICES = listOf(15, 30, 45, 60, 90, 120)
    }
}

/** What the player needs from its window: the kept choices, the sleep timer and the window's keyboard shortcuts. */
class PlayerSetup(val settings: DesktopSettings, val sleep: SleepTimer, val shortcuts: PlayerShortcuts = PlayerShortcuts(), val shape: WindowShape = WindowShape(), val onClose: () -> Unit = {})

/** Without a window's own (a player on its own, in a test), choices are kept in memory only. */
val LocalPlayerSetup = staticCompositionLocalOf { PlayerSetup(DesktopSettings(file = null), SleepTimer()) }

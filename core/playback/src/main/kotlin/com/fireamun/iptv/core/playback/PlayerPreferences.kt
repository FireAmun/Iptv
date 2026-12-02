package com.fireamun.iptv.core.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** How the picture fills the screen. */
enum class PictureMode {
    /** The whole picture, with black bars when shapes differ. */
    FIT,
    /** Fills the screen and crops the edges. */
    FILL,
    /** Fills the screen and may distort the picture. */
    STRETCH;

    @OptIn(UnstableApi::class)
    internal fun resizeMode(): Int = when (this) {
        FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
}

/**
 * Choices kept for every video on this device. Languages are what the user last picked in the player:
 * null means automatic; [subtitlesOff] means subtitles stay off until a track or Auto is chosen again.
 */
data class PlayerChoices(
    val picture: PictureMode = PictureMode.FIT,
    val audioLanguage: String? = null,
    val subtitleLanguage: String? = null,
    val subtitlesOff: Boolean = false,
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    /** When an episode ends, the next one in its list starts after a short countdown. */
    val autoplayNext: Boolean = true,
) {
    /**
     * Starts a new player with the remembered languages. Without one, the player's own defaults
     * (such as the system caption language) stay as they are.
     */
    fun applyTo(parameters: TrackSelectionParameters): TrackSelectionParameters = parameters.buildUpon().apply {
        audioLanguage?.let { setPreferredAudioLanguage(it) }
        if (subtitlesOff) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) else subtitleLanguage?.let { setPreferredTextLanguage(it) }
    }.build()

    val remembersLanguages get() = audioLanguage != null || subtitleLanguage != null || subtitlesOff
}

/** A track's language as a short tag, or null when the stream does not say. */
fun trackLanguage(language: String?): String? {
    val tag = language?.trim()?.takeIf { it.isNotEmpty() && it.length <= 35 } ?: return null
    if (tag.lowercase(Locale.ROOT) in setOf("und", "mul", "zxx", "mis")) return null
    if (!tag.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }) return null
    return Locale.forLanguageTag(tag.replace('_', '-')).toLanguageTag().takeIf { it != "und" }
}

/** Stored in this app's private settings; nothing here leaves the device. */
class PlayerPreferences private constructor(context: Context) {
    private val stored = context.getSharedPreferences("player_choices", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(read())
    val choices: StateFlow<PlayerChoices> = mutable

    private fun read() = PlayerChoices(
        PictureMode.entries.firstOrNull { it.name == stored.getString(PICTURE, null) } ?: PictureMode.FIT,
        trackLanguage(stored.getString(AUDIO, null)),
        trackLanguage(stored.getString(SUBTITLES, null)),
        stored.getBoolean(SUBTITLES_OFF, false),
        SubtitleStyle(
            stored.getBoolean(STYLE_DEVICE, true),
            enumOr(stored.getString(STYLE_SIZE, null), SubtitleSize.NORMAL),
            enumOr(stored.getString(STYLE_COLOUR, null), SubtitleColour.WHITE),
            enumOr(stored.getString(STYLE_BACKGROUND, null), SubtitleBackground.OUTLINE),
            enumOr(stored.getString(STYLE_POSITION, null), SubtitlePosition.NORMAL),
        ),
        stored.getBoolean(AUTOPLAY_NEXT, true),
    )

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T = enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private fun save(change: (PlayerChoices) -> PlayerChoices) = synchronized(this) {
        val next = change(mutable.value)
        stored.edit().putString(PICTURE, next.picture.name).putString(AUDIO, next.audioLanguage)
            .putString(SUBTITLES, next.subtitleLanguage).putBoolean(SUBTITLES_OFF, next.subtitlesOff)
            .putBoolean(STYLE_DEVICE, next.subtitleStyle.followDevice).putString(STYLE_SIZE, next.subtitleStyle.size.name)
            .putString(STYLE_COLOUR, next.subtitleStyle.colour.name).putString(STYLE_BACKGROUND, next.subtitleStyle.background.name)
            .putString(STYLE_POSITION, next.subtitleStyle.position.name).putBoolean(AUTOPLAY_NEXT, next.autoplayNext).apply()
        mutable.value = next
    }

    fun setPicture(mode: PictureMode) = save { it.copy(picture = mode) }
    fun setAutoplayNext(on: Boolean) = save { it.copy(autoplayNext = on) }
    fun setSubtitleStyle(change: (SubtitleStyle) -> SubtitleStyle) = save { it.copy(subtitleStyle = change(it.subtitleStyle)) }
    /** A picked audio track's language, or null for Auto. A track without a language changes nothing. */
    fun audioChosen(language: String?, automatic: Boolean) {
        if (automatic) save { it.copy(audioLanguage = null) }
        else trackLanguage(language)?.let { tag -> save { it.copy(audioLanguage = tag) } }
    }
    /** Off is kept until subtitles are turned on again; a track without a language turns them on but keeps no language. */
    fun subtitlesChosen(language: String?, automatic: Boolean, off: Boolean) = when {
        off -> save { it.copy(subtitleLanguage = null, subtitlesOff = true) }
        automatic -> save { it.copy(subtitleLanguage = null, subtitlesOff = false) }
        else -> save { it.copy(subtitleLanguage = trackLanguage(language) ?: it.subtitleLanguage, subtitlesOff = false) }
    }
    fun forgetLanguages() = save { it.copy(audioLanguage = null, subtitleLanguage = null, subtitlesOff = false) }
    /** Back to the defaults; used when app data is reset and by tests. */
    fun reset() = save { PlayerChoices() }

    companion object {
        private const val PICTURE = "picture"
        private const val AUDIO = "audio_language"
        private const val SUBTITLES = "subtitle_language"
        private const val SUBTITLES_OFF = "subtitles_off"
        private const val STYLE_DEVICE = "subtitle_style_device"
        private const val STYLE_SIZE = "subtitle_style_size"
        private const val STYLE_COLOUR = "subtitle_style_colour"
        private const val STYLE_BACKGROUND = "subtitle_style_background"
        private const val STYLE_POSITION = "subtitle_style_position"
        private const val AUTOPLAY_NEXT = "autoplay_next"
        @Volatile private var instance: PlayerPreferences? = null
        fun get(context: Context): PlayerPreferences = instance ?: synchronized(this) {
            instance ?: PlayerPreferences(context.applicationContext).also { instance = it }
        }
    }
}

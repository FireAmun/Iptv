package com.fireamun.iptv.core.designsystem

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** App-wide text size, multiplied with the size chosen in Android's own settings. */
enum class TextSize(val scale: Float) { SMALL(0.9f), NORMAL(1f), LARGE(1.15f), EXTRA_LARGE(1.3f) }

/**
 * The highlight colour used for focus, selection and main buttons. [bright] sits on dark surfaces and artwork,
 * [deep] on the light theme's cream background; both keep readable contrast there.
 */
enum class AccentColour(val bright: Color, val deep: Color) {
    SAFFRON(Cinema.Saffron, Cinema.LightFocus),
    TEAL(Color(0xFF5FD4C4), Color(0xFF00695C)),
    CORAL(Color(0xFFFF8A73), Color(0xFFA8331A)),
    VIOLET(Color(0xFFC3A6FF), Color(0xFF5B3BA8)),
    SKY(Color(0xFF7CC4FF), Color(0xFF0B5C99));

    internal val darkPalette by lazy { Cinema.Dark.copy(focus = bright) }
    internal val lightPalette by lazy { Cinema.Light.copy(focus = deep) }
}

/** The page the app opens on once a playlist is loaded. */
enum class StartPage { LIVE, MOVIES, SERIES, FAVOURITES }

/** How live channels are listed. */
enum class LiveLayout { LIST, GRID }

data class DisplayChoices(
    val textSize: TextSize = TextSize.NORMAL,
    val accent: AccentColour = AccentColour.SAFFRON,
    val startPage: StartPage = StartPage.LIVE,
    val liveLayout: LiveLayout = LiveLayout.LIST,
    val liveLogos: Boolean = true,
)

/** The accent for everything below; the app provides the saved choice at its root. */
val LocalAccent = staticCompositionLocalOf { AccentColour.SAFFRON }

/** Display choices kept in this app's private settings; nothing here leaves the device. */
class DisplayPreferences private constructor(context: Context) {
    private val stored = context.getSharedPreferences("display_choices", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(read())
    val choices: StateFlow<DisplayChoices> = mutable

    private fun read() = DisplayChoices(
        enumOr(stored.getString(TEXT_SIZE, null), TextSize.NORMAL),
        enumOr(stored.getString(ACCENT, null), AccentColour.SAFFRON),
        enumOr(stored.getString(START_PAGE, null), StartPage.LIVE),
        enumOr(stored.getString(LIVE_LAYOUT, null), LiveLayout.LIST),
        stored.getBoolean(LIVE_LOGOS, true),
    )

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T = enumValues<T>().firstOrNull { it.name == name } ?: fallback

    fun update(change: (DisplayChoices) -> DisplayChoices) = synchronized(this) {
        val next = change(mutable.value)
        // Written at once: a text size change recreates the screen, which reads the size while attaching.
        stored.edit().putString(TEXT_SIZE, next.textSize.name).putString(ACCENT, next.accent.name)
            .putString(START_PAGE, next.startPage.name).putString(LIVE_LAYOUT, next.liveLayout.name)
            .putBoolean(LIVE_LOGOS, next.liveLogos).commit()
        mutable.value = next
    }

    /** Back to the defaults; used by tests. */
    fun reset() = update { DisplayChoices() }

    companion object {
        private const val TEXT_SIZE = "text_size"
        private const val ACCENT = "accent"
        private const val START_PAGE = "start_page"
        private const val LIVE_LAYOUT = "live_layout"
        private const val LIVE_LOGOS = "live_logos"
        @Volatile private var instance: DisplayPreferences? = null
        fun get(context: Context): DisplayPreferences = instance ?: synchronized(this) {
            instance ?: DisplayPreferences(context.applicationContext).also { instance = it }
        }

        /**
         * [base] with the chosen text size applied to its font scale, for an activity's attachBaseContext. Dialogs and
         * the video player read sizes from the activity's configuration, so the size reaches every screen.
         */
        fun withTextSize(base: Context): Context {
            val scale = get(base.applicationContext ?: base).choices.value.textSize.scale
            if (scale == 1f) return base
            // Only the font scale is overridden: a full copy would pin the old orientation and screen size when the
            // phone screen handles a rotation itself.
            val config = Configuration().apply { fontScale = base.resources.configuration.fontScale * scale }
            return base.createConfigurationContext(config)
        }
    }
}

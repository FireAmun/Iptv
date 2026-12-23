package com.fireamun.iptv.core.designsystem

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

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

/** The page the app opens on once a playlist is loaded. Only the phone has [HOME]; elsewhere it means Live TV. */
enum class StartPage { HOME, LIVE, MOVIES, SERIES, FAVOURITES }

/** How live channels are listed. */
enum class LiveLayout { LIST, GRID }

data class DisplayChoices(
    val textSize: TextSize = TextSize.NORMAL,
    val accent: AccentColour = AccentColour.SAFFRON,
    val startPage: StartPage = StartPage.HOME,
    val liveLayout: LiveLayout = LiveLayout.LIST,
    val liveLogos: Boolean = true,
)

/** The accent for everything below; the app provides the saved choice at its root. */
val LocalAccent = staticCompositionLocalOf { AccentColour.SAFFRON }

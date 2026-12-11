package com.fireamun.iptv.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.*

// What the shared design system (src/shared) needs from Android. The Windows app has its own versions of these in
// desktop/src/main/kotlin/com/fireamun/iptv/core/designsystem/CinemaPlatform.kt.

/** True while the app shows its dark colours. */
@Composable
fun cinemaDark(): Boolean = isSystemInDarkTheme()

@Composable
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
fun cinemaFont(): FontFamily {
    val resource = if (LocalConfiguration.current.locales[0].language == "ar") R.font.cairo else R.font.manrope
    return remember(resource) { FontFamily(listOf(400, 500, 600, 700, 800).map { weight ->
        Font(resource, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    }) }
}

@Composable
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
fun amarBrandFont(): FontFamily = remember {
    FontFamily(Font(R.font.manrope, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800))))
}

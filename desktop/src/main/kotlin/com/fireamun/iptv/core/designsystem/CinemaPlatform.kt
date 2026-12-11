package com.fireamun.iptv.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

// What the Android app's design system (core/designsystem/src/shared, compiled into this module too) needs from
// Windows. Android's own versions are in core/designsystem/src/main.

/** The light or dark choice made in Settings; null follows Windows. */
val LocalDarkChoice = staticCompositionLocalOf<Boolean?> { null }

/** Whether the app is in Arabic, which has its own font. */
val LocalArabic = staticCompositionLocalOf { false }

/** True while the app shows its dark colours. */
@Composable
fun cinemaDark(): Boolean = LocalDarkChoice.current ?: isSystemInDarkTheme()

/** Manrope, or Cairo in Arabic, as on Android. Letters the font lacks, such as Arabic names while the app is in English, come from a Windows font. */
@Composable
fun cinemaFont(): FontFamily = if (LocalArabic.current) cairo else manrope

@Composable
fun amarBrandFont(): FontFamily = manrope

// One variable font file per family, bundled from the Android app's resources (see desktop/build.gradle.kts).
private fun weights(file: String): List<Font> = listOf(400, 500, 600, 700, 800).map { weight ->
    Font("font/$file", FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
}

private val manrope by lazy { FontFamily(weights("manrope.ttf")) }
private val cairo by lazy { FontFamily(weights("cairo.ttf")) }

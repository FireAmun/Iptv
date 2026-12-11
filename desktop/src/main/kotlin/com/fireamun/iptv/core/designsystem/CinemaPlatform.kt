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

/** True while the app shows its dark colours. */
@Composable
fun cinemaDark(): Boolean = LocalDarkChoice.current ?: isSystemInDarkTheme()

/** Manrope. Letters it lacks, such as Arabic channel names, come from a Windows font. */
@Composable
fun cinemaFont(): FontFamily = manrope

@Composable
fun amarBrandFont(): FontFamily = manrope

// One variable font file per family, bundled from the Android app's resources (see desktop/build.gradle.kts).
private fun weights(file: String): List<Font> = listOf(400, 500, 600, 700, 800).map { weight ->
    Font("font/$file", FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
}

private val manrope by lazy { FontFamily(weights("manrope.ttf")) }

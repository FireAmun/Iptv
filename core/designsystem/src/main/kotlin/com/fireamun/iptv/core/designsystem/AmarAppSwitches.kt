package com.fireamun.iptv.core.designsystem

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Arabic or English, showing the language the app is in. */
@Composable
fun AmarLanguageSwitch(onFlip: () -> Unit, modifier: Modifier = Modifier, tag: String = "language_switch", remote: Boolean = false) {
    val arabic = LocalConfiguration.current.locales[0].language == "ar"
    val style = TextStyle(fontFamily = cinemaFont(), fontWeight = FontWeight.Bold, fontSize = 16.sp)
    AmarSwitch(stringResource(R.string.switch_language),
        AmarSwitchSide(stringResource(R.string.switch_arabic), "language_ar") { BasicText("ع", style = style.copy(color = it, fontSize = 18.sp)) },
        AmarSwitchSide(stringResource(R.string.switch_english), "language_en") { BasicText("EN", style = style.copy(color = it)) },
        secondChosen = !arabic, onFlip = onFlip, modifier = modifier.testTag(tag), remote = remote)
}

/** Light or dark, showing the mode the app is in. */
@Composable
fun AmarAppearanceSwitch(onFlip: () -> Unit, modifier: Modifier = Modifier, tag: String = "appearance_switch", remote: Boolean = false) {
    AmarSwitch(stringResource(R.string.switch_appearance),
        AmarSwitchSide(stringResource(R.string.switch_light), "appearance_light") { CinemaIcon(CinemaSymbol.SUN, Modifier.size(22.dp), it) },
        AmarSwitchSide(stringResource(R.string.switch_dark), "appearance_dark") { CinemaIcon(CinemaSymbol.MOON, Modifier.size(22.dp), it) },
        secondChosen = cinemaDark(), onFlip = onFlip, modifier = modifier.testTag(tag), remote = remote)
}

package com.fireamun.iptv.core.designsystem

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** The app's name as it is written everywhere, in every language. */
const val AMAR_APP_NAME = "Amar Iptv"

@Composable
fun AmarWordmark(color: Color, modifier: Modifier = Modifier, fontSize: TextUnit = 24.sp) {
    BasicText(AMAR_APP_NAME, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = color, fontFamily = amarBrandFont(), fontWeight = FontWeight.ExtraBold,
            fontSize = fontSize, letterSpacing = (-.7).sp, textDirection = TextDirection.Ltr))
}

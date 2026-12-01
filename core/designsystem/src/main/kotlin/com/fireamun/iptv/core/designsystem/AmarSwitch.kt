package com.fireamun.iptv.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One side of an [AmarSwitch]. */
class AmarSwitchSide(val name: String, val tag: String, val content: @Composable (Color) -> Unit)

/**
 * Two choices side by side with the current one filled in, so the control shows where the app is now rather than
 * where a press will take it. A remote's OK (or a screen reader's double tap) flips it; a tap on the other side
 * switches and a tap on the side already chosen does nothing. [remote] keeps it focusable even in touch mode, as TV
 * screens need for the remote.
 */
@Composable
fun AmarSwitch(label: String, first: AmarSwitchSide, second: AmarSwitchSide, secondChosen: Boolean, onFlip: () -> Unit, modifier: Modifier = Modifier, remote: Boolean = false) {
    val p = cinemaPalette()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val flip by rememberUpdatedState(onFlip)
    val shape = RoundedCornerShape(50)
    Row(modifier
        .heightIn(min = 48.dp)
        .border(if (focused) 3.dp else 1.dp, if (focused) p.focus else p.outline.copy(alpha = .6f), shape)
        .background(p.panel, shape)
        .focusProperties { if (remote) canFocus = true }
        .toggleable(value = secondChosen, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = { onFlip() })
        .semantics { contentDescription = label; stateDescription = if (secondChosen) second.name else first.name }
        .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        listOf(first to !secondChosen, second to secondChosen).forEach { (side, chosen) ->
            Box(Modifier
                .testTag(side.tag)
                .background(if (chosen) p.focus else Color.Transparent, shape)
                .pointerInput(chosen) { detectTapGestures { if (!chosen) flip() } }
                .heightIn(min = 40.dp)
                .widthIn(min = 52.dp)
                .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center) {
                // The switch itself announces its name and current side; the short marks would only repeat them.
                Box(Modifier.clearAndSetSemantics { }) { side.content(if (chosen) p.background else p.muted) }
            }
        }
    }
}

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
        secondChosen = isSystemInDarkTheme(), onFlip = onFlip, modifier = modifier.testTag(tag), remote = remote)
}

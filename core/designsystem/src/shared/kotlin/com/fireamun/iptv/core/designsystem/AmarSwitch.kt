package com.fireamun.iptv.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/** One side of an [AmarSwitch]. */
class AmarSwitchSide(val name: String, val tag: String, val content: @Composable (Color) -> Unit)

/**
 * Two choices side by side with the current one filled in, so the control shows where the app is now rather than
 * where a press will take it. A remote's OK (or a screen reader's double tap) flips it; a tap on the other side
 * switches and a tap on the side already chosen does nothing. [remote] keeps it focusable even in touch mode, as TV
 * screens need for the remote. Like the app's buttons, it lights up under the pointer or focus, shows a hand pointer
 * and gives a little when pressed; the chosen side's colour moves over smoothly.
 */
@Composable
fun AmarSwitch(label: String, first: AmarSwitchSide, second: AmarSwitchSide, secondChosen: Boolean, onFlip: () -> Unit, modifier: Modifier = Modifier, remote: Boolean = false) {
    val p = cinemaPalette()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val flip by rememberUpdatedState(onFlip)
    val shape = RoundedCornerShape(50)
    val frame by animateColorAsState(if (focused || hovered) p.focus else p.outline.copy(alpha = .6f), tween(MOTION_MS))
    val surface by animateColorAsState(if (hovered) p.raised else p.panel, tween(MOTION_MS))
    val give by animateFloatAsState(if (pressed) .96f else 1f, tween(MOTION_MS / 2))
    Row(modifier
        .scale(give)
        .heightIn(min = 48.dp)
        .border(if (focused) 3.dp else if (hovered) 2.dp else 1.dp, frame, shape)
        .background(surface, shape)
        .focusProperties { if (remote) canFocus = true }
        .hoverable(interaction)
        .pointerHoverIcon(PointerIcon.Hand)
        .toggleable(value = secondChosen, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = { onFlip() })
        .semantics { contentDescription = label; stateDescription = if (secondChosen) second.name else first.name }
        .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        listOf(first to !secondChosen, second to secondChosen).forEach { (side, chosen) ->
            val fill by animateColorAsState(if (chosen) p.focus else Color.Transparent, tween(MOTION_MS))
            val mark by animateColorAsState(if (chosen) p.background else p.muted, tween(MOTION_MS))
            Box(Modifier
                .testTag(side.tag)
                .background(fill, shape)
                .pointerInput(chosen) { detectTapGestures { if (!chosen) flip() } }
                .heightIn(min = 40.dp)
                .widthIn(min = 52.dp)
                .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center) {
                // The switch itself announces its name and current side; the short marks would only repeat them.
                Box(Modifier.clearAndSetSemantics { }) { side.content(mark) }
            }
        }
    }
}

private const val MOTION_MS = 180

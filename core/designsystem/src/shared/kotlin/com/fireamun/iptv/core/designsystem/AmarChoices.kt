package com.fireamun.iptv.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One choice in an [AmarChoices] row: its value, its words and an optional colour dot in front. */
class AmarChoice<T>(val value: T, val label: String, val tag: String, val swatch: Color? = null)

/**
 * A row of mutually exclusive choices that wraps on narrow screens. Every choice takes remote focus, the chosen one is
 * filled with the accent, and screen readers hear them as radio buttons.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> AmarChoices(options: List<AmarChoice<T>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val p = cinemaPalette()
    val font = cinemaFont()
    FlowRow(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val chosen = option.value == selected
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(50)
            Row(Modifier
                .focusProperties { canFocus = true }
                .onFocusChanged { focused = it.isFocused }
                .heightIn(min = 44.dp)
                .clip(shape)
                .background(if (chosen) p.focus else p.panel, shape)
                .border(if (focused) 3.dp else 1.dp, if (focused) p.text else p.outline.copy(alpha = .5f), shape)
                .selectable(chosen, role = Role.RadioButton) { onSelect(option.value) }
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag(option.tag),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                option.swatch?.let { colour ->
                    Box(Modifier.size(16.dp).clip(CircleShape).background(colour).border(1.dp, if (chosen) p.background else p.outline, CircleShape))
                }
                BasicText(option.label, style = TextStyle(color = if (chosen) p.background else p.text, fontSize = 16.sp, fontFamily = font,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal))
            }
        }
    }
}

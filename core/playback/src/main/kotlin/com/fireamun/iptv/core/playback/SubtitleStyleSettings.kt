package com.fireamun.iptv.core.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fireamun.iptv.core.designsystem.Cinema
import com.fireamun.iptv.core.designsystem.cinemaFont
import com.fireamun.iptv.core.designsystem.cinemaPalette
import java.util.Locale

/** Subtitle size, colour, background and position, with a preview; part of the Player section of Settings. */
@Composable
internal fun SubtitleStyleSettings(style: SubtitleStyle, onChange: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("subtitle_style"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.subtitle_style_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Choices("subtitle_style", listOf(true to R.string.subtitle_style_device, false to R.string.subtitle_style_custom), style.followDevice) { device ->
            onChange { it.copy(followDevice = device) }
        }
        if (style.followDevice) Text(stringResource(R.string.subtitle_style_device_detail), color = cinemaPalette().muted, style = MaterialTheme.typography.bodySmall)
        else {
            Labelled(R.string.subtitle_size) {
                Choices("subtitle_size", SubtitleSize.entries.map { it to sizeLabel(it) }, style.size) { size -> onChange { it.copy(size = size) } }
            }
            Labelled(R.string.subtitle_colour) {
                Choices("subtitle_colour", SubtitleColour.entries.map { it to colourLabel(it) }, style.colour) { colour -> onChange { it.copy(colour = colour) } }
            }
            Labelled(R.string.subtitle_background) {
                Choices("subtitle_background", SubtitleBackground.entries.map { it to backgroundLabel(it) }, style.background) { background -> onChange { it.copy(background = background) } }
            }
            Labelled(R.string.subtitle_position) {
                Choices("subtitle_position", SubtitlePosition.entries.map { it to positionLabel(it) }, style.position) { position -> onChange { it.copy(position = position) } }
            }
        }
        SubtitlePreview(style)
    }
}

@Composable
private fun Labelled(title: Int, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(title), color = cinemaPalette().muted, style = MaterialTheme.typography.labelLarge)
    content()
}

/** A row of choices that wraps on narrow screens; each one is reachable with a remote. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(tag: String, options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    val p = cinemaPalette()
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val chosen = value == selected
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(50)
            val name = (value as? Enum<*>)?.name?.lowercase(Locale.ROOT) ?: if (value == true) "device" else "custom"
            Box(Modifier
                .focusProperties { canFocus = true }
                .onFocusChanged { focused = it.isFocused }
                .heightIn(min = 44.dp)
                .clip(shape)
                .background(if (chosen) p.focus else p.panel, shape)
                .border(if (focused) 3.dp else 1.dp, if (focused) p.text else p.outline.copy(alpha = .5f), shape)
                .selectable(chosen, role = Role.RadioButton) { onSelect(value) }
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("${tag}_$name"),
                contentAlignment = Alignment.Center) {
                Text(stringResource(label), color = if (chosen) p.background else p.text, fontFamily = cinemaFont(), fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

/** A sample line on a dark picture, drawn as the player will draw it. */
@Composable
private fun SubtitlePreview(style: SubtitleStyle) {
    val custom = !style.followDevice
    val colour = if (custom) Color(style.colour.argb) else Color.White
    val outline = !custom || style.background == SubtitleBackground.OUTLINE
    val text = TextStyle(color = colour, fontSize = (18 * (if (custom) style.size.scale else 1f)).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        fontFamily = cinemaFont(), shadow = if (outline) Shadow(Color.Black, Offset(2f, 2f), 3f) else null)
    Box(Modifier.fillMaxWidth().height(150.dp).background(previewBackdrop(), RoundedCornerShape(12.dp)).testTag("subtitle_preview"), contentAlignment = Alignment.BottomCenter) {
        Text(stringResource(R.string.subtitle_preview), style = text, modifier = Modifier
            .padding(bottom = if (custom && style.position == SubtitlePosition.RAISED) 36.dp else 12.dp, start = 12.dp, end = 12.dp)
            .then(if (custom && style.background == SubtitleBackground.BOX) Modifier.background(Color.Black.copy(alpha = .8f), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier))
    }
}

private fun previewBackdrop() = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Cinema.Jet, Cinema.Charcoal, Cinema.Night))

private fun sizeLabel(size: SubtitleSize) = when (size) {
    SubtitleSize.SMALL -> R.string.subtitle_size_small
    SubtitleSize.NORMAL -> R.string.subtitle_size_normal
    SubtitleSize.LARGE -> R.string.subtitle_size_large
    SubtitleSize.EXTRA_LARGE -> R.string.subtitle_size_extra_large
}
private fun colourLabel(colour: SubtitleColour) = when (colour) {
    SubtitleColour.WHITE -> R.string.subtitle_colour_white
    SubtitleColour.YELLOW -> R.string.subtitle_colour_yellow
}
private fun backgroundLabel(background: SubtitleBackground) = when (background) {
    SubtitleBackground.NONE -> R.string.subtitle_background_none
    SubtitleBackground.OUTLINE -> R.string.subtitle_background_outline
    SubtitleBackground.BOX -> R.string.subtitle_background_box
}
private fun positionLabel(position: SubtitlePosition) = when (position) {
    SubtitlePosition.NORMAL -> R.string.subtitle_position_normal
    SubtitlePosition.RAISED -> R.string.subtitle_position_raised
}

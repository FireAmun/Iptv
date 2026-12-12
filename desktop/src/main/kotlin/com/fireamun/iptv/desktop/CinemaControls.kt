package com.fireamun.iptv.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fireamun.iptv.core.designsystem.Cinema
import com.fireamun.iptv.core.designsystem.CinemaIcon
import com.fireamun.iptv.core.designsystem.CinemaSymbol
import com.fireamun.iptv.core.designsystem.cinemaAccent
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.designsystem.remoteTyping

// The Android app's buttons, cards and dialogs (ui/tv CinemaButton, LibraryBrowser BrowserTarget), for a mouse: what the
// remote's focus shows on a TV, the pointer shows here.

/**
 * A pressable area with the app's rounded look. [quiet] ones show no frame until the pointer or keyboard is on them;
 * without [fill] the pointer changes only the frame, for one drawn over a colour of its own.
 */
@Composable
internal fun CinemaTarget(onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, quiet: Boolean = false, enabled: Boolean = true,
    radius: Dp = 14.dp, fill: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val p = cinemaPalette()
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val lit = enabled && (hovered || focused)
    val shape = RoundedCornerShape(radius)
    Box(modifier.clip(shape)
        .background(if (lit && fill) p.raised else if (selected) p.focus.copy(alpha = .10f) else if (quiet) Color.Transparent else p.panel)
        .border(if (lit) 2.dp else 1.dp, if (lit) p.focus else if (quiet) Color.Transparent else p.outline.copy(alpha = .2f), shape)
        .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
        .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick), content = content)
}

/** The app's button: filled with the accent when [primary], otherwise on the panel colour with a thin outline. */
@Composable
internal fun CinemaButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: CinemaSymbol? = null, enabled: Boolean = true,
    primary: Boolean = false, danger: Boolean = false) {
    val p = cinemaPalette()
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val lit = enabled && (hovered || focused)
    val content = if (primary) Cinema.Night else if (danger) p.error else p.text
    Button(onClick, modifier.heightIn(min = 44.dp).hoverable(source).pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default), enabled = enabled,
        interactionSource = source, shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (primary) cinemaAccent() else if (lit) p.raised else p.panel, contentColor = content,
            disabledContainerColor = if (primary) cinemaAccent().copy(alpha = .35f) else p.panel, disabledContentColor = if (primary) Cinema.Night.copy(alpha = .6f) else p.muted.copy(alpha = .5f)),
        elevation = null, border = BorderStroke(if (lit) 2.dp else 1.dp, if (lit) { if (primary) p.text else p.focus } else if (primary) Color.Transparent else p.outline.copy(alpha = .45f)),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
        icon?.let { CinemaIcon(it, Modifier.size(20.dp), tint = LocalContentColor.current); Spacer(Modifier.width(8.dp)) }
        Text(label, fontSize = 15.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A button that is only an icon; [label] is what screen readers hear. */
@Composable
internal fun CinemaIconButton(symbol: CinemaSymbol, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    selected: Boolean = false, tint: Color? = null, size: Dp = 44.dp, quiet: Boolean = true, round: Boolean = false) {
    val p = cinemaPalette()
    CinemaTarget(onClick, modifier.size(size).semantics { contentDescription = label }, selected = selected, quiet = quiet, enabled = enabled, radius = if (round) size / 2 else 14.dp, fill = !round) {
        CinemaIcon(symbol, Modifier.align(Alignment.Center).size(if (size < 40.dp) 18.dp else 22.dp),
            tint = (tint ?: if (selected) p.focus else p.text).let { if (enabled) it else it.copy(alpha = .35f) })
    }
}

/** A filter such as a category: filled when chosen, outlined otherwise, as the Android category row. */
@Composable
internal fun CinemaChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = cinemaPalette()
    FilterChip(selected, onClick, label = { Text(label, Modifier.widthIn(max = 220.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier.pointerHoverIcon(PointerIcon.Hand), shape = RoundedCornerShape(8.dp),
        colors = FilterChipDefaults.filterChipColors(containerColor = Color.Transparent, labelColor = p.muted, selectedContainerColor = p.raised, selectedLabelColor = p.text),
        border = FilterChipDefaults.filterChipBorder(true, selected, borderColor = p.outline.copy(alpha = .45f), selectedBorderColor = Color.Transparent))
}

/** A text box with the app's rounded look and accent border. An [address] (or a login) reads from left to right in Arabic too. */
@Composable
internal fun CinemaField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, label: String? = null, hint: String? = null, icon: CinemaSymbol? = null,
    error: Boolean = false, hidden: VisualTransformation = VisualTransformation.None, address: Boolean = false, trailing: (@Composable () -> Unit)? = null) {
    val p = cinemaPalette()
    // A paired phone can type into the box while it has the keyboard; nothing is read back to the phone.
    OutlinedTextField(value, onChange, modifier.heightIn(min = 52.dp).remoteTyping(value, onChange), singleLine = true, isError = error, shape = RoundedCornerShape(12.dp),
        label = label?.let { { Text(it) } }, placeholder = hint?.let { { Text(it) } }, leadingIcon = icon?.let { { CinemaIcon(it, tint = p.muted) } },
        trailingIcon = trailing, visualTransformation = hidden,
        textStyle = LocalTextStyle.current.let { if (address && LocalLayoutDirection.current == LayoutDirection.Rtl) it.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Right) else it },
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = p.background, unfocusedContainerColor = p.background, errorContainerColor = p.background,
            focusedBorderColor = p.focus, unfocusedBorderColor = p.outline.copy(alpha = .45f), focusedLabelColor = p.focus, unfocusedLabelColor = p.muted,
            unfocusedPlaceholderColor = p.muted, focusedPlaceholderColor = p.muted, cursorColor = p.focus))
}

/** A settings section, as the Android app's cards. */
@Composable
internal fun CinemaCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = cinemaPalette()
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = p.panel, contentColor = p.text) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

/** A dialog on the panel colour with its [actions] at the end; its [content] scrolls when the window is short. */
@Composable
internal fun CinemaDialog(title: String, onDismiss: () -> Unit, actions: @Composable RowScope.() -> Unit, width: Dp = 520.dp, content: @Composable ColumnScope.() -> Unit) {
    val p = cinemaPalette()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // A paired phone's keys come here while the dialog is on top; its Back closes it.
        RemoteRoot(back = onDismiss)
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            Surface(Modifier.padding(16.dp).widthIn(max = width).fillMaxWidth().heightIn(max = (maxHeight - 32.dp).coerceAtMost(720.dp)), shape = RoundedCornerShape(22.dp), color = p.panel,
                contentColor = p.text, border = BorderStroke(1.dp, p.outline.copy(alpha = .3f))) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(title, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val scroll = rememberScrollState()
                    Box(Modifier.weight(1f, fill = false)) {
                        Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
                        // In the dialog's margin, when there is more to read than fits.
                        if (scroll.maxValue in 1 until Int.MAX_VALUE) VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).matchParentSize().wrapContentWidth(Alignment.End).offset(x = 16.dp), style = cinemaScrollbar())
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, content = actions)
                }
            }
        }
    }
}

/** A question with one action and Cancel. */
@Composable
internal fun CinemaQuestion(title: String, text: String, action: String, tag: String, onAction: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false) =
    CinemaDialog(title, onDismiss, actions = {
        CinemaButton(Words.cancel(), onDismiss)
        CinemaButton(action, onAction, Modifier.testTag(tag), primary = !danger, danger = danger)
    }) { Text(text, color = cinemaPalette().muted) }

/** A thin bar with a round thumb, as the Android player's seek bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CinemaSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f, onDone: () -> Unit = {}) {
    val p = cinemaPalette()
    val accent = cinemaAccent()
    Slider(value.coerceIn(range), onChange, modifier.height(28.dp), valueRange = range, onValueChangeFinished = onDone,
        thumb = { Box(Modifier.size(16.dp).background(accent, CircleShape)) },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (span <= 0f) 0f else ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(p.outline.copy(alpha = .6f))) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(accent))
            }
        })
}

/** A menu on the panel colour, used for a playlist's actions and the player's choices. */
@Composable
internal fun CinemaMenu(open: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = cinemaPalette()
    DropdownMenu(open, onDismiss, shape = RoundedCornerShape(14.dp), containerColor = p.panel, border = BorderStroke(1.dp, p.outline.copy(alpha = .45f)), content = content)
}

@Composable
internal fun CinemaMenuItem(label: String, tag: String, icon: CinemaSymbol? = null, chosen: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val p = cinemaPalette()
    val colour = if (danger) p.error else if (chosen) p.focus else p.text
    DropdownMenuItem(text = { Text(label, color = colour, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium) }, onClick = onClick, modifier = Modifier.testTag(tag).then(if (chosen) Modifier.semantics { selected = true } else Modifier),
        leadingIcon = icon?.let { { CinemaIcon(it, Modifier.size(20.dp), tint = colour) } }, trailingIcon = if (chosen) { { CinemaIcon(CinemaSymbol.CHECK, Modifier.size(18.dp), tint = p.focus) } } else null)
}

package com.fireamun.iptv.core.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The card over the picture while a stream opens, waits, reconnects or has stopped: a turning ring while it waits, a
 * mark when it stopped, [title], an optional [detail] and the platform's own Try again button in [action]. It is always
 * dark, as it sits on video, and screen readers hear it change.
 */
@Composable
fun PlaybackCueCard(title: String, detail: String?, waiting: Boolean, modifier: Modifier = Modifier, large: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val ring = if (large) 52.dp else 40.dp
    Column(modifier.widthIn(max = if (large) 560.dp else 420.dp)
        .background(Cinema.Night.copy(alpha = .86f), RoundedCornerShape(18.dp))
        .border(1.dp, Cinema.Sand.copy(alpha = .22f), RoundedCornerShape(18.dp))
        .padding(horizontal = if (large) 32.dp else 22.dp, vertical = if (large) 24.dp else 18.dp)
        .semantics(mergeDescendants = false) { liveRegion = LiveRegionMode.Polite }
        .testTag("playback_cue"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (large) 12.dp else 10.dp)) {
        if (waiting) WaitingRing(ring) else StoppedMark(ring)
        BasicText(title, Modifier.testTag("playback_cue_title"), style = TextStyle(color = Cinema.Cream, fontSize = if (large) 22.sp else 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center))
        detail?.let { BasicText(it, Modifier.testTag("playback_cue_detail"), style = TextStyle(color = Cinema.Sand, fontSize = if (large) 17.sp else 14.sp, textAlign = TextAlign.Center, lineHeight = if (large) 24.sp else 20.sp)) }
        action?.let { Box(Modifier.padding(top = 4.dp)) { it() } }
    }
}

@Composable
private fun WaitingRing(size: Dp) {
    val turn by rememberInfiniteTransition(label = "cue").animateFloat(0f, 360f, infiniteRepeatable(tween(1_100, easing = LinearEasing), RepeatMode.Restart), label = "turn")
    val accent = cinemaAccent()
    Canvas(Modifier.size(size).testTag("playback_cue_spinner")) {
        val stroke = size.toPx() * .1f
        drawArc(Cinema.Sand.copy(alpha = .18f), 0f, 360f, false, style = Stroke(stroke))
        drawArc(accent, turn - 90f, 100f, false, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
private fun StoppedMark(size: Dp) {
    val colour = Color(0xFFFFB4AB)
    Canvas(Modifier.size(size)) {
        val stroke = size.toPx() * .09f
        drawCircle(colour, this.size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
        val x = this.size.width / 2
        drawLine(colour, Offset(x, this.size.height * .27f), Offset(x, this.size.height * .58f), stroke, StrokeCap.Round)
        drawCircle(colour, stroke * .62f, Offset(x, this.size.height * .73f))
    }
}

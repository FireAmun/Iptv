package com.fireamun.iptv.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

enum class CinemaSymbol {
    SEARCH, LIVE, MOVIES, SERIES, FAVOURITE, FAVOURITE_FILLED, SETTINGS, CATEGORIES,
    CHECK, CLOSE, BACK, ADD, REFRESH, FILE, LINK, SERVER, LANGUAGE, APPEARANCE, GUIDE,
    REMOTE, CHEVRON_UP, PLAY_PAUSE, SUN, MOON, PLAY, PAUSE, VOLUME, MUTED, FULL_SCREEN, LEAVE_FULL_SCREEN, MORE, SUBTITLES,
    AUDIO, QUALITY, SMALL_PLAYER, LEAVE_SMALL_PLAYER, PICTURE, HOME,
}

/** Decorative vector; the containing action supplies its localized accessible label. */
@Composable
fun CinemaIcon(symbol: CinemaSymbol, modifier: Modifier = Modifier, tint: Color = cinemaPalette().text) {
    val mirror = symbol == CinemaSymbol.BACK && LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(24.dp)) {
        val unit = size.minDimension / 24f
        translate((size.width - unit * 24f) / 2f, (size.height - unit * 24f) / 2f) {
            scale(unit, unit, pivot = Offset.Zero) {
                scale(if (mirror) -1f else 1f, 1f, pivot = Offset(12f, 12f)) {
                    val stroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    fun line(x: Float, y: Float, x2: Float, y2: Float) = drawLine(tint, Offset(x, y), Offset(x2, y2), 1.7f, StrokeCap.Round)
                    fun path(vararg points: Float) {
                        drawPath(Path().apply {
                            moveTo(points[0], points[1])
                            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
                        }, tint, style = stroke)
                    }
                    fun box(x: Float, y: Float, w: Float, h: Float, radius: Float = 2f) =
                        drawRoundRect(tint, Offset(x, y), Size(w, h), CornerRadius(radius), style = stroke)
                    when (symbol) {
                        CinemaSymbol.SEARCH -> { drawCircle(tint, 6.5f, Offset(10.5f, 10.5f), style = stroke); line(15.5f, 15.5f, 21f, 21f) }
                        CinemaSymbol.HOME -> { path(3f, 11.5f, 12f, 3.5f, 21f, 11.5f); path(5.5f, 9.5f, 5.5f, 20.5f, 18.5f, 20.5f, 18.5f, 9.5f); path(9.5f, 20.5f, 9.5f, 14.5f, 14.5f, 14.5f, 14.5f, 20.5f) }
                        CinemaSymbol.LIVE -> { box(3f, 6f, 18f, 13f); path(8f, 2f, 12f, 6f, 16f, 2f); line(9f, 22f, 15f, 22f) }
                        CinemaSymbol.MOVIES -> {
                            box(3f, 4f, 18f, 16f); line(3f, 9f, 21f, 9f)
                            line(7f, 4f, 10f, 9f); line(14f, 4f, 17f, 9f)
                        }
                        CinemaSymbol.SERIES -> { box(4f, 8f, 16f, 13f); line(6f, 4.5f, 18f, 4.5f); line(8f, 1.5f, 16f, 1.5f) }
                        CinemaSymbol.FAVOURITE, CinemaSymbol.FAVOURITE_FILLED -> {
                            val heart = Path().apply {
                                moveTo(12f, 21f)
                                cubicTo(9f, 18.5f, 2.5f, 13.5f, 2.5f, 8.5f)
                                cubicTo(2.5f, 2.8f, 9f, 1.7f, 12f, 6f)
                                cubicTo(15f, 1.7f, 21.5f, 2.8f, 21.5f, 8.5f)
                                cubicTo(21.5f, 13.5f, 15f, 18.5f, 12f, 21f); close()
                            }
                            if (symbol == CinemaSymbol.FAVOURITE_FILLED) drawPath(heart, tint) else drawPath(heart, tint, style = stroke)
                        }
                        CinemaSymbol.SETTINGS, CinemaSymbol.APPEARANCE -> {
                            drawCircle(tint, 6f, Offset(12f, 12f), style = stroke)
                            if (symbol == CinemaSymbol.SETTINGS) drawCircle(tint, 2.2f, Offset(12f, 12f), style = stroke)
                            else drawArc(tint, -90f, 180f, useCenter = true, topLeft = Offset(6f, 6f), size = Size(12f, 12f))
                            for (i in 0..7) {
                                val angle = i * kotlin.math.PI / 4
                                val x = kotlin.math.cos(angle).toFloat(); val y = kotlin.math.sin(angle).toFloat()
                                line(12f + x * 8.5f, 12f + y * 8.5f, 12f + x * 10.5f, 12f + y * 10.5f)
                            }
                        }
                        CinemaSymbol.SUN -> {
                            drawCircle(tint, 4.5f, Offset(12f, 12f), style = stroke)
                            for (i in 0..7) {
                                val angle = i * kotlin.math.PI / 4
                                val x = kotlin.math.cos(angle).toFloat(); val y = kotlin.math.sin(angle).toFloat()
                                line(12f + x * 7.5f, 12f + y * 7.5f, 12f + x * 10f, 12f + y * 10f)
                            }
                        }
                        CinemaSymbol.MOON -> drawPath(Path().apply {
                            moveTo(15.5f, 3.5f)
                            cubicTo(9f, 3.5f, 5f, 8f, 5f, 13f)
                            cubicTo(5f, 18f, 9f, 21f, 13.5f, 21f)
                            cubicTo(16.5f, 21f, 19f, 19.5f, 20.5f, 17f)
                            cubicTo(14.5f, 17.5f, 10.5f, 13f, 10.5f, 9f)
                            cubicTo(10.5f, 6.8f, 12.5f, 4.5f, 15.5f, 3.5f); close()
                        }, tint, style = stroke)
                        CinemaSymbol.CATEGORIES -> { for (x in listOf(3f, 14f)) for (y in listOf(3f, 14f)) box(x, y, 7f, 7f, 1f) }
                        CinemaSymbol.CHECK -> path(4f, 12f, 9f, 17f, 20f, 6f)
                        CinemaSymbol.GUIDE -> { box(3f, 4f, 18f, 16f); line(3f, 9f, 21f, 9f); line(7f, 13f, 17f, 13f); line(7f, 16.5f, 13f, 16.5f) }
                        CinemaSymbol.REMOTE -> { box(7f, 2f, 10f, 20f, 3f); drawCircle(tint, 2.6f, Offset(12f, 8f), style = stroke); line(10f, 14f, 10f, 14f); line(14f, 14f, 14f, 14f); line(10f, 17.5f, 14f, 17.5f) }
                        CinemaSymbol.CHEVRON_UP -> path(5f, 15f, 12f, 8f, 19f, 15f)
                        CinemaSymbol.PLAY_PAUSE -> { path(3f, 5f, 12f, 12f, 3f, 19f, 3f, 5f); line(16f, 5f, 16f, 19f); line(20f, 5f, 20f, 19f) }
                        CinemaSymbol.PLAY -> drawPath(Path().apply { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }, tint)
                        CinemaSymbol.PAUSE -> { for (x in listOf(6.5f, 13.5f)) drawRoundRect(tint, Offset(x, 5f), Size(4f, 14f), CornerRadius(1f)) }
                        CinemaSymbol.VOLUME, CinemaSymbol.MUTED -> {
                            path(3f, 9.5f, 7f, 9.5f, 12f, 5f, 12f, 19f, 7f, 14.5f, 3f, 14.5f, 3f, 9.5f)
                            if (symbol == CinemaSymbol.MUTED) { line(16f, 9.5f, 21f, 14.5f); line(21f, 9.5f, 16f, 14.5f) }
                            else {
                                drawArc(tint, -45f, 90f, false, Offset(11f, 8f), Size(8f, 8f), style = stroke)
                                drawArc(tint, -45f, 90f, false, Offset(8f, 4.5f), Size(15f, 15f), style = stroke)
                            }
                        }
                        CinemaSymbol.FULL_SCREEN -> { path(4f, 9f, 4f, 4f, 9f, 4f); path(15f, 4f, 20f, 4f, 20f, 9f); path(20f, 15f, 20f, 20f, 15f, 20f); path(9f, 20f, 4f, 20f, 4f, 15f) }
                        CinemaSymbol.LEAVE_FULL_SCREEN -> { path(9f, 4f, 9f, 9f, 4f, 9f); path(15f, 4f, 15f, 9f, 20f, 9f); path(20f, 15f, 15f, 15f, 15f, 20f); path(4f, 15f, 9f, 15f, 9f, 20f) }
                        CinemaSymbol.SMALL_PLAYER -> { box(3f, 5f, 18f, 14f); drawRoundRect(tint, Offset(11.5f, 11.5f), Size(7f, 5f), CornerRadius(1f)) }
                        CinemaSymbol.LEAVE_SMALL_PLAYER -> { box(3f, 5f, 18f, 14f); path(7f, 12.5f, 7f, 9f, 10.5f, 9f); line(7f, 9f, 13.5f, 15f) }
                        // A frame with arrows out to its sides: how the picture fills the screen.
                        CinemaSymbol.PICTURE -> { box(3f, 5f, 18f, 14f); line(7.5f, 12f, 16.5f, 12f); path(10f, 9.5f, 7.5f, 12f, 10f, 14.5f); path(14f, 9.5f, 16.5f, 12f, 14f, 14.5f) }
                        CinemaSymbol.MORE -> { for (y in listOf(5.5f, 12f, 18.5f)) drawCircle(tint, 1.6f, Offset(12f, y)) }
                        CinemaSymbol.SUBTITLES -> { box(3f, 5f, 18f, 14f); line(6.5f, 12f, 10f, 12f); line(13f, 12f, 17.5f, 12f); line(6.5f, 15.5f, 14f, 15.5f) }
                        CinemaSymbol.AUDIO -> { for ((x, h) in listOf(4f to 4f, 8f to 10f, 12f to 16f, 16f to 8f, 20f to 4f)) line(x, 12f - h / 2, x, 12f + h / 2) }
                        CinemaSymbol.QUALITY -> {
                            box(2.5f, 5f, 19f, 14f)
                            line(6f, 9f, 6f, 15f); line(10f, 9f, 10f, 15f); line(6f, 12f, 10f, 12f)
                            path(16f, 9f, 13.5f, 9f, 13.5f, 15f, 16f, 15f); drawArc(tint, -90f, 180f, false, Offset(13f, 9f), Size(6f, 6f), style = stroke)
                        }
                        CinemaSymbol.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
                        CinemaSymbol.BACK -> { path(13f, 4f, 5f, 12f, 13f, 20f); line(5f, 12f, 21f, 12f) }
                        CinemaSymbol.ADD -> { line(12f, 4f, 12f, 20f); line(4f, 12f, 20f, 12f) }
                        CinemaSymbol.REFRESH -> {
                            drawArc(tint, 35f, 285f, false, Offset(4f, 4f), Size(16f, 16f), style = stroke)
                            path(20f, 3f, 20f, 9f, 14f, 9f)
                        }
                        CinemaSymbol.FILE -> { path(14f, 2f, 5f, 2f, 5f, 22f, 19f, 22f, 19f, 7f, 14f, 2f, 14f, 7f, 19f, 7f); line(8f, 12f, 16f, 12f); line(8f, 16f, 14f, 16f) }
                        CinemaSymbol.LINK -> {
                            drawArc(tint, 45f, 270f, false, Offset(2f, 9f), Size(11f, 11f), style = stroke)
                            drawArc(tint, 225f, 270f, false, Offset(11f, 4f), Size(11f, 11f), style = stroke)
                            line(8f, 16f, 16f, 8f)
                        }
                        CinemaSymbol.SERVER -> { box(3f, 3f, 18f, 7f); box(3f, 14f, 18f, 7f); drawCircle(tint, 1f, Offset(7f, 6.5f)); drawCircle(tint, 1f, Offset(7f, 17.5f)); line(12f, 6.5f, 17f, 6.5f); line(12f, 17.5f, 17f, 17.5f) }
                        CinemaSymbol.LANGUAGE -> {
                            drawCircle(tint, 9f, Offset(12f, 12f), style = stroke)
                            drawOval(tint, Offset(8f, 3f), Size(8f, 18f), style = stroke)
                            line(3f, 12f, 21f, 12f); line(5f, 7f, 19f, 7f); line(5f, 17f, 19f, 17f)
                        }
                    }
                }
            }
        }
    }
}

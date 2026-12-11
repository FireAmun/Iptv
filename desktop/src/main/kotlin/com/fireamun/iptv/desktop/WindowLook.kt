package com.fireamun.iptv.desktop

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import com.fireamun.iptv.core.designsystem.Cinema
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.awt.Window

/** The Android app's icon (app ic_launcher.xml) for the title bar and taskbar. */
internal object AppIcon : Painter() {
    override val intrinsicSize = Size(48f, 48f)
    override fun DrawScope.onDraw() {
        val unit = size.minDimension / 48f
        drawRoundRect(Cinema.Night, cornerRadius = CornerRadius(10f * unit))
        drawPath(Path().apply { moveTo(18f * unit, 12f * unit); lineTo(38f * unit, 24f * unit); lineTo(18f * unit, 36f * unit); close() }, Cinema.Saffron)
    }
}

private interface Dwm : Library {
    fun DwmSetWindowAttribute(window: Pointer, attribute: Int, value: IntByReference, size: Int): Int
}

private val dwm: Dwm? by lazy {
    if (System.getProperty("os.name").orEmpty().startsWith("Windows")) runCatching { Native.load("dwmapi", Dwm::class.java) }.getOrNull() else null
}

/**
 * Gives Windows' own title bar the app's background, so the window is one colour. Windows 10 only knows light and dark;
 * Windows 11 takes the colour itself. Where neither works the title bar stays as Windows draws it.
 */
internal fun styleTitleBar(window: Window, dark: Boolean) {
    val api = dwm ?: return
    runCatching {
        val handle = Native.getWindowPointer(window)
        fun set(attribute: Int, value: Int) = api.DwmSetWindowAttribute(handle, attribute, IntByReference(value), 4)
        set(USE_DARK_MODE, if (dark) 1 else 0)
        set(CAPTION_COLOUR, colourRef(if (dark) Cinema.Night else Cinema.Cream))
    }
}

/** Windows reads colours as blue, green, red. */
private fun colourRef(colour: androidx.compose.ui.graphics.Color): Int =
    (colour.blue * 255).toInt().shl(16) or (colour.green * 255).toInt().shl(8) or (colour.red * 255).toInt()

private const val USE_DARK_MODE = 20
private const val CAPTION_COLOUR = 35

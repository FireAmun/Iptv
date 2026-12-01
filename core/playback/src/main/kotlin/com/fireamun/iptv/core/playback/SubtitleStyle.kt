package com.fireamun.iptv.core.playback

import android.graphics.Color
import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

enum class SubtitleSize(internal val scale: Float) { SMALL(0.75f), NORMAL(1f), LARGE(1.35f), EXTRA_LARGE(1.75f) }
enum class SubtitleColour(internal val argb: Int) { WHITE(Color.WHITE), YELLOW(0xFFFFE14D.toInt()) }
enum class SubtitleBackground { NONE, OUTLINE, BOX }
/** Space below the subtitle as a share of the picture height; Normal matches Media3's own default. */
enum class SubtitlePosition(internal val bottom: Float) { NORMAL(0.08f), RAISED(0.2f) }

/**
 * How subtitles look. [followDevice] (the default) uses the caption style chosen in Android's own settings and keeps a
 * stream's own colours; otherwise the choices here win over both.
 */
data class SubtitleStyle(
    val followDevice: Boolean = true,
    val size: SubtitleSize = SubtitleSize.NORMAL,
    val colour: SubtitleColour = SubtitleColour.WHITE,
    val background: SubtitleBackground = SubtitleBackground.OUTLINE,
    val position: SubtitlePosition = SubtitlePosition.NORMAL,
) {
    @OptIn(UnstableApi::class)
    internal fun caption(): CaptionStyleCompat = CaptionStyleCompat(
        colour.argb,
        if (background == SubtitleBackground.BOX) 0xCC000000.toInt() else Color.TRANSPARENT,
        Color.TRANSPARENT,
        if (background == SubtitleBackground.OUTLINE) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
        Color.BLACK,
        Typeface.DEFAULT_BOLD,
    )

    @OptIn(UnstableApi::class)
    internal fun applyTo(view: SubtitleView) {
        if (followDevice) {
            view.setApplyEmbeddedStyles(true)
            view.setApplyEmbeddedFontSizes(true)
            view.setUserDefaultStyle()
            view.setUserDefaultTextSize()
            view.setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
        } else {
            view.setApplyEmbeddedStyles(false)
            view.setApplyEmbeddedFontSizes(false)
            view.setStyle(caption())
            view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * size.scale)
            view.setBottomPaddingFraction(position.bottom)
        }
    }
}

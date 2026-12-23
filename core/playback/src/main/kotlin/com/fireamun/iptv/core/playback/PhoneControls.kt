package com.fireamun.iptv.core.playback

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView

/** The phone player's controls: they leave together after a few seconds and come back together on a tap. */
object PhoneControls {
    /** Set by device tests, which look at the controls for longer than a viewer does; 0 keeps them on screen. */
    @Volatile var timeoutOverrideMs: Int? = null

    /** Longer for people who asked Android for more time to act. */
    internal fun timeoutMs(context: Context): Int = timeoutOverrideMs
        ?: if (android.os.Build.VERSION.SDK_INT >= 29) context.getSystemService(AccessibilityManager::class.java)
            ?.getRecommendedTimeoutMillis(TIMEOUT_MS, AccessibilityManager.FLAG_CONTENT_CONTROLS) ?: TIMEOUT_MS
        else TIMEOUT_MS

    private const val TIMEOUT_MS = 4_000
}

/** A light shade that deepens only behind the bottom controls, instead of one dark layer over the whole picture. */
@OptIn(UnstableApi::class)
internal fun PlayerView.stylePhoneControls(onVisible: (Boolean) -> Unit) {
    controllerShowTimeoutMs = PhoneControls.timeoutMs(context)
    // All at once, so the buttons drawn over the view leave in the same moment as the view's own.
    findViewById<PlayerControlView>(androidx.media3.ui.R.id.exo_controller)?.setAnimationEnabled(false)
    findViewById<View>(androidx.media3.ui.R.id.exo_controls_background)?.background =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x33000000, 0x33000000, 0x33000000, 0xB3000000.toInt()))
    findViewById<View>(androidx.media3.ui.R.id.exo_bottom_bar)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { onVisible(it == View.VISIBLE) })
}

/** Keeps the view's own controls clear of the system bars and [below] them, and lifts subtitles above them while [visible]. */
@OptIn(UnstableApi::class)
internal fun PlayerView.placePhoneControls(left: Int, right: Int, bottom: Int, below: Int, visible: Boolean) {
    findViewById<View>(androidx.media3.ui.R.id.exo_controller)?.setPadding(left, 0, right, bottom + below)
    post {
        val picture = findViewById<View>(androidx.media3.ui.R.id.exo_content_frame) ?: return@post
        val controlsTop = height - bottom - below - (CONTROLS_HEIGHT_DP * resources.displayMetrics.density).toInt()
        subtitleView?.translationY = if (visible) -(minOf(picture.bottom, height) - controlsTop).coerceAtLeast(0).toFloat() else 0f
    }
}

/** From the bottom of the time row to the top of the progress bar. */
private const val CONTROLS_HEIGHT_DP = 84

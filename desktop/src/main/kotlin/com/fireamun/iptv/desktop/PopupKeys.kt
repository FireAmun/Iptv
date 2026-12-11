package com.fireamun.iptv.desktop

import androidx.compose.ui.awt.ComposeWindow
import java.awt.AWTEvent
import java.awt.Component
import java.awt.Container
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.ContainerEvent
import java.awt.event.WindowEvent
import javax.swing.JDialog
import javax.swing.SwingUtilities

/**
 * Who gets the keyboard when Compose opens a popup, a menu or a dialog, each a window of its own here. Read it once
 * before any opens.
 *
 * - A popup that asks for no focus, such as the player's floating controls, leaves the keyboard where it is. Its window
 *   would take it, also from another app, and the player's keys with it. That can only be turned off before the window
 *   shows, which is when Compose puts its content in.
 * - A menu or a dialog passes the keyboard on to its content. Its window would keep it, and Esc and the arrows would do
 *   nothing.
 */
internal val popupKeys: Unit by lazy {
    Toolkit.getDefaultToolkit().addAWTEventListener({ event ->
        if (event.id == ContainerEvent.COMPONENT_ADDED) popupOf((event as ContainerEvent).container)?.takeIf { !it.isFocusable && !it.isShowing }?.focusableWindowState = false
        if (event.id == WindowEvent.WINDOW_GAINED_FOCUS) popupOf(event.source as? Component)?.let { popup ->
            // What had the keyboard in it before gets it back by itself.
            SwingUtilities.invokeLater { if (popup.isFocused && popup.focusOwner.let { it == null || it === popup }) takesKeys(popup.contentPane)?.requestFocusInWindow() }
        }
    }, AWTEvent.CONTAINER_EVENT_MASK or AWTEvent.WINDOW_FOCUS_EVENT_MASK)
}

private fun popupOf(part: Component?): JDialog? =
    part?.let { it as? Window ?: SwingUtilities.getWindowAncestor(it) }.let { it as? JDialog }?.takeIf { it.owner is ComposeWindow }

private fun takesKeys(part: Component): Component? =
    part.takeIf { it.keyListeners.isNotEmpty() } ?: (part as? Container)?.components?.firstNotNullOfOrNull(::takesKeys)

/** The keyboard for what had it last in this window: the window itself would pass no keys on to Compose. */
internal fun Window.takeKeys() { (mostRecentFocusOwner ?: this).requestFocus() }

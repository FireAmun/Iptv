package com.fireamun.iptv.desktop

import androidx.compose.ui.input.key.Key

/** What a key asks of the player. */
enum class PlayerCommand { PLAY_PAUSE, BACK, FORWARD, LOUDER, QUIETER, MUTE, FULL_SCREEN }

/** How far the arrow keys seek and change the volume. */
internal const val SEEK_STEP_MS = 10_000L
internal const val VOLUME_STEP = 5

/**
 * The player's keys: Space (or the keyboard's play/pause key) pauses and plays, Left and Right go back and forward 10
 * seconds, Up and Down change the volume, M mutes and F toggles full screen. Esc leaves full screen (the window handles
 * it). Keys held with Ctrl, Alt or the Windows key are left to the system.
 */
internal fun playerCommand(key: Key, ctrl: Boolean = false, alt: Boolean = false, meta: Boolean = false): PlayerCommand? {
    if (ctrl || alt || meta) return null
    return when (key) {
        Key.Spacebar, Key.MediaPlayPause -> PlayerCommand.PLAY_PAUSE
        Key.DirectionLeft -> PlayerCommand.BACK
        Key.DirectionRight -> PlayerCommand.FORWARD
        Key.DirectionUp -> PlayerCommand.LOUDER
        Key.DirectionDown -> PlayerCommand.QUIETER
        Key.M -> PlayerCommand.MUTE
        Key.F -> PlayerCommand.FULL_SCREEN
        else -> null
    }
}

/** The shortcuts listed in Settings, in the order above. */
internal val SHORTCUT_HELP = listOf(
    "Space" to "Pause or play",
    "← →" to "Back or forward 10 seconds",
    "↑ ↓" to "Volume up or down",
    "M" to "Mute or unmute",
    "F" to "Full screen",
    "Esc" to "Leave full screen",
)

/**
 * Carries the window's key presses to the player that is showing. One per window. While a text field of the window has
 * focus (the address or search), keys type there instead.
 */
class PlayerShortcuts {
    private val typingIn = mutableSetOf<String>()
    private val held = mutableSetOf<Key>()
    private var player: ((PlayerCommand) -> Boolean)? = null

    /** True while a text field of the window has focus, or a dialog is open. */
    val typing: Boolean get() = typingIn.isNotEmpty()

    /** [field] (a name for the text field) gained or lost focus. */
    fun typing(field: String, focused: Boolean) {
        if (focused) typingIn.add(field) else typingIn.remove(field)
        // A key let go while the keys were elsewhere never reports it here.
        held.clear()
    }

    /** The showing player takes the commands; the returned function lets go, unless another player took over since. */
    fun attach(handler: (PlayerCommand) -> Boolean): () -> Unit {
        player = handler
        return { if (player === handler) player = null }
    }

    /** [key] went up: the next press of it counts again. */
    fun released(key: Key) { held.remove(key) }

    /**
     * True when the key was a player shortcut and the player acted on it, so the key goes no further. A key held down
     * repeats: seeking and volume follow the repeats, but pause, mute and full screen change once per press.
     */
    fun handle(key: Key, down: Boolean, ctrl: Boolean = false, alt: Boolean = false, meta: Boolean = false): Boolean {
        if (!down || typing) return false
        val command = playerCommand(key, ctrl, alt, meta) ?: return false
        val handler = player ?: return false
        if (!held.add(key) && command in TOGGLES) return true
        return handler(command)
    }

    private companion object {
        val TOGGLES = setOf(PlayerCommand.PLAY_PAUSE, PlayerCommand.MUTE, PlayerCommand.FULL_SCREEN)
    }
}

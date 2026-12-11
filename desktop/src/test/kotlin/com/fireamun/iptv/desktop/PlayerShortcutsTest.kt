package com.fireamun.iptv.desktop

import androidx.compose.ui.input.key.Key
import com.fireamun.iptv.core.model.AccountState
import com.fireamun.iptv.core.model.ProviderAccount
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class PlayerShortcutsTest {
    @Test fun keysBecomePlayerCommands() {
        assertEquals(PlayerCommand.PLAY_PAUSE, playerCommand(Key.Spacebar))
        assertEquals(PlayerCommand.PLAY_PAUSE, playerCommand(Key.MediaPlayPause))
        assertEquals(PlayerCommand.BACK, playerCommand(Key.DirectionLeft))
        assertEquals(PlayerCommand.FORWARD, playerCommand(Key.DirectionRight))
        assertEquals(PlayerCommand.LOUDER, playerCommand(Key.DirectionUp))
        assertEquals(PlayerCommand.QUIETER, playerCommand(Key.DirectionDown))
        assertEquals(PlayerCommand.MUTE, playerCommand(Key.M))
        assertEquals(PlayerCommand.FULL_SCREEN, playerCommand(Key.F))
        assertEquals(PlayerCommand.SMALL_PLAYER, playerCommand(Key.P))
        // Other keys, and keys held with Ctrl, Alt or the Windows key, are not the player's.
        assertNull(playerCommand(Key.A))
        assertNull(playerCommand(Key.Escape))
        assertNull(playerCommand(Key.F, ctrl = true))
        assertNull(playerCommand(Key.DirectionLeft, alt = true))
        assertNull(playerCommand(Key.M, meta = true))
    }

    /** Keys reach the player that shows, never while typing, and only when a key goes down. */
    @Test fun shortcutsReachTheShowingPlayer() {
        val shortcuts = PlayerShortcuts()
        assertFalse("no player", shortcuts.handle(Key.Spacebar, down = true))
        val first = mutableListOf<PlayerCommand>()
        val detachFirst = shortcuts.attach { first += it; true }
        assertTrue(shortcuts.handle(Key.Spacebar, down = true))
        assertFalse(shortcuts.handle(Key.Spacebar, down = false))
        shortcuts.released(Key.Spacebar)
        assertFalse(shortcuts.handle(Key.Q, down = true))

        shortcuts.typing("search", true)
        shortcuts.typing("address", true)
        assertFalse(shortcuts.handle(Key.M, down = true))
        shortcuts.typing("search", false)
        assertTrue(shortcuts.typing)
        shortcuts.typing("address", false)
        assertTrue(shortcuts.handle(Key.M, down = true))
        assertEquals(listOf(PlayerCommand.PLAY_PAUSE, PlayerCommand.MUTE), first)

        // A new player takes over; the old one letting go afterwards does not cut it off.
        val second = mutableListOf<PlayerCommand>()
        val detachSecond = shortcuts.attach { second += it; it != PlayerCommand.BACK }
        detachFirst()
        assertTrue(shortcuts.handle(Key.F, down = true))
        assertFalse("the player did not act", shortcuts.handle(Key.DirectionLeft, down = true))
        assertEquals(listOf(PlayerCommand.FULL_SCREEN, PlayerCommand.BACK), second)
        detachSecond()
        assertFalse(shortcuts.handle(Key.F, down = true))
    }

    /** A held key repeats: seeking follows the repeats, but pause, mute and full screen change once per press. */
    @Test fun heldTogglesActOncePerPress() {
        val shortcuts = PlayerShortcuts()
        val seen = mutableListOf<PlayerCommand>()
        shortcuts.attach { seen += it; true }
        repeat(3) { assertTrue(shortcuts.handle(Key.F, down = true)) }
        repeat(3) { assertTrue(shortcuts.handle(Key.DirectionRight, down = true)) }
        assertEquals(listOf(PlayerCommand.FULL_SCREEN) + List(3) { PlayerCommand.FORWARD }, seen)
        shortcuts.released(Key.F)
        assertTrue(shortcuts.handle(Key.F, down = true))
        assertEquals(PlayerCommand.FULL_SCREEN, seen.last())
        assertEquals(5, seen.size)
    }

    /** The subscription lines follow the Android app's wording and its warning for a week or less. */
    @Test fun subscriptionLinesFollowTheAndroidApp() {
        val zone = ZoneOffset.UTC
        val now = LocalDate.of(2026, 12, 5).atStartOfDay(zone).toInstant().toEpochMilli()
        fun day(days: Long) = now + days * 86_400_000L + 3_600_000L
        fun lines(account: ProviderAccount) = accountLines(account, now, zone, Locale.UK)

        val month = lines(ProviderAccount(AccountState.ACTIVE, expiresAtMs = day(30), activeConnections = 1, maxConnections = 2))
        assertEquals("Active", month.state)
        assertEquals("Expires 4 Jan 2027 · 30 days left", month.expiry)
        assertEquals("Connections in use: 1 of 2", month.connections)
        assertFalse(month.warn)

        val soon = lines(ProviderAccount(AccountState.ACTIVE, trial = true, expiresAtMs = day(1), activeConnections = 3))
        assertEquals("Active (trial)", soon.state)
        assertEquals("Expires 6 Dec 2026 · 1 day left", soon.expiry)
        assertEquals("Connections in use: 3", soon.connections)
        assertTrue(soon.warn)

        val open = lines(ProviderAccount(AccountState.ACTIVE, maxConnections = 4))
        assertEquals("No expiry date", open.expiry)
        assertEquals("Connections in use: 0 of 4", open.connections)
        assertFalse(open.warn)

        val ended = lines(ProviderAccount(AccountState.EXPIRED, expiresAtMs = day(-2)))
        assertEquals("Expired", ended.state)
        assertEquals("Ended 3 Dec 2026", ended.expiry)
        assertNull(ended.connections)
        assertTrue(ended.warn)

        val disabled = lines(ProviderAccount(AccountState.DISABLED))
        assertEquals("Disabled by your provider", disabled.state)
        assertTrue(disabled.warn)
    }
}

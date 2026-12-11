package com.fireamun.iptv.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.designsystem.CinemaSymbol
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.model.AccountState
import com.fireamun.iptv.core.model.ProviderAccount
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * One saved playlist's subscription check, as the Android app keeps it: asked only when Check is pressed, kept in
 * memory for this run of the app, never saved and never sent anywhere else. [refused] is a login the provider turned
 * down; [failed] is anything else that stopped the check.
 */
data class AccountCheck(
    val checking: Boolean = false,
    val account: ProviderAccount? = null,
    val refused: Boolean = false,
    val failed: Boolean = false,
    val checkedAtMs: Long? = null,
)

private const val DAY_MS = 86_400_000L

/** The lines Android shows under a server login in Settings, with Check; [now] is the clock for days left. */
@Composable
fun SubscriptionDialog(playlist: SavedPlaylist, check: AccountCheck?, onCheck: () -> Unit, onClose: () -> Unit, now: () -> Long = System::currentTimeMillis) {
    val ui = check ?: AccountCheck()
    val p = cinemaPalette()
    CinemaDialog(Words.subscription(), onClose, actions = {
        CinemaButton(Words.done(), onClose, Modifier.testTag("account_close"))
        CinemaButton(when { ui.checking -> Words.checkingShort(); ui.checkedAtMs == null -> Words.checkSubscription(); else -> Words.checkAgain() }, onCheck, Modifier.testTag("account_check"),
            icon = CinemaSymbol.REFRESH, enabled = !ui.checking, primary = true)
    }) {
        Column(Modifier.fillMaxWidth().testTag("account_status"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(named(playlist.name), color = p.focus, fontWeight = FontWeight.Bold)
            val account = ui.account
            when {
                ui.checking && account == null -> Text(Words.checking(), Modifier.testTag("account_line"), color = p.muted)
                ui.refused -> Text(Words.providerRefused(), Modifier.testTag("account_line"), color = p.error)
                ui.failed -> Text(Words.providerFailed(), Modifier.testTag("account_line"), color = p.error)
                account != null -> {
                    val lines = accountLines(account, now())
                    Text(lines.state, Modifier.testTag("account_line"), color = if (lines.warn) p.error else p.text, fontWeight = FontWeight.Medium)
                    Text(lines.expiry, Modifier.testTag("account_expiry"), color = if (lines.warn) p.error else p.muted)
                    lines.connections?.let { Text(it, Modifier.testTag("account_connections"), color = p.muted) }
                }
                else -> Text(Words.notChecked(), Modifier.testTag("account_line"), color = p.muted)
            }
        }
    }
}

/** What the dialog says about [account] at [nowMs]; [warn] marks an account that is not active or ends within a week. */
internal class AccountLines(val state: String, val expiry: String, val connections: String?, val warn: Boolean)

internal fun accountLines(account: ProviderAccount, nowMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = AppLanguage.dates): AccountLines {
    val expires = account.expiresAtMs
    val daysLeft = expires?.let { ((it - nowMs) / DAY_MS).toInt() }
    val warn = account.state != AccountState.ACTIVE || (daysLeft != null && daysLeft < 7)
    val state = when (account.state) {
        AccountState.ACTIVE -> if (account.trial) Words.accountTrial() else Words.accountActive()
        AccountState.EXPIRED -> Words.expired()
        AccountState.DISABLED -> Words.disabledByProvider()
    }
    val date = expires?.let { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(Instant.ofEpochMilli(it).atZone(zone)) }
    val expiry = when {
        date == null -> Words.noExpiry()
        account.state == AccountState.EXPIRED || daysLeft == null || expires <= nowMs -> Words.endedOn(date)
        else -> Words.expiresOn(date, Words.daysLeft(daysLeft))
    }
    val active = account.activeConnections
    val max = account.maxConnections
    val connections = when {
        max != null -> Words.connectionsOf(active ?: 0, max)
        active != null -> Words.connections(active)
        else -> null
    }
    return AccountLines(state, expiry, connections, warn)
}

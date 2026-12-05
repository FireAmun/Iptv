package com.fireamun.iptv.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Subscription") },
        text = {
            Column(Modifier.widthIn(min = 420.dp).testTag("account_status"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(playlist.name, color = Saffron, fontWeight = FontWeight.SemiBold)
                val account = ui.account
                val error = MaterialTheme.colorScheme.error
                when {
                    ui.checking && account == null -> Text("Checking with your provider…", Modifier.testTag("account_line"), color = Sand)
                    ui.refused -> Text("Your provider refused this login.", Modifier.testTag("account_line"), color = error)
                    ui.failed -> Text("Couldn't reach your provider to check the subscription.", Modifier.testTag("account_line"), color = error)
                    account != null -> {
                        val lines = accountLines(account, now())
                        Text(lines.state, Modifier.testTag("account_line"), color = if (lines.warn) error else Cream, fontWeight = FontWeight.Medium)
                        Text(lines.expiry, Modifier.testTag("account_expiry"), color = if (lines.warn) error else Sand)
                        lines.connections?.let { Text(it, Modifier.testTag("account_connections"), color = Sand) }
                    }
                    else -> Text("Press Check to ask your provider. The app only asks when you do.", Modifier.testTag("account_line"), color = Sand)
                }
            }
        },
        confirmButton = {
            Button(onClick = onCheck, Modifier.testTag("account_check"), enabled = !ui.checking) {
                Text(when { ui.checking -> "Checking…"; ui.checkedAtMs == null -> "Check subscription"; else -> "Check again" })
            }
        },
        dismissButton = { TextButton(onClick = onClose, Modifier.testTag("account_close")) { Text("Done") } },
    )
}

/** What the dialog says about [account] at [nowMs]; [warn] marks an account that is not active or ends within a week. */
internal class AccountLines(val state: String, val expiry: String, val connections: String?, val warn: Boolean)

internal fun accountLines(account: ProviderAccount, nowMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): AccountLines {
    val expires = account.expiresAtMs
    val daysLeft = expires?.let { ((it - nowMs) / DAY_MS).toInt() }
    val warn = account.state != AccountState.ACTIVE || (daysLeft != null && daysLeft < 7)
    val state = when (account.state) {
        AccountState.ACTIVE -> if (account.trial) "Active (trial)" else "Active"
        AccountState.EXPIRED -> "Expired"
        AccountState.DISABLED -> "Disabled by your provider"
    }
    val date = expires?.let { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(Instant.ofEpochMilli(it).atZone(zone)) }
    val expiry = when {
        date == null -> "No expiry date"
        account.state == AccountState.EXPIRED || daysLeft == null || expires <= nowMs -> "Ended $date"
        else -> "Expires $date · $daysLeft ${if (daysLeft == 1) "day" else "days"} left"
    }
    val active = account.activeConnections
    val max = account.maxConnections
    val connections = when {
        max != null -> "Connections in use: ${active ?: 0} of $max"
        active != null -> "Connections in use: $active"
        else -> null
    }
    return AccountLines(state, expiry, connections, warn)
}

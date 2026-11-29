package com.fireamun.iptv.prototype

import android.text.format.DateUtils
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.XtreamConnection
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.model.AccountState
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.ProviderAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.fireamun.iptv.core.designsystem.R as DR

/**
 * Asks a server login's provider for the subscription details when the user taps Check in Settings.
 * Opening Settings or switching playlists sends nothing. Results stay in memory for this run of the app;
 * they are never saved or sent anywhere else.
 */
internal class AccountChecker(
    private val scope: CoroutineScope,
    private val load: suspend (XtreamConnection) -> ProviderAccount,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Ui(val sourceId: String? = null, val checking: Boolean = false, val account: ProviderAccount? = null,
        val refused: Boolean = false, val failed: Boolean = false, val checkedAtMs: Long? = null)

    private val cache = HashMap<String, Ui>()
    private val mutable = MutableStateFlow(Ui())
    val state: StateFlow<Ui> = mutable
    private var job: Job? = null

    /** Shows [sourceId]'s last result from this run, if any, without asking the provider. */
    fun show(sourceId: String) {
        if (mutable.value.sourceId == sourceId) return
        job?.cancel()
        mutable.value = cache[sourceId] ?: Ui(sourceId)
    }

    fun check(sourceId: String, server: XtreamConnection) {
        job?.cancel()
        mutable.value = (cache[sourceId] ?: Ui(sourceId)).copy(checking = true, refused = false, failed = false)
        job = scope.launch {
            val result = try { Ui(sourceId, account = load(server)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: ImportFailure) { Ui(sourceId, refused = failure.code == ImportError.AUTH_FAILED, failed = failure.code != ImportError.AUTH_FAILED) }
            catch (_: Exception) { Ui(sourceId, failed = true) }
            val done = result.copy(checkedAtMs = clock())
            cache[sourceId] = done
            if (mutable.value.sourceId == sourceId) mutable.value = done
        }
    }
}

/** The subscription lines under a server login playlist in Settings, on phone and TV. */
@Composable
internal fun AccountStatusView(checker: AccountChecker, sourceId: String, server: XtreamConnection) {
    val p = cinemaPalette()
    val context = LocalContext.current
    val ui by checker.state.collectAsState()
    LaunchedEffect(sourceId) { checker.show(sourceId) }
    Column(Modifier.fillMaxWidth().testTag("account_status"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(DR.string.account_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = p.text)
        val account = ui.account.takeIf { ui.sourceId == sourceId }
        val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        when {
            ui.sourceId != sourceId -> Unit
            ui.checking && account == null -> Text(stringResource(DR.string.account_checking), color = p.muted, modifier = live.testTag("account_line"))
            ui.refused -> Text(stringResource(DR.string.account_refused), color = p.error, modifier = live.testTag("account_line"))
            ui.failed -> Text(stringResource(DR.string.account_failed), color = p.error, modifier = live.testTag("account_line"))
            account != null -> {
                val now = System.currentTimeMillis()
                val expires = account.expiresAtMs
                val daysLeft = expires?.let { ((it - now) / DateUtils.DAY_IN_MILLIS).toInt() }
                val warn = account.state != AccountState.ACTIVE || (daysLeft != null && daysLeft < 7)
                val state = stringResource(when (account.state) {
                    AccountState.ACTIVE -> if (account.trial) DR.string.account_active_trial else DR.string.account_active
                    AccountState.EXPIRED -> DR.string.account_expired
                    AccountState.DISABLED -> DR.string.account_disabled
                })
                Text(state, fontWeight = FontWeight.Medium, color = if (warn) p.error else p.text, modifier = live.testTag("account_line"))
                val date = expires?.let { DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH) }
                val expiry = when {
                    date == null -> stringResource(DR.string.account_no_expiry)
                    account.state == AccountState.EXPIRED || daysLeft == null || expires <= now -> stringResource(DR.string.account_ended_on, date)
                    else -> stringResource(DR.string.account_expires_on, date, pluralStringResource(DR.plurals.account_days_left, daysLeft, daysLeft))
                }
                Text(expiry, color = if (warn) p.error else p.muted, modifier = Modifier.testTag("account_expiry"))
                val active = account.activeConnections
                val max = account.maxConnections
                if (max != null) Text(stringResource(DR.string.account_connections_of, active ?: 0, max), color = p.muted, modifier = Modifier.testTag("account_connections"))
                else if (active != null) Text(stringResource(DR.string.account_connections, active), color = p.muted, modifier = Modifier.testTag("account_connections"))
            }
            else -> Text(stringResource(DR.string.account_not_checked), color = p.muted, modifier = live.testTag("account_line"))
        }
        // Stays enabled while checking (a press is ignored) so a TV remote keeps its focus here.
        TextButton(onClick = { if (!checker.state.value.checking) checker.check(sourceId, server) },
            modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = true }.testTag("account_check")) {
            val label = when { ui.checking -> DR.string.account_checking_short; ui.checkedAtMs == null -> DR.string.account_check; else -> DR.string.account_check_again }
            Text(stringResource(label), color = if (ui.checking) p.muted else p.text)
        }
    }
}

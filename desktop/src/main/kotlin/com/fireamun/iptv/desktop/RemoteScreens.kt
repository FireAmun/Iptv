package com.fireamun.iptv.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fireamun.iptv.core.designsystem.AmarChoice
import com.fireamun.iptv.core.designsystem.AmarChoices
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.remote.SentSource
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

/** Settings › Phone remote: allow it or not, show a pairing code and manage the paired phones, as on the Android TV. */
@Composable
internal fun RemoteSettings(host: DesktopRemoteHost) {
    val p = cinemaPalette()
    val ui by host.state.collectAsState()
    var pairing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("remote_settings"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(Words.phoneRemoteBody(), color = p.muted, style = MaterialTheme.typography.bodyMedium)
        if (ui.unavailable) Text(Words.remoteUnavailable(), Modifier.testTag("remote_unavailable"), color = p.error)
        Text(Words.allowPhoneRemote(), color = p.muted, style = MaterialTheme.typography.labelLarge)
        AmarChoices(listOf(AmarChoice(true, Words.allow(), "remote_on"), AmarChoice(false, Words.dontAllow(), "remote_off")), ui.enabled, host::setEnabled)
        CinemaButton(Words.pairPhone(), { pairing = true; host.startPairing() }, Modifier.testTag("remote_pair"), enabled = ui.enabled, primary = true)
        Text(Words.pairedPhones(), fontWeight = FontWeight.Bold)
        val phones = ui.server.phones
        if (phones.isEmpty()) Text(Words.noPhones(), Modifier.testTag("remote_no_phones"), color = p.muted)
        phones.forEach { phone ->
            Row(Modifier.fillMaxWidth().testTag("remote_phone"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(named(phone.name), fontWeight = FontWeight.Medium)
                    if (phone.id in ui.server.connected) Text(Words.phoneConnected(), Modifier.testTag("remote_phone_connected"), color = p.focus, style = MaterialTheme.typography.bodySmall)
                }
                CinemaButton(Words.remove(), { host.revoke(phone.id) }, Modifier.testTag("remote_revoke").semantics { contentDescription = Words.removePhoneNamed(phone.name) })
            }
        }
        if (phones.size > 1) CinemaButton(Words.removeAllPhones(), host::revokeAll, Modifier.testTag("remote_revoke_all"), danger = true)
    }
    if (pairing) PairingDialog(host, ui) { pairing = false; host.stopPairing() }
}

/**
 * The pairing code (QR and address), then the question for a phone that used it. Don't allow has the keyboard first,
 * so a stray Enter never lets a phone in.
 */
@Composable
private fun PairingDialog(host: DesktopRemoteHost, ui: RemoteHostUi, onClose: () -> Unit) {
    val p = cinemaPalette()
    val server = ui.server
    val offer = server.offer
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(offer) { while (offer != null) { now = System.currentTimeMillis(); delay(1_000) } }
    val first = remember { FocusRequester() }
    val mode = when {
        server.pending != null -> "ask"
        server.approved != null -> "done"
        ui.noNetwork || ui.unavailable -> "unavailable"
        offer != null && now < offer.expiresAtMs -> "code"
        else -> "expired"
    }
    CinemaDialog(Words.pairPhone(), onClose, actions = {
        when (mode) {
            "ask" -> {
                CinemaButton(Words.dontAllow(), host::deny, Modifier.focusRequester(first).testTag("remote_deny"))
                CinemaButton(Words.allow(), host::approve, Modifier.testTag("remote_allow"), primary = true)
            }
            "done" -> CinemaButton(Words.done(), onClose, Modifier.focusRequester(first).testTag("remote_pair_close"), primary = true)
            "expired" -> {
                CinemaButton(Words.cancel(), onClose, Modifier.testTag("remote_pair_cancel"))
                CinemaButton(Words.newCode(), { host.startPairing() }, Modifier.focusRequester(first).testTag("remote_pair_new"), primary = true)
            }
            else -> CinemaButton(Words.cancel(), onClose, Modifier.focusRequester(first).testTag("remote_pair_cancel"))
        }
    }) {
        // Each step gives the keyboard to its first button once it shows, for the PC's keyboard and a phone alike.
        LaunchedEffect(mode) { withFrameNanos { }; runCatching { first.requestFocus() } }
        Column(Modifier.fillMaxWidth().testTag("remote_pairing"), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (mode) {
                "ask" -> {
                    val pending = server.pending!!
                    Text(Words.allowPhoneQuestion(pending.name), Modifier.testTag("remote_pair_ask").semantics { liveRegion = LiveRegionMode.Assertive },
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    // Code pairing: the person at the PC is the check that no other device sits in between.
                    pending.code?.let { code ->
                        Text(Words.compareCode(), textAlign = TextAlign.Center)
                        PairingCode(code, Modifier.testTag("remote_pair_code"))
                    }
                    Text(Words.allowPhoneDetail(), color = p.muted, textAlign = TextAlign.Center)
                }
                "done" -> Text(Words.phonePaired(server.approved.orEmpty()), Modifier.testTag("remote_pair_done").semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center)
                "unavailable" -> Text(if (ui.unavailable) Words.remoteUnavailable() else Words.remoteNoNetwork(), Modifier.testTag("remote_pair_unavailable"), textAlign = TextAlign.Center)
                "code" -> {
                    Text(Words.pairSteps(), color = p.muted, textAlign = TextAlign.Center)
                    val label = Words.pairQr()
                    QrImage(offer!!.link.encode(), 240.dp, Modifier.testTag("remote_qr").semantics { contentDescription = label })
                    val left = ((offer.expiresAtMs - now).coerceAtLeast(0) + 999) / 1_000
                    Text(Words.codeExpiresIn("%d:%02d".format(left / 60, left % 60)), Modifier.testTag("remote_pair_expiry"), color = p.muted)
                    Text(Words.pairNoCamera(), color = p.muted, textAlign = TextAlign.Center)
                    ui.address?.let { address ->
                        Text(address, Modifier.testTag("remote_pair_address"), fontSize = 24.sp, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                    }
                    Text(Words.remoteFirewall(), color = p.muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                }
                else -> Text(Words.codeExpired(), Modifier.testTag("remote_pair_expired"))
            }
        }
    }
}

/** A playlist a paired phone sent; [answer] becomes true when the person at the PC chooses Add. */
internal class IncomingSource(val phone: String, val host: String, val source: SentSource, val answer: CompletableDeferred<Boolean> = CompletableDeferred())

/** The PC asks before adding a playlist a phone sent. Only the site is shown, never the link or the login. */
@Composable
internal fun SourceRequestDialog(request: IncomingSource) {
    val p = cinemaPalette()
    val first = remember { FocusRequester() }
    CinemaDialog(Words.sourceFromPhone(request.phone), { request.answer.complete(false) }, actions = {
        CinemaButton(Words.dontAdd(), { request.answer.complete(false) }, Modifier.focusRequester(first).testTag("remote_source_deny"))
        CinemaButton(Words.addIt(), { request.answer.complete(true) }, Modifier.testTag("remote_source_allow"), primary = true)
    }) {
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
        Column(Modifier.testTag("remote_source_request"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(when (val source = request.source) {
                is SentSource.Playlist -> Words.sourcePlaylist(request.host)
                is SentSource.ServerLogin -> Words.sourceServer(source.name, request.host)
            }, Modifier.testTag("remote_source_detail"), fontWeight = FontWeight.Medium)
            val unencrypted = when (val source = request.source) {
                is SentSource.Playlist -> isUnencrypted(source.link)
                is SentSource.ServerLogin -> isUnencrypted(source.server)
            }
            if (unencrypted) Text(Words.httpSource(), Modifier.testTag("http_notice"), color = p.error)
            Text(Words.sourceNote(), color = p.muted)
        }
    }
}

/** Six digits in two groups, kept left-to-right so both screens read the same in Arabic too. */
@Composable
private fun PairingCode(code: String, modifier: Modifier = Modifier) {
    Text("${code.take(3)} ${code.drop(3)}", modifier.semantics { contentDescription = code.toList().joinToString(" ") },
        fontSize = 40.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 4.sp,
        style = MaterialTheme.typography.displaySmall.copy(textDirection = TextDirection.Ltr), color = cinemaPalette().focus)
}

/** Black modules on white with a four-module quiet zone, in both themes, so every scanner reads it. */
@Composable
private fun QrImage(text: String, size: Dp, modifier: Modifier = Modifier) {
    // Width 0 asks for the bare matrix (one pixel per module, no margin); the quiet zone is drawn here.
    val code = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0))
    }
    Canvas(modifier.size(size).background(Color.White)) {
        val modules = code.width + 8
        val cell = kotlin.math.floor(this.size.minDimension / modules)
        val origin = (this.size.minDimension - cell * code.width) / 2f
        for (y in 0 until code.height) for (x in 0 until code.width) if (code.get(x, y))
            drawRect(Color.Black, Offset(origin + x * cell, origin + y * cell), Size(cell, cell))
    }
}

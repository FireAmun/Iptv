package com.fireamun.iptv.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.model.normalizeSourceName

/** A saved server login to edit: its playlist name and login, filled in so nothing has to be typed again. */
class LoginDraft(val name: String, val origin: PlaylistOrigin.Server) {
    override fun toString() = "[protected server login]"
}

/**
 * The Android app's Server login form: a playlist name, the server address, user name and password of an
 * Xtream-compatible provider. The login stays in this form until Connect hands it over; Cancel forgets it. With
 * [editing], the form starts from a saved login (the password stays hidden) and Connect updates that playlist.
 */
@Composable
fun ServerLoginDialog(onConnect: (name: String, origin: PlaylistOrigin.Server) -> Unit, onDismiss: () -> Unit, editing: LoginDraft? = null) {
    var name by remember { mutableStateOf(editing?.name.orEmpty()) }
    var server by remember { mutableStateOf(editing?.origin?.server.orEmpty()) }
    var username by remember { mutableStateOf(editing?.origin?.username.orEmpty()) }
    var password by remember { mutableStateOf(editing?.origin?.password.orEmpty()) }
    var refused by remember { mutableStateOf(false) }
    val valid = normalizeSourceName(name) != null && server.isNotBlank() && username.isNotEmpty() && password.isNotEmpty()
    fun clear() { name = ""; server = ""; username = ""; password = "" }
    fun connect() {
        if (!valid) return
        val origin = PlaylistOrigin.Server.create(server, username, password)
        if (origin == null) { refused = true; return }
        val label = name
        clear()
        onConnect(label, origin)
    }
    fun dismiss() { clear(); onDismiss() }
    val p = cinemaPalette()
    CinemaDialog(if (editing == null) Words.serverLogin() else Words.editLogin(), ::dismiss, actions = {
        CinemaButton(Words.cancel(), ::dismiss, Modifier.testTag("login_cancel"))
        CinemaButton(Words.connect(), ::connect, Modifier.testTag("submit_login"), enabled = valid, primary = true)
    }) {
        Text(if (editing == null) Words.loginIntro()
            else Words.editLoginIntro(),
            color = p.muted, style = MaterialTheme.typography.bodyMedium)
        LoginField(name, { if (it.length <= 128) name = it }, Words.playlistName(), "playlist_name", address = false)
        LoginField(server, { if (it.length <= 2048) { server = it; refused = false } }, Words.serverAddress(), "server_url")
        if (isUnencrypted(server)) Text(Words.httpTyping(), Modifier.testTag("login_http_notice"), color = p.muted, style = MaterialTheme.typography.bodySmall)
        LoginField(username, { if (it.length <= 512) { username = it; refused = false } }, Words.userName(), "server_username")
        LoginField(password, { if (it.length <= 512) { password = it; refused = false } }, Words.password(), "server_password", secret = true)
        if (refused) Text(Words.loginRefused(),
            Modifier.testTag("login_error"), color = p.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LoginField(value: String, onChange: (String) -> Unit, label: String, tag: String, secret: Boolean = false, address: Boolean = true) {
    CinemaField(value, onChange, Modifier.fillMaxWidth().testTag(tag), label = label, hidden = if (secret) PasswordVisualTransformation() else VisualTransformation.None, address = address)
}

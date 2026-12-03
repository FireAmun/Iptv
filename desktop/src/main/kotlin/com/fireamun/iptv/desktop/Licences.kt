package com.fireamun.iptv.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File

/** A part of the Windows app made by others, and its licence. */
internal data class Component(val name: String, val licence: String)

/** What the Windows app ships besides its own code. Keep in step with desktop/build.gradle.kts. */
internal val COMPONENTS = listOf(
    Component("VLC media player 3.0.24 (libVLC and plugins), VideoLAN", "LGPL 2.1 or later; some plugins GPL 2 or later. See the VLC notice below."),
    Component("Java runtime (OpenJDK, Eclipse Temurin build)", "GPL 2 with the Classpath Exception"),
    Component("Kotlin standard library and kotlinx.coroutines, JetBrains", "Apache License 2.0"),
    Component("Compose Multiplatform and Skiko, JetBrains and Google", "Apache License 2.0"),
    Component("OkHttp and Okio, Square", "Apache License 2.0"),
    Component("JNA (Java Native Access)", "Apache License 2.0 (also offered under LGPL 2.1 or later)"),
)

/** The bundled VLC notice (desktop/vlc/NOTICE.txt), or null when libVLC comes from somewhere without one. */
internal fun vlcNotice(): String? = (VlcRuntime.status as? VlcRuntime.Status.Ready)?.folder
    ?.let { File(it, "NOTICE.txt") }?.takeIf(File::isFile)?.readText()

@Composable
fun LicencesDialog(onClose: () -> Unit) {
    val notice = remember { runCatching { vlcNotice() }.getOrNull() }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose, Modifier.testTag("licences_close")) { Text("Close") } },
        title = { Text("About and licences") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()).testTag("licences_text"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Amar Iptv for Windows (preview). Amar Iptv is free and does not provide channels; it plays the playlists you add.")
                Text("Terms and privacy: https://fireamun.github.io/Iptv/")
                Text("Made with", fontWeight = FontWeight.SemiBold)
                COMPONENTS.forEach { Text("${it.name}: ${it.licence}") }
                Text("Licence texts and VLC's source code", fontWeight = FontWeight.SemiBold)
                Text("In the app's folder, app\\resources\\licences holds the Apache License 2.0 text; app\\resources\\vlc holds the GPL and LGPL texts and the VLC authors list; runtime\\legal holds the Java runtime's licences.")
                notice?.let { Text(it, Modifier.testTag("vlc_notice"), style = MaterialTheme.typography.bodySmall) }
            }
        },
    )
}

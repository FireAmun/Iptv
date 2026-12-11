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
    Component("Coil, Coil Contributors", "Apache License 2.0"),
    Component("Gson, Google", "Apache License 2.0"),
    Component("ZXing (QR codes), ZXing authors", "Apache License 2.0"),
    Component("Manrope font, The Manrope Project Authors", "SIL Open Font License 1.1"),
    Component("Cairo font, The Cairo Project Authors", "SIL Open Font License 1.1"),
    Component("JNA (Java Native Access)", "Apache License 2.0 (also offered under LGPL 2.1 or later)"),
)

/** The bundled VLC notice (desktop/vlc/NOTICE.txt), or null when libVLC comes from somewhere without one. */
internal fun vlcNotice(): String? = (VlcRuntime.status as? VlcRuntime.Status.Ready)?.folder
    ?.let { File(it, "NOTICE.txt") }?.takeIf(File::isFile)?.readText()

@Composable
fun LicencesDialog(onClose: () -> Unit) {
    val notice = remember { runCatching { vlcNotice() }.getOrNull() }
    CinemaDialog(Words.notices(), onClose, width = 720.dp, actions = { CinemaButton(Words.close(), onClose, Modifier.testTag("licences_close")) }) {
        Column(Modifier.testTag("licences_text"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(Words.madeWith(), fontWeight = FontWeight.Bold)
            // Names, licences and file places are English in every language.
            LeftToRight { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) { COMPONENTS.forEach { Text("${it.name}: ${it.licence}") } } }
            Text(Words.licenceTexts(), fontWeight = FontWeight.Bold)
            LeftToRight { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("In the app's folder, app\\resources\\licences holds the Apache License 2.0 and SIL Open Font License texts; app\\resources\\vlc holds the GPL and LGPL texts and the VLC authors list; runtime\\legal holds the Java runtime's licences.")
                notice?.let { Text(it, Modifier.testTag("vlc_notice"), style = MaterialTheme.typography.bodySmall) }
            } }
        }
    }
}

package com.fireamun.iptv.desktop

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class VlcRuntimeTest {
    @Test fun overrideThenBundledThenInstalled() {
        val env = mapOf("AMAR_VLC_DIR" to "C:/custom", "ProgramW6432" to "C:/Program Files", "ProgramFiles" to "C:/Program Files")
        val properties = mapOf("compose.application.resources.dir" to "C:/Apps/Amar Iptv/app/resources")
        assertEquals(
            listOf(File("C:/custom"), File("C:/Apps/Amar Iptv/app/resources", "vlc"), File("C:/Program Files", "VideoLAN/VLC")),
            VlcRuntime.candidates(env::get, properties::get),
        )
    }

    @Test fun theBundledCopyComesFirstWithoutAnOverride() {
        val properties = mapOf("compose.application.resources.dir" to "C:/Apps/Amar Iptv/app/resources")
        assertEquals(
            listOf(File("C:/Apps/Amar Iptv/app/resources", "vlc"), File("C:/Program Files", "VideoLAN/VLC")),
            VlcRuntime.candidates(mapOf("ProgramFiles" to "C:/Program Files")::get, properties::get),
        )
    }
}

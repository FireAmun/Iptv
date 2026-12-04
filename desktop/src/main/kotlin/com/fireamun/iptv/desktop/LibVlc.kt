package com.fireamun.iptv.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.StringArray
import com.sun.jna.ptr.PointerByReference
import java.io.File

/**
 * The few libVLC 3 functions the player needs, called through JNA. libVLC is LGPL 2.1, so calling it
 * dynamically keeps the app's own licence open (the vlcj wrapper is GPL 3 and is not used).
 */
@Suppress("FunctionName")
internal interface LibVlc : Library {
    fun libvlc_get_version(): String
    fun libvlc_new(argc: Int, argv: StringArray): Pointer?
    fun libvlc_release(instance: Pointer)
    fun libvlc_media_new_location(instance: Pointer, mrl: String): Pointer?
    fun libvlc_media_release(media: Pointer)
    fun libvlc_media_add_option(media: Pointer, option: String)
    fun libvlc_media_tracks_get(media: Pointer, tracks: PointerByReference): Int
    fun libvlc_media_tracks_release(tracks: Pointer, count: Int)
    fun libvlc_media_player_new(instance: Pointer): Pointer?
    fun libvlc_media_player_release(player: Pointer)
    fun libvlc_media_player_set_media(player: Pointer, media: Pointer?)
    fun libvlc_media_player_get_media(player: Pointer): Pointer?
    fun libvlc_media_player_set_hwnd(player: Pointer, drawable: Pointer?)
    fun libvlc_media_player_play(player: Pointer): Int
    fun libvlc_media_player_set_pause(player: Pointer, pause: Int)
    fun libvlc_media_player_stop(player: Pointer)
    fun libvlc_media_player_get_state(player: Pointer): Int
    fun libvlc_media_player_get_time(player: Pointer): Long
    fun libvlc_media_player_set_time(player: Pointer, timeMs: Long)
    fun libvlc_media_player_get_length(player: Pointer): Long
    fun libvlc_media_player_is_seekable(player: Pointer): Int
    fun libvlc_video_set_mouse_input(player: Pointer, on: Int)
    fun libvlc_video_set_key_input(player: Pointer, on: Int)
    fun libvlc_video_set_aspect_ratio(player: Pointer, aspect: String?)
    fun libvlc_video_set_crop_geometry(player: Pointer, geometry: String?)
    fun libvlc_audio_get_volume(player: Pointer): Int
    fun libvlc_audio_set_volume(player: Pointer, volume: Int): Int
    fun libvlc_audio_get_mute(player: Pointer): Int
    fun libvlc_audio_set_mute(player: Pointer, mute: Int)
    fun libvlc_audio_get_track_description(player: Pointer): Pointer?
    fun libvlc_audio_get_track(player: Pointer): Int
    fun libvlc_audio_set_track(player: Pointer, track: Int): Int
    fun libvlc_video_get_spu_description(player: Pointer): Pointer?
    fun libvlc_video_get_spu(player: Pointer): Int
    fun libvlc_video_set_spu(player: Pointer, track: Int): Int
    fun libvlc_track_description_list_release(list: Pointer)
    fun libvlc_audio_output_device_enum(player: Pointer): Pointer?
    fun libvlc_audio_output_device_list_release(list: Pointer)
}

/** Finds a 64-bit VLC 3 on this computer and loads libVLC once. */
object VlcRuntime {
    /** Where libVLC was found, or why not, for the message the player shows. */
    sealed interface Status {
        data class Ready(val folder: File, val version: String) : Status
        data class Missing(val reason: String) : Status
    }

    val status: Status by lazy { load() }
    internal val api: LibVlc? get() = loaded

    private var loaded: LibVlc? = null

    /**
     * VLC 3 loads D3D11.dll when it needs Direct3D 11 and frees it afterwards. In VLC's own program something
     * else keeps the DLL loaded; in this JVM nothing does, so it unloaded under a running Direct3D thread and
     * crashed the process (Windows recorded "D3D11.DLL_unloaded" as the faulting module, with MPEG-TS and HLS).
     * Holding a reference for the life of the app keeps the DLLs loaded.
     */
    private var pinned: List<NativeLibrary> = emptyList()

    /**
     * -Damar.vlc.dir or AMAR_VLC_DIR first (tests, or someone replacing the bundled copy), then the VLC bundled with
     * the installer (in the app's resources folder), then an installed VLC.
     */
    fun candidates(env: (String) -> String? = System::getenv, property: (String) -> String? = System::getProperty): List<File> = buildList {
        (property("amar.vlc.dir") ?: env("AMAR_VLC_DIR"))?.takeIf(String::isNotBlank)?.let { add(File(it)) }
        property("compose.application.resources.dir")?.takeIf(String::isNotBlank)?.let { add(File(it, "vlc")) }
        for (root in listOf(env("ProgramW6432"), env("ProgramFiles"))) root?.takeIf(String::isNotBlank)?.let { add(File(it, "VideoLAN/VLC")) }
    }.distinct()

    private fun load(): Status {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return Status.Missing("Playback is built for Windows.")
        val folder = candidates().firstOrNull { File(it, "libvlc.dll").isFile && File(it, "libvlccore.dll").isFile }
            ?: return Status.Missing("The video player's files (VLC 3, 64-bit) were not found.")
        return try {
            pinned = listOf("d3d11", "dxgi").mapNotNull { runCatching { NativeLibrary.getInstance(it) }.getOrNull() }
            // libvlc.dll needs libvlccore.dll from the same folder; load it by full path first.
            NativeLibrary.getInstance(File(folder, "libvlccore.dll").absolutePath)
            val library = Native.load(File(folder, "libvlc.dll").absolutePath, LibVlc::class.java)
            val version = library.libvlc_get_version()
            if (!version.startsWith("3.")) return Status.Missing("VLC $version was found; version 3 is needed.")
            loaded = library
            Status.Ready(folder, version)
        } catch (failure: UnsatisfiedLinkError) {
            Status.Missing("VLC was found but could not be loaded (a 64-bit VLC is needed).")
        }
    }
}

package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.model.MediaAddress
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.StringArray
import com.sun.jna.ptr.PointerByReference
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

enum class PlaybackState { IDLE, OPENING, BUFFERING, PLAYING, PAUSED, STOPPED, ENDED, FAILED }

/** What the player shows: VLC 3 reports a stream it could not open (a 404, say) as ENDED, not FAILED. */
enum class PlaybackOutcome {
    LOADING, PLAYING, PAUSED, FINISHED, FAILED;

    companion object {
        /** [played] is whether this stream ever reached PLAYING. */
        fun of(state: PlaybackState, played: Boolean): PlaybackOutcome = when (state) {
            PlaybackState.PLAYING -> PLAYING
            PlaybackState.PAUSED -> PAUSED
            PlaybackState.FAILED -> FAILED
            PlaybackState.ENDED, PlaybackState.STOPPED -> if (played) FINISHED else FAILED
            else -> LOADING
        }
    }
}

/**
 * An audio or subtitle track as libVLC lists it; id -1 is "off" (subtitles) or "disabled" (audio). [language] is the
 * stream's language tag for the track (such as "en"), or null when the stream does not say.
 */
data class Track(val id: Int, val name: String, val language: String? = null)

/** Everything the controls show, read in one go on the player's thread. */
data class PlayerSnapshot(
    val state: PlaybackState,
    val timeMs: Long,
    val lengthMs: Long,
    val seekable: Boolean,
    val volume: Int,
    val muted: Boolean,
    val audioTracks: List<Track>,
    val audioTrack: Int,
    val subtitleTracks: List<Track>,
    val subtitleTrack: Int,
) {
    companion object {
        val Closed = PlayerSnapshot(PlaybackState.STOPPED, -1, -1, false, 0, false, emptyList(), -1, emptyList(), -1)
    }
}

/**
 * One libVLC player. Every libVLC call runs on this player's own thread, in order: starting or stopping a slow
 * network stream can take seconds in VLC 3, and that must not hold the app's window. State is read by polling
 * ([snapshot]), which avoids native callbacks into the JVM.
 */
class VlcPlayer private constructor(private val vlc: LibVlc, private val instance: Pointer, private val player: Pointer) {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "libvlc-player").apply { isDaemon = true } }
    private val thread = executor.asCoroutineDispatcher()
    /** Only read and written on [thread]. */
    private var closed = false
    /** Set once [thread] has been shut down; later calls return at once instead of dispatching to it. */
    @Volatile private var finished = false

    private suspend fun <T> onPlayerThread(whenClosed: T, block: () -> T): T =
        if (finished) whenClosed else withContext(thread) { if (closed) whenClosed else block() }

    /** Draws into the native window [hwnd] (a heavyweight AWT component's handle); null leaves video off. */
    suspend fun attach(hwnd: Pointer?) = onPlayerThread(Unit) {
        vlc.libvlc_media_player_set_hwnd(player, hwnd)
        // Keep mouse and keys with the app rather than VLC's video window.
        vlc.libvlc_video_set_mouse_input(player, 0)
        vlc.libvlc_video_set_key_input(player, 0)
    }

    /** Starts [address] with libVLC media [options] (such as ":audio-language=ar"); false when libVLC refused to start it. */
    suspend fun play(address: MediaAddress, options: List<String> = emptyList()): Boolean = onPlayerThread(false) {
        val media = vlc.libvlc_media_new_location(instance, address.reveal()) ?: return@onPlayerThread false
        try {
            options.forEach { vlc.libvlc_media_add_option(media, it) }
            vlc.libvlc_media_player_set_media(player, media)
        } finally { vlc.libvlc_media_release(media) }
        vlc.libvlc_media_player_play(player) == 0
    }

    suspend fun setPaused(paused: Boolean) = onPlayerThread(Unit) { vlc.libvlc_media_player_set_pause(player, if (paused) 1 else 0) }
    suspend fun stop() = onPlayerThread(Unit) { vlc.libvlc_media_player_stop(player) }
    suspend fun seek(timeMs: Long) = onPlayerThread(Unit) { vlc.libvlc_media_player_set_time(player, timeMs.coerceAtLeast(0)) }
    suspend fun setVolume(percent: Int) = onPlayerThread(Unit) { vlc.libvlc_audio_set_volume(player, percent.coerceIn(0, 100)) }
    suspend fun setMuted(muted: Boolean) = onPlayerThread(Unit) { vlc.libvlc_audio_set_mute(player, if (muted) 1 else 0) }
    suspend fun selectAudio(id: Int) = onPlayerThread(false) { vlc.libvlc_audio_set_track(player, id) == 0 }
    suspend fun selectSubtitles(id: Int) = onPlayerThread(false) { vlc.libvlc_video_set_spu(player, id) == 0 }

    /** How the picture fills a video area of [width] x [height]; see [PictureMode.geometry]. */
    suspend fun setPicture(mode: PictureMode, width: Int, height: Int) = onPlayerThread(Unit) {
        val geometry = mode.geometry(width, height)
        vlc.libvlc_video_set_crop_geometry(player, geometry.crop)
        vlc.libvlc_video_set_aspect_ratio(player, geometry.aspect)
    }

    /** Whether the current sound output lists any device; a computer without a sound device lists none. */
    internal suspend fun hasSoundDevice(): Boolean = onPlayerThread(false) {
        val devices = vlc.libvlc_audio_output_device_enum(player) ?: return@onPlayerThread false
        vlc.libvlc_audio_output_device_list_release(devices)
        true
    }

    suspend fun snapshot(): PlayerSnapshot = onPlayerThread(PlayerSnapshot.Closed) {
        val languages = languages()
        PlayerSnapshot(
            state = stateOf(vlc.libvlc_media_player_get_state(player)),
            timeMs = vlc.libvlc_media_player_get_time(player),
            lengthMs = vlc.libvlc_media_player_get_length(player),
            seekable = vlc.libvlc_media_player_is_seekable(player) != 0,
            volume = vlc.libvlc_audio_get_volume(player),
            muted = vlc.libvlc_audio_get_mute(player) == 1,
            audioTracks = tracks(vlc.libvlc_audio_get_track_description(player), languages),
            audioTrack = vlc.libvlc_audio_get_track(player),
            subtitleTracks = tracks(vlc.libvlc_video_get_spu_description(player), languages),
            subtitleTrack = vlc.libvlc_video_get_spu(player),
        )
    }

    /** Stops and frees this player and its thread; later calls do nothing. The libVLC instance stays (see [create]). */
    suspend fun close() {
        onPlayerThread(Unit) {
            vlc.libvlc_media_player_stop(player)
            vlc.libvlc_media_player_release(player)
            closed = true
        }
        finished = true
        executor.shutdown()
    }

    /**
     * [close] for callers that cannot suspend, such as a disposing window: it waits, so the video window outlives
     * the playback that draws into it.
     */
    fun closeAndWait() = runBlocking { close() }

    /**
     * The language of each elementary stream of the current media, by track id (libvlc_media_tracks_get). Only on
     * [thread].
     */
    private fun languages(): Map<Int, String> {
        val media = vlc.libvlc_media_player_get_media(player) ?: return emptyMap()
        try {
            val array = PointerByReference()
            val count = vlc.libvlc_media_tracks_get(media, array)
            val tracks = array.value ?: return emptyMap()
            try {
                return buildMap {
                    for (track in tracks.getPointerArray(0, count)) {
                        val language = track.getPointer(TRACK_LANGUAGE_OFFSET)?.getString(0, "UTF-8")
                        languageTag(language)?.let { put(track.getInt(TRACK_ID_OFFSET), it) }
                    }
                }
            } finally {
                vlc.libvlc_media_tracks_release(tracks, count)
            }
        } finally {
            vlc.libvlc_media_release(media)
        }
    }

    /** Reads libVLC's track list (libvlc_track_description_t: int id, char *name, next) and frees it. */
    private fun tracks(list: Pointer?, languages: Map<Int, String>): List<Track> {
        if (list == null) return emptyList()
        try {
            return buildList {
                var item: Pointer? = list
                while (item != null) {
                    val name = item.getPointer(NAME_OFFSET)?.getString(0, "UTF-8").orEmpty()
                    val id = item.getInt(0)
                    add(Track(id, name, languages[id]))
                    item = item.getPointer(NEXT_OFFSET)
                }
            }
        } finally {
            vlc.libvlc_track_description_list_release(list)
        }
    }

    companion object {
        /** Options for every player: no title overlay over the video, quiet logs, a 1.5 s network buffer. */
        private val BASE_OPTIONS = listOf("--no-video-title-show", "--quiet", "--no-stats", "--network-caching=1500")
        // libvlc_track_description_t on a 64-bit build: the int id is padded to pointer alignment.
        private val NAME_OFFSET = Native.POINTER_SIZE.toLong()
        private val NEXT_OFFSET = 2L * Native.POINTER_SIZE
        // libvlc_media_track_t: uint32 codec, uint32 fourcc, int id, int type, int profile, int level, a pointer
        // (the audio/video/subtitle details), unsigned bitrate, then char *psz_language.
        private const val TRACK_ID_OFFSET = 8L
        private val TRACK_LANGUAGE_OFFSET = 24L + 2 * Native.POINTER_SIZE

        /**
         * One libVLC instance per option set, kept for the life of the app: starting libVLC scans its plugins,
         * and releasing the last instance unloads them. Each custom subtitle look is an option set, so there are at
         * most a few dozen. The native option strings stay with their instance
         * because libVLC may keep pointers into them.
         */
        private val instances = mutableMapOf<List<String>, Pair<Pointer, StringArray>>()

        /** A new player, or null when VLC is missing ([VlcRuntime.status] says why). [extra] adds libVLC options. */
        fun create(vararg extra: String): VlcPlayer? {
            if (VlcRuntime.status !is VlcRuntime.Status.Ready) return null
            val vlc = VlcRuntime.api ?: return null
            val instance = synchronized(instances) {
                val list = BASE_OPTIONS + extra
                instances[list]?.first ?: run {
                    val options = StringArray(list.toTypedArray())
                    val created = vlc.libvlc_new(list.size, options) ?: return null
                    instances[list] = created to options
                    created
                }
            }
            val player = vlc.libvlc_media_player_new(instance) ?: return null
            return VlcPlayer(vlc, instance, player)
        }

        /** libvlc_state_t in VLC 3. */
        internal fun stateOf(code: Int): PlaybackState = when (code) {
            1 -> PlaybackState.OPENING
            2 -> PlaybackState.BUFFERING
            3 -> PlaybackState.PLAYING
            4 -> PlaybackState.PAUSED
            5 -> PlaybackState.STOPPED
            6 -> PlaybackState.ENDED
            7 -> PlaybackState.FAILED
            else -> PlaybackState.IDLE
        }
    }
}

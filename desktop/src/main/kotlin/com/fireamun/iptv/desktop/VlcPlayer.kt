package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.model.MediaAddress
import com.sun.jna.Pointer
import com.sun.jna.StringArray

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
 * One libVLC player. State is read by polling ([state]), which avoids native callbacks into the JVM.
 * Not thread-safe: use it from one thread (the UI thread in the app).
 */
class VlcPlayer private constructor(private val vlc: LibVlc, private val instance: Pointer, private val player: Pointer) : AutoCloseable {
    private var closed = false

    /** Draws into the native window [hwnd] (a heavyweight AWT component's handle); null leaves video off. */
    fun attach(hwnd: Pointer?) {
        check(!closed)
        vlc.libvlc_media_player_set_hwnd(player, hwnd)
        // Keep mouse and keys with the app rather than VLC's video window.
        vlc.libvlc_video_set_mouse_input(player, 0)
        vlc.libvlc_video_set_key_input(player, 0)
    }

    /** Starts [address]; false when libVLC refused to start it. */
    fun play(address: MediaAddress): Boolean {
        check(!closed)
        val media = vlc.libvlc_media_new_location(instance, address.reveal()) ?: return false
        try { vlc.libvlc_media_player_set_media(player, media) } finally { vlc.libvlc_media_release(media) }
        return vlc.libvlc_media_player_play(player) == 0
    }

    fun setPaused(paused: Boolean) { if (!closed) vlc.libvlc_media_player_set_pause(player, if (paused) 1 else 0) }
    fun stop() { if (!closed) vlc.libvlc_media_player_stop(player) }

    val state: PlaybackState get() = if (closed) PlaybackState.STOPPED else stateOf(vlc.libvlc_media_player_get_state(player))
    /** Playback position in milliseconds, or -1 when nothing is playing. */
    val timeMs: Long get() = if (closed) -1 else vlc.libvlc_media_player_get_time(player)

    /** Stops and frees this player. The libVLC instance it came from stays (see [create]). */
    override fun close() {
        if (closed) return
        vlc.libvlc_media_player_stop(player)
        vlc.libvlc_media_player_release(player)
        closed = true
    }

    companion object {
        /** Options for every player: no title overlay over the video, quiet logs, a 1.5 s network buffer. */
        private val BASE_OPTIONS = listOf("--no-video-title-show", "--quiet", "--no-stats", "--network-caching=1500")

        /**
         * One libVLC instance per option set, kept for the life of the app: starting libVLC scans its plugins,
         * and releasing the last instance unloads them. The native option strings stay with their instance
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

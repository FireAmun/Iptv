package com.fireamun.iptv.core.data

import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest

/**
 * Keys that name the same playlist item on two paired devices. A key is the SHA-256 of the item's server item number
 * (with the server and account, for server logins) or of its stream link, so it never carries a title or a link.
 * Keys only travel over the paired, pinned remote connection; storage keeps them sealed per playlist.
 */
object SyncKeys {
    private val HEX = Regex("[0-9a-f]{64}")

    fun valid(key: String): Boolean = HEX.matches(key)

    /**
     * Null when the item has neither a server item number nor a link (it cannot be matched elsewhere). An item of a
     * server account is named by the account's user name and its server item number, from the login or from the
     * account's own stream link, so the same account matches whether a device added it by login or by its playlist
     * link, and whatever address the server was reached by. Anything else is named by its stream link.
     */
    fun forItem(source: SourceSpec, providerKey: String?, address: MediaAddress?): String? {
        val xtream = source.xtream
        val item = when {
            providerKey != null && xtream != null -> XtreamConnection.StreamItem(xtream.accountName(), providerKey)
            address != null -> xtream?.itemOf(address) ?: XtreamConnection.itemOf(address, source.url?.let(XtreamConnection::credentialsOf))
            else -> null
        }
        val material = when {
            item != null -> "account\u0000${item.account}\u0000${item.key}"
            address != null -> "locator\u0000${address.reveal()}"
            else -> return null
        }
        val bytes = "amariptv-sync-v1\u0000$material".toByteArray(Charsets.UTF_8)
        return try {
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            try { hex(hash) } finally { hash.fill(0) }
        } finally { bytes.fill(0) }
    }

    internal fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (byte in bytes) {
            val value = byte.toInt() and 255
            append("0123456789abcdef"[value ushr 4]); append("0123456789abcdef"[value and 15])
        }
    }
}

/** A favourite added ([favourite] true) or removed at [changedAtMs]; the newer change wins on the other device. */
data class FavouriteSync(val key: String, val favourite: Boolean, val changedAtMs: Long) {
    init { require(SyncKeys.valid(key) && changedAtMs >= 0) }
}

/** The episode of a server-login series; the receiving device finds its own link for it. */
data class EpisodeSync(val providerKey: String, val title: String?, val season: Int?, val episode: Int?) {
    init {
        require(validEpisodeKey(providerKey))
        require(title == null || title.length <= 512 && title.none(Char::isISOControl))
        require(season == null || season >= 0)
        require(episode == null || episode >= 0)
    }
    override fun toString() = "[protected episode]"
}

/** Where a movie or episode was left, keyed by its movie, episode or series item. The newer watch wins. */
data class ProgressSync(val key: String, val episode: EpisodeSync?, val progress: WatchProgress) {
    init { require(SyncKeys.valid(key)) }
    override fun toString() = "[protected progress]"
}

data class SyncSnapshot(val favourites: List<FavouriteSync> = emptyList(), val progress: List<ProgressSync> = emptyList()) {
    val isEmpty get() = favourites.isEmpty() && progress.isEmpty()
}

/** Where an outgoing item sits, so parental locks can keep it on this device. */
data class SyncItemInfo(val sourceId: String, val kind: ContentKind, val group: String?)

/** [cursor] is passed back to [SyncPersistence.syncChanges] to get only what changed after this snapshot. */
class SyncChanges(val snapshot: SyncSnapshot, val cursor: Long)

/**
 * An episode the other device was watching that this device has never opened, so it has no link for it yet.
 * [connection] is the matching playlist's own login, used to look the episode up on its server.
 */
class EpisodeNeed(val sourceId: String, val rootItemId: Int, val seriesId: Long, val connection: XtreamConnection, val change: ProgressSync) {
    override fun toString() = "[protected episode need]"
}

/** [favouritesChanged] is set when a favourite was added or removed here, not only a watch position. */
class SyncApplied(val changed: Boolean, val needsEpisodes: List<EpisodeNeed> = emptyList(), val favouritesChanged: Boolean = false)

/** Favourites and Continue Watching shared with a paired device. */
interface SyncPersistence {
    /** Increases whenever a favourite or watch position changes on this device (also when a sync applied one). */
    val localChanges: StateFlow<Long>

    /**
     * Everything to share when [after] is 0 (or too old to know), otherwise what changed after that cursor.
     * Items for which [share] is false (for example in a locked category) are left out.
     */
    suspend fun syncChanges(after: Long, share: (SyncItemInfo) -> Boolean): SyncChanges

    /** Applies the other device's changes where they are newer than this device's own. */
    suspend fun applySync(snapshot: SyncSnapshot): SyncApplied

    /** Saves [need] with the episode link found on this device's server, if it is still the newer watch. */
    suspend fun applyEpisode(need: EpisodeNeed, snapshot: EpisodeSnapshot): Boolean
}

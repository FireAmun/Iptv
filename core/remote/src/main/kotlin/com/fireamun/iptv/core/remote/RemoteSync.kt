package com.fireamun.iptv.core.remote

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.flow.StateFlow

/** A favourite added or removed at [changedAtMs] on one device. [key] names the item without its title or link. */
data class SyncedFavourite(val key: String, val favourite: Boolean, val changedAtMs: Long)

/**
 * Where a movie or episode was left on one device. [episodeKey] (with its title and numbers) is set for an episode of a
 * server-login series, whose [key] names the series.
 */
data class SyncedProgress(val key: String, val positionMs: Long, val durationMs: Long?, val completed: Boolean, val watchedAtMs: Long,
    val episodeKey: String? = null, val episodeTitle: String? = null, val season: Int? = null, val episode: Int? = null) {
    override fun toString() = "SyncedProgress(watchedAtMs=$watchedAtMs)"
}

class SyncBatch(val favourites: List<SyncedFavourite> = emptyList(), val progress: List<SyncedProgress> = emptyList()) {
    val isEmpty get() = favourites.isEmpty() && progress.isEmpty()
}

/**
 * Favourites and Continue Watching kept in step between the TV and a paired phone while they are connected. Each side
 * sends everything when the connection starts, then what changes; the receiving app keeps whichever change is newer.
 */
interface RemoteSync {
    /** Increases whenever something to share changed on this device. */
    val changes: StateFlow<Long>

    /** Everything when [cursor] is 0, otherwise what changed after it; with the cursor to pass next time. */
    suspend fun changesAfter(cursor: Long): Pair<SyncBatch, Long>

    /** Applies what the other device sent. Must return promptly; slow follow-up work belongs elsewhere. */
    suspend fun receive(batch: SyncBatch)
}

internal const val MAX_SYNC_ITEMS = 200
internal const val MAX_EPISODE_TITLE = 512
private const val MAX_POSITION_MS = 1_000L * 60 * 60 * 24 * 30
private val EPISODE_KEY = Regex("EPISODE:[1-9][0-9]{0,18}")

/** Splits [batch] into messages that each fit one frame, with room left for a request id. */
internal fun syncMessages(batch: SyncBatch): List<JsonObject> {
    val limit = MAX_FRAME_BYTES - 512
    val messages = ArrayList<JsonObject>()
    var favourites = JsonArray(); var progress = JsonArray(); var size = 0; var count = 0
    fun flush() {
        if (count == 0) return
        messages += message("sync").apply { add("f", favourites); add("p", progress) }
        favourites = JsonArray(); progress = JsonArray(); size = 0; count = 0
    }
    fun add(element: com.google.gson.JsonElement, into: () -> JsonArray) {
        val length = element.toString().toByteArray(Charsets.UTF_8).size + 1
        if (size + length > limit || count >= MAX_SYNC_ITEMS) flush()
        into().add(element); size += length; count++
    }
    for (item in batch.favourites) add(JsonArray().apply { add(item.key); add(if (item.favourite) 1 else 0); add(item.changedAtMs) }) { favourites }
    for (item in batch.progress) add(JsonObject().apply {
        addProperty("k", item.key); addProperty("p", item.positionMs); item.durationMs?.let { addProperty("d", it) }
        addProperty("c", if (item.completed) 1 else 0); addProperty("w", item.watchedAtMs)
        item.episodeKey?.let { addProperty("e", it) }; item.episodeTitle?.let { addProperty("n", it) }
        item.season?.let { addProperty("s", it) }; item.episode?.let { addProperty("x", it) }
    }) { progress }
    flush()
    return messages
}

/** The batch in a sync message, or null when anything in it is malformed, out of range or too large. */
internal fun syncBatch(message: JsonObject): SyncBatch? {
    val favourites = (message.get("f") ?: JsonArray()) as? JsonArray ?: return null
    val progress = (message.get("p") ?: JsonArray()) as? JsonArray ?: return null
    if (favourites.size() + progress.size() > MAX_SYNC_ITEMS) return null
    val parsedFavourites = favourites.map { element ->
        val row = element as? JsonArray ?: return null
        if (row.size() != 3) return null
        val key = row[0].string()?.takeIf { HEX_64.matches(it) } ?: return null
        val on = row[1].long() ?: return null
        val at = row[2].long()?.takeIf { it >= 0 } ?: return null
        if (on != 0L && on != 1L) return null
        SyncedFavourite(key, on == 1L, at)
    }
    val parsedProgress = progress.map { element ->
        val row = element as? JsonObject ?: return null
        val key = row.get("k").string()?.takeIf { HEX_64.matches(it) } ?: return null
        val position = row.get("p").long()?.takeIf { it in 0..MAX_POSITION_MS } ?: return null
        val duration = if (row.has("d")) row.get("d").long()?.takeIf { it in 1..MAX_POSITION_MS } ?: return null else null
        val completed = row.get("c").long()?.takeIf { it == 0L || it == 1L } ?: return null
        val watched = row.get("w").long()?.takeIf { it >= 0 } ?: return null
        val episodeKey = if (row.has("e")) row.get("e").string()?.takeIf { EPISODE_KEY.matches(it) } ?: return null else null
        val title = if (row.has("n")) row.get("n").string()?.takeIf { it.length <= MAX_EPISODE_TITLE }?.let(::cleanTyped) ?: return null else null
        val season = if (row.has("s")) row.get("s").long()?.takeIf { it in 0..100_000 }?.toInt() ?: return null else null
        val episode = if (row.has("x")) row.get("x").long()?.takeIf { it in 0..100_000 }?.toInt() ?: return null else null
        if (episodeKey == null && (title != null || season != null || episode != null)) return null
        SyncedProgress(key, position, duration, completed == 1L, watched, episodeKey, title, season, episode)
    }
    return SyncBatch(parsedFavourites, parsedProgress)
}

private fun com.google.gson.JsonElement?.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.asString
private fun com.google.gson.JsonElement?.long(): Long? = (this as? JsonPrimitive)?.takeIf { it.isNumber }?.asString?.toLongOrNull()

package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.data.WatchProgress
import com.fireamun.iptv.core.data.XtreamConnection
import com.fireamun.iptv.core.model.Channel
import com.fireamun.iptv.core.model.CategoryLocks
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.MAX_CATALOGUE_ENTRIES
import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.model.SourceKind
import com.fireamun.iptv.core.model.normalizeSourceName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Where a saved playlist came from, so it can be refreshed. Each can carry a provider login: never log them. */
sealed interface PlaylistOrigin {
    class Web(val address: MediaAddress) : PlaylistOrigin { override fun toString() = "[protected playlist address]" }
    class LocalFile(val path: String) : PlaylistOrigin { override fun toString() = "[protected playlist file]" }

    /** A server login (Xtream-compatible), as the Android app's Server login form takes it. */
    class Server private constructor(val server: String, val username: String, val password: String, val connection: XtreamConnection) : PlaylistOrigin {
        override fun toString() = "[protected server login]"
        companion object {
            /** Null when the Android app would refuse the login: no web address, an empty name or password, and so on. */
            fun create(server: String, username: String, password: String): Server? =
                XtreamConnection.create(server, username, password)?.let { Server(it.address.reveal(), username, password, it) }
        }
    }

    val kind: SourceKind get() = when (this) { is Web -> SourceKind.URL; is LocalFile -> SourceKind.FILE; is Server -> SourceKind.XTREAM }
    /**
     * The same address or file gives the same identity, so opening it again updates the saved copy. A server login is
     * the server and user name, so a new password updates the same playlist.
     */
    val identity: String get() = when (this) {
        is Web -> "web:" + address.reveal()
        is LocalFile -> "file:" + runCatching { File(path).canonicalPath }.getOrDefault(path).lowercase()
        is Server -> "server:$server\u0000$username"
    }
    val unencrypted: Boolean get() = when (this) { is Web -> address.isCleartext; is LocalFile -> false; is Server -> connection.address.isCleartext }
    /** The provider login behind a server login or a server playlist address (get.php), as the Android app finds it. */
    val xtream: XtreamConnection? get() = when (this) { is Server -> connection; is Web -> XtreamConnection.fromPlaylistUrl(address); is LocalFile -> null }
}

/** Another saved playlist already has the server and user name an edited login was given. */
class LoginInUse : Exception("Another saved playlist has this login")

/** A saved playlist as the list shows it. [account] is true when its provider can be asked for the subscription details. */
data class SavedPlaylist(val id: String, val name: String, val kind: SourceKind, val savedAtMillis: Long, val count: Int, val unencrypted: Boolean,
    val account: Boolean = false) {
    override fun toString() = "[saved playlist]"
}

data class PlaylistDirectory(val playlists: List<SavedPlaylist> = emptyList(), val activeId: String? = null) {
    override fun toString() = "[saved playlist directory]"
}

/** [marks] is null when the playlist's favourites and history could not be read; new ones then replace them. */
class LoadedPlaylist(val playlist: SavedPlaylist, val entries: List<PlaylistEntry>, val marks: PlaylistMarks? = PlaylistMarks()) {
    override fun toString() = "[protected saved playlist]"
}

/**
 * The Windows saved library: each playlist's channels in its own file under [folder], with an index of names, where
 * each came from and which is open. Every file is AES-GCM encrypted with a random key, and that key is sealed with
 * Windows DPAPI ([protector]) for this Windows account, as the Android app keeps its key in the Android Keystore.
 * Nothing about a playlist (its address, file path, name or channels) is stored in the clear.
 */
class SavedPlaylists(
    private val folder: File = defaultFolder(),
    private val protector: SecretProtector = Dpapi,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private var key: SecretKeySpec? = null

    /** A favourite or position that changed in saved playlist [id], for the phone remote's sync. */
    internal data class Touch(val id: String, val key: String, val favourite: Boolean)
    private val changeCount = MutableStateFlow(0L)
    // The newest changes, in memory only: a phone that connects again is sent everything, as on Android.
    private val journal = ArrayDeque<Pair<Long, Touch>>()
    private var journalFloor = 0L

    /** Increases whenever a favourite or position changes in any saved playlist, also when a phone's change was applied. */
    val marksChanges: StateFlow<Long> = changeCount.asStateFlow()

    /** The cursor now, with what changed after [after]; null when everything should be sent (first time or too old). */
    internal fun touchedAfter(after: Long): Pair<Long, List<Touch>?> = synchronized(journal) {
        val now = changeCount.value
        if (after <= 0 || after < journalFloor || after > now) now to null
        else now to journal.filter { it.first > after }.map { it.second }.distinct()
    }

    private fun record(id: String, before: PlaylistMarks, after: PlaylistMarks) {
        val touched = ArrayList<Touch>()
        for (key in (before.changedAt.keys + after.changedAt.keys + before.favourites + after.favourites).toSet())
            if ((key in before.favourites) != (key in after.favourites) || before.changedAt[key] != after.changedAt[key]) touched += Touch(id, key, true)
        for ((key, value) in after.progress) if (before.progress[key] != value || before.episodes[key] != after.episodes[key]) touched += Touch(id, key, false)
        if (touched.isEmpty()) return
        synchronized(journal) {
            for (touch in touched) {
                val next = changeCount.value + 1
                journal.addLast(next to touch)
                changeCount.value = next
            }
            while (journal.size > MAX_JOURNAL) journalFloor = journal.removeFirst().first
        }
    }

    /** A saved playlist as the phone remote's sync sees it: where it came from, when it was saved, and its marks. */
    internal class SyncSource(val id: String, val savedAtMillis: Long, val origin: PlaylistOrigin, val marks: PlaylistMarks)

    /** Every saved playlist whose marks can be read. */
    internal suspend fun syncSources(): List<SyncSource> = locked {
        readIndex().records.mapNotNull { record -> marksOrNull(record.id)?.let { SyncSource(record.id, record.savedAtMillis, record.origin, it) } }
    }

    /** The channels of saved playlist [id], or null when it is gone. */
    internal suspend fun entriesOf(id: String): List<PlaylistEntry>? = locked {
        readIndex().records.firstOrNull { it.id == id }?.let { decodeEntries(readSealed(playlistFile(it.id), "playlist:${it.id}")) }
    }

    private class Record(val id: String, val name: String, val savedAtMillis: Long, val count: Int, val origin: PlaylistOrigin) {
        fun shown() = SavedPlaylist(id, name, origin.kind, savedAtMillis, count, origin.unencrypted, origin.xtream != null)
    }
    private class Index(val records: List<Record>, val activeId: String?)

    suspend fun directory(): PlaylistDirectory = locked { readIndex().let { index -> PlaylistDirectory(index.records.map(Record::shown), index.activeId) } }

    /** The playlist that was open last time, or null when nothing is saved. */
    suspend fun restore(): LoadedPlaylist? = locked {
        val index = readIndex()
        index.records.firstOrNull { it.id == index.activeId }?.let { load(it) }
    }

    /**
     * Saves [entries] from [origin] and makes it the open playlist. Opening the same address, file or login again
     * replaces its channels and keeps its name unless [name] gives a new one; a new playlist takes [name] or a name from
     * the address, file or server. [replacing] is a saved playlist whose login was edited: it takes the new login and
     * keeps its favourites and history, unless another saved playlist already has that login ([LoginInUse]).
     */
    suspend fun save(origin: PlaylistOrigin, entries: List<PlaylistEntry>, name: String? = null, replacing: String? = null): LoadedPlaylist = locked {
        if (entries.size > MAX_CATALOGUE_ENTRIES) throw ImportFailure(ImportError.TOO_MANY_ENTRIES)
        val index = readIndex()
        val previous = replacing?.let { id -> index.records.firstOrNull { it.id == id } ?: throw ImportFailure(ImportError.STORAGE) }
            ?: index.records.firstOrNull { it.origin.identity == origin.identity }
        if (replacing != null) checkLoginFree(index, origin, replacing)
        val id = previous?.id ?: newId()
        val record = Record(id, name?.let(::normalizeSourceName) ?: previous?.name ?: defaultName(origin), clock(), entries.size, origin)
        writeSealed(playlistFile(id), "playlist:$id", encodeEntries(entries))
        val records = if (previous == null) index.records + record else index.records.map { if (it.id == id) record else it }
        writeIndex(Index(records, id))
        // Favourites and history are kept by channel identity, so a refresh keeps them.
        LoadedPlaylist(record.shown(), entries, marksOrNull(id))
    }

    /** Opens a saved playlist from disk (no network) and remembers it as the open one. */
    suspend fun activate(id: String): LoadedPlaylist = locked {
        val index = readIndex()
        val record = index.records.firstOrNull { it.id == id } ?: throw ImportFailure(ImportError.STORAGE)
        val loaded = load(record)
        if (index.activeId != id) writeIndex(Index(index.records, id))
        loaded
    }

    /** Throws [LoginInUse] when a saved playlist other than [replacing] already has [origin]'s login; asked before loading. */
    suspend fun checkLoginFree(origin: PlaylistOrigin, replacing: String) = locked { checkLoginFree(readIndex(), origin, replacing) }

    private fun checkLoginFree(index: Index, origin: PlaylistOrigin, replacing: String) {
        if (index.records.any { it.id != replacing && it.origin.identity == origin.identity }) throw LoginInUse()
    }

    /** Where [id] came from, to load it again. */
    suspend fun origin(id: String): PlaylistOrigin = locked { readIndex().records.firstOrNull { it.id == id }?.origin ?: throw ImportFailure(ImportError.STORAGE) }

    suspend fun rename(id: String, name: String) = locked {
        val clean = normalizeSourceName(name) ?: throw ImportFailure(ImportError.INVALID_NAME)
        val index = readIndex()
        if (index.records.none { it.id == id }) throw ImportFailure(ImportError.STORAGE)
        writeIndex(Index(index.records.map { if (it.id == id) Record(it.id, clean, it.savedAtMillis, it.count, it.origin) else it }, index.activeId))
    }

    /** Deletes [id]. If it was open, the next saved playlist (if any) becomes the open one; returns it when it can be read. */
    suspend fun remove(id: String): LoadedPlaylist? = locked {
        val index = readIndex()
        val position = index.records.indexOfFirst { it.id == id }
        if (position < 0) return@locked null
        val records = index.records.filterNot { it.id == id }
        val next = if (index.activeId == id) records.getOrNull(position.coerceAtMost(records.lastIndex)) else records.firstOrNull { it.id == index.activeId }
        writeIndex(Index(records, next?.id))
        playlistFile(id).delete()
        marksFile(id).delete()
        // The removal stands even if the next playlist cannot be read; it then shows its own error when chosen.
        if (index.activeId == id) next?.let { runCatching { load(it) }.getOrNull() } else null
    }

    /**
     * Changes [id]'s favourites and history on disk with [change] and returns the result. Changes are applied in the
     * order they are made. Marks that could not be read are replaced.
     */
    suspend fun updateMarks(id: String, change: (PlaylistMarks) -> PlaylistMarks): PlaylistMarks = locked {
        if (readIndex().records.none { it.id == id }) throw ImportFailure(ImportError.STORAGE)
        val read = marksOrNull(id)
        val before = read ?: PlaylistMarks()
        val next = change(before)
        // Unchanged marks are not written again, but marks that could not be read are always replaced.
        if (next != before || read == null) { writeMarks(id, next); record(id, before, next) }
        next
    }

    /**
     * Deletes every saved playlist and the key. This is the way out when the library can no longer be opened, for
     * example after the Windows password was reset by an administrator, which leaves DPAPI unable to open the key.
     */
    suspend fun clear() = locked {
        key = null
        folder.listFiles()?.filter { it.name == INDEX || it.name == KEY || it.name.startsWith("playlist-") || it.name.startsWith("marks-") || it.name.endsWith(".tmp") }
            ?.forEach { if (!it.delete() && it.exists()) throw IOException("A saved playlist file could not be deleted") }
        Unit
    }

    private suspend fun <T> locked(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            try { block() }
            catch (failure: ImportFailure) { throw failure }
            catch (_: IOException) { throw ImportFailure(ImportError.STORAGE) }
            catch (_: GeneralSecurityException) { throw ImportFailure(ImportError.STORAGE) }
            catch (_: IllegalArgumentException) { throw ImportFailure(ImportError.STORAGE) }
            catch (_: IllegalStateException) { throw ImportFailure(ImportError.STORAGE) }
        }
    }

    private fun load(record: Record): LoadedPlaylist =
        LoadedPlaylist(record.shown(), decodeEntries(readSealed(playlistFile(record.id), "playlist:${record.id}")), marksOrNull(record.id))

    /** [id]'s favourites and history: empty when none are saved, null when they cannot be read. */
    private fun marksOrNull(id: String): PlaylistMarks? {
        val file = marksFile(id)
        if (!file.isFile) return PlaylistMarks()
        return try {
            decodeMarks(readSealed(file, "marks:$id"))
        } catch (_: IOException) { null } catch (_: GeneralSecurityException) { null } catch (_: IllegalArgumentException) { null } catch (_: IllegalStateException) { null }
    }

    private fun writeMarks(id: String, marks: PlaylistMarks) = writeSealed(marksFile(id), "marks:$id", encodeMarks(marks))

    private fun readIndex(): Index {
        val file = File(folder, INDEX)
        if (!file.isFile) return Index(emptyList(), null)
        return DataInputStream(ByteArrayInputStream(readSealed(file, "index"))).use { input ->
            require(input.readUnsignedByte() == VERSION)
            val active = input.readOptional()
            val records = List(input.readInt().also { require(it in 0..10_000) }) {
                val id = input.readText().also { require(it.matches(ID)) }
                val name = input.readText()
                val savedAt = input.readLong()
                val count = input.readInt()
                val origin = when (input.readUnsignedByte()) {
                    1 -> PlaylistOrigin.Web(MediaAddress.parse(input.readText()) ?: error("Invalid saved address"))
                    2 -> PlaylistOrigin.LocalFile(input.readText())
                    3 -> PlaylistOrigin.Server.create(input.readText(), input.readText(), input.readText()) ?: error("Invalid saved login")
                    else -> error("Unknown origin")
                }
                Record(id, name, savedAt, count, origin)
            }
            require(input.available() == 0)
            Index(records, active?.takeIf { id -> records.any { it.id == id } })
        }
    }

    private fun writeIndex(index: Index) {
        val bytes = ByteArrayOutputStream().also { out ->
            DataOutputStream(out).use { output ->
                output.writeByte(VERSION)
                output.writeOptional(index.activeId)
                output.writeInt(index.records.size)
                index.records.forEach { record ->
                    output.writeText(record.id); output.writeText(record.name); output.writeLong(record.savedAtMillis); output.writeInt(record.count)
                    when (val origin = record.origin) {
                        is PlaylistOrigin.Web -> { output.writeByte(1); output.writeText(origin.address.reveal()) }
                        is PlaylistOrigin.LocalFile -> { output.writeByte(2); output.writeText(origin.path) }
                        is PlaylistOrigin.Server -> { output.writeByte(3); output.writeText(origin.server); output.writeText(origin.username); output.writeText(origin.password) }
                    }
                }
            }
        }.toByteArray()
        writeSealed(File(folder, INDEX), "index", bytes)
    }

    /** The AES key, made once and kept sealed by [protector] in key.bin. */
    private fun key(): SecretKeySpec {
        key?.let { return it }
        val file = File(folder, KEY)
        val raw = if (file.isFile) protector.open(file.readBytes(), KEY_CONTEXT) else {
            ByteArray(32).also(SecureRandom()::nextBytes).also { fresh -> atomicWrite(file, protector.seal(fresh, KEY_CONTEXT)) }
        }
        require(raw.size == 32)
        return SecretKeySpec(raw, "AES").also { key = it; raw.fill(0) }
    }

    /** gzip, then AES-GCM with [context] as associated data: version byte, 12-byte nonce, ciphertext and tag. */
    private fun writeSealed(file: File, context: String, plain: ByteArray) {
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(plain) } }.toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        require(cipher.iv.size == 12)
        atomicWrite(file, byteArrayOf(SEALED.toByte()) + cipher.iv + cipher.doFinal(packed))
    }

    private fun readSealed(file: File, context: String): ByteArray {
        val bytes = file.readBytes()
        require(bytes.size > 29 && bytes[0] == SEALED.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 1, 12))
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        val packed = cipher.doFinal(bytes, 13, bytes.size - 13)
        return GZIPInputStream(ByteArrayInputStream(packed)).use { it.readBytes() }
    }

    private fun atomicWrite(file: File, bytes: ByteArray) {
        folder.mkdirs()
        // Its own temporary file, so two open windows never write into the same one.
        val temporary = File.createTempFile(file.name + ".", ".tmp", folder)
        try {
            temporary.writeBytes(bytes)
            try { Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            catch (_: IOException) { Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        } finally {
            temporary.delete()
        }
    }

    private fun playlistFile(id: String) = File(folder, "playlist-$id.bin")
    private fun marksFile(id: String) = File(folder, "marks-$id.bin")
    private fun newId() = ByteArray(12).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    companion object {
        private const val VERSION = 1
        private const val SEALED = 1
        private const val MARKS_VERSION = 4
        private const val MAX_JOURNAL = 2_000
        private const val INDEX = "library.bin"
        private const val KEY = "key.bin"
        private const val KEY_CONTEXT = "amar-iptv-desktop-library-key-v1"
        private val ID = Regex("[0-9a-f]{24}")

        /** %LOCALAPPDATA%\Amar Iptv\Library: per user and per computer, like the DPAPI key that guards it. */
        fun defaultFolder(): File = File(System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank) ?: System.getProperty("user.home"), "Amar Iptv/Library")

        /** The host of a web address or server, or a file's name without its extension. */
        fun defaultName(origin: PlaylistOrigin): String = when (origin) {
            is PlaylistOrigin.Web -> runCatching { java.net.URI(origin.address.reveal()).host }.getOrNull()
            is PlaylistOrigin.Server -> runCatching { java.net.URI(origin.server).host }.getOrNull()
            is PlaylistOrigin.LocalFile -> File(origin.path).nameWithoutExtension
        }?.let(::normalizeSourceName) ?: Words.playlist()

        internal fun encodeEntries(entries: List<PlaylistEntry>): ByteArray = ByteArrayOutputStream().also { out ->
            DataOutputStream(out).use { output ->
                output.writeByte(VERSION)
                output.writeInt(entries.size)
                entries.forEach { entry ->
                    val channel = entry.channel
                    output.writeInt(channel.id)
                    output.writeOptional(channel.title); output.writeOptional(channel.group); output.writeText(channel.kind.name)
                    output.writeOptionalInt(channel.season); output.writeOptionalInt(channel.episode)
                    output.writeOptional(channel.categoryKey); output.writeOptionalInt(channel.year)
                    output.writeBoolean(channel.rating != null); channel.rating?.let(output::writeDouble)
                    output.writeBoolean(channel.hasArtwork)
                    output.writeOptional(entry.address?.reveal())
                    output.writeBoolean(entry.seriesId != null); entry.seriesId?.let(output::writeLong)
                    output.writeOptional(entry.providerKey)
                    output.writeOptional(entry.artwork?.reveal())
                    output.writeOptional(entry.guideId)
                }
            }
        }.toByteArray()

        internal fun decodeEntries(bytes: ByteArray): List<PlaylistEntry> = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readUnsignedByte() == VERSION)
            val count = input.readInt().also { require(it in 0..MAX_CATALOGUE_ENTRIES) }
            val entries = ArrayList<PlaylistEntry>(count)
            repeat(count) {
                val channel = Channel(
                    id = input.readInt(), title = input.readOptional(), group = input.readOptional(), kind = ContentKind.valueOf(input.readText()),
                    season = input.readOptionalInt(), episode = input.readOptionalInt(), categoryKey = input.readOptional(), year = input.readOptionalInt(),
                    rating = if (input.readBoolean()) input.readDouble() else null, hasArtwork = input.readBoolean(),
                )
                val address = input.readOptional()?.let(MediaAddress::parse)
                val seriesId = if (input.readBoolean()) input.readLong() else null
                entries += PlaylistEntry(channel, address, seriesId, input.readOptional(), input.readOptional()?.let(MediaAddress::parse), input.readOptional())
            }
            require(input.available() == 0)
            entries
        }

        internal fun encodeMarks(marks: PlaylistMarks): ByteArray = ByteArrayOutputStream().also { out ->
            DataOutputStream(out).use { output ->
                output.writeByte(MARKS_VERSION)
                for (keys in listOf(marks.favourites, marks.recent)) { output.writeInt(keys.size); keys.forEach { output.writeText(it) } }
                output.writeInt(marks.progress.size)
                marks.progress.forEach { (key, value) ->
                    output.writeText(key); output.writeLong(value.positionMs); output.writeLong(value.durationMs ?: -1)
                    output.writeBoolean(value.completed); output.writeLong(value.watchedAtMs)
                }
                output.writeInt(marks.hidden.byKind.size)
                marks.hidden.byKind.forEach { (kind, names) -> output.writeText(kind.name); output.writeInt(names.size); names.forEach { output.writeText(it) } }
                output.writeInt(marks.changedAt.size)
                marks.changedAt.forEach { (key, at) -> output.writeText(key); output.writeLong(at) }
                output.writeInt(marks.episodes.size)
                marks.episodes.forEach { (key, ref) ->
                    output.writeText(key); output.writeText(ref.series); output.writeText(ref.providerKey)
                    output.writeOptional(ref.title); output.writeOptionalInt(ref.season); output.writeOptionalInt(ref.episode)
                }
            }
        }.toByteArray()

        internal fun decodeMarks(bytes: ByteArray): PlaylistMarks = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            // Earlier Windows previews: version 1 had no progress, version 2 no hidden categories, version 3 no sync details.
            val version = input.readUnsignedByte().also { require(it in 1..MARKS_VERSION) }
            fun key() = input.readText().also { require(it.matches(PlaylistMarks.KEY)) }
            fun keys() = List(input.readInt().also { require(it in 0..MAX_CATALOGUE_ENTRIES) }) { key() }
            val favourites = keys().toCollection(LinkedHashSet())
            val recent = keys().distinct().take(PlaylistMarks.MAX_RECENT)
            val progress = LinkedHashMap<String, WatchProgress>()
            if (version >= 2) repeat(input.readInt().also { require(it in 0..PlaylistMarks.MAX_PROGRESS) }) {
                val key = key()
                progress[key] = WatchProgress(input.readLong(), input.readLong().takeIf { it >= 0 }, input.readBoolean(), input.readLong())
            }
            val hidden = HashMap<ContentKind, Set<String>>()
            if (version >= 3) repeat(input.readInt().also { require(it in 0..CategoryLocks.TAB_KINDS.size) }) {
                val kind = ContentKind.valueOf(input.readText())
                hidden[kind] = List(input.readInt().also { require(it in 0..MAX_CATALOGUE_ENTRIES) }) { input.readText() }.toSet()
            }
            val changedAt = LinkedHashMap<String, Long>()
            val episodes = LinkedHashMap<String, EpisodeRef>()
            if (version >= 4) {
                repeat(input.readInt().also { require(it in 0..MAX_CATALOGUE_ENTRIES + PlaylistMarks.MAX_REMOVED) }) { changedAt[key()] = input.readLong() }
                repeat(input.readInt().also { require(it in 0..PlaylistMarks.MAX_PROGRESS) }) {
                    val key = key()
                    episodes[key] = EpisodeRef(key(), input.readText(), input.readOptional(), input.readOptionalInt(), input.readOptionalInt())
                }
            }
            require(input.available() == 0)
            PlaylistMarks(favourites, recent, progress, CategoryLocks(hidden), changedAt, episodes)
        }

        // Strings as an int length and UTF-8 bytes (writeUTF stops at 64 KB).
        private fun DataOutputStream.writeText(value: String) { val bytes = value.toByteArray(Charsets.UTF_8); writeInt(bytes.size); write(bytes) }
        private fun DataInputStream.readText(): String {
            val size = readInt().also { require(it in 0..1_048_576) }
            return ByteArray(size).also(::readFully).toString(Charsets.UTF_8)
        }
        private fun DataOutputStream.writeOptional(value: String?) { writeBoolean(value != null); value?.let { writeText(it) } }
        private fun DataInputStream.readOptional(): String? = if (readBoolean()) readText() else null
        private fun DataOutputStream.writeOptionalInt(value: Int?) { writeBoolean(value != null); value?.let(::writeInt) }
        private fun DataInputStream.readOptionalInt(): Int? = if (readBoolean()) readInt() else null
    }
}

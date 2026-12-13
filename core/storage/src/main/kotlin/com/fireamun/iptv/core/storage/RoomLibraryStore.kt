package com.fireamun.iptv.core.storage

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.fireamun.iptv.core.data.*
import com.fireamun.iptv.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class RoomLibraryStore private constructor(private val database: LibraryDatabase, private val protector: EnvelopeProtector) : LibraryPersistence, PlaybackProgressPersistence, GuidePersistence, SyncPersistence {
    private val dao = database.library()
    private val mutex = Mutex()
    private val progressStore = WatchProgressStore(dao)
    private class Envelope(val source: SourceSpec, val key: ByteArray)

    // What changed on this device after a paired device's cursor; memory only (a new connection gets everything).
    private sealed interface Touch
    private data class FavouriteTouch(val sourceId: String, val itemId: Int) : Touch
    private data class ProgressTouch(val sourceId: String, val refDigest: String) : Touch
    private val journalLock = Any()
    private val journal = ArrayDeque<Pair<Long, Touch>>()
    private var journalFloor = 0L
    private val changes = MutableStateFlow(0L)
    override val localChanges: StateFlow<Long> = changes.asStateFlow()

    override suspend fun openSession(): LibrarySession? = guarded {
        mutex.withLock { database.withTransaction {
            val row = dao.source()
            if (row == null) { require(dao.sources().isEmpty()); null } else session(row)
        } }
    }
    private suspend fun session(row: SourceRow): LibrarySession {
        val authenticated = envelope(row)
        return try {
            val count = dao.count(row.sourceId)
            require(count in 1..MAX_CATALOGUE_ENTRIES)
            LibrarySession(authenticated.source, row.sourceId, row.generation, row.savedAt, count)
        } finally { authenticated.key.fill(0) }
    }
    override suspend fun activateSession(sourceId: String): LibrarySession = guarded {
        mutex.withLock { database.withTransaction {
            val row = dao.source(sourceId) ?: error("Missing saved source")
            // Locators authenticate individually when selected, never as bulk startup work.
            session(row).also { dao.active(ActiveRow(sourceId = sourceId)) }
        } }
    }
    private fun conditions(request: BrowseRequest): Pair<String, Array<Any>> {
        val clauses = mutableListOf("e.sourceId = ?")
        val args = mutableListOf<Any>(request.sourceId)
        request.kind?.let {
            if (it == ContentKind.LIVE) clauses += "e.kind IN ('LIVE','UNKNOWN')"
            else { clauses += "e.kind = ?"; args += it.name }
        }
        request.category?.let { clauses += "e.groupLabel = ?"; args += it }
        for ((tabKind, labels) in request.hidden.byKind) if (labels.isNotEmpty()) {
            // Parental locks hide whole categories from every query: browsing, favourites and search.
            val kinds = CategoryLocks.storedKinds(tabKind)
            clauses += "NOT (e.kind IN (${kinds.joinToString(",") { "?" }}) AND COALESCE(e.groupLabel, '') IN (${labels.joinToString(",") { "?" }}))"
            args.addAll(kinds.map { it.name }); args.addAll(labels)
        }
        if (request.favouritesOnly) clauses += "EXISTS(SELECT 1 FROM favourites f WHERE f.sourceId = e.sourceId AND f.itemId = e.id)"
        if (request.query.isNotBlank()) {
            val expression = searchExpression(request.query)
            if (expression == null) clauses += "0" else { clauses += "e.id IN (SELECT rowid FROM entry_search WHERE entry_search MATCH ?)"; args += expression }
        }
        return clauses.joinToString(" AND ") to args.toTypedArray()
    }
    override suspend fun page(request: BrowseRequest, offset: Int, limit: Int): BrowsePage = guarded {
        require(offset >= 0 && limit in 1..120)
        mutex.withLock { database.withTransaction {
            if (dao.source(request.sourceId)?.generation != request.generation) return@withTransaction BrowsePage(emptyList(), 0)
            val (where, args) = conditions(request)
            val count = dao.browseCount(SimpleSQLiteQuery("SELECT COUNT(*) FROM library_entries e WHERE $where", args))
            val rows = dao.browse(SimpleSQLiteQuery("SELECT e.id,e.title,e.groupLabel,e.kind,e.categoryKey,e.year,e.rating,(e.artwork IS NOT NULL) AS hasArtwork,EXISTS(SELECT 1 FROM favourites f WHERE f.sourceId=e.sourceId AND f.itemId=e.id) AS favourite FROM library_entries e WHERE $where ORDER BY e.position LIMIT ? OFFSET ?", (args.toList() + listOf(limit, offset)).toTypedArray()))
            BrowsePage(rows.map { it.channel() }, count)
        } }
    }
    override suspend fun categories(request: BrowseRequest): List<String> = guarded {
        mutex.withLock { database.withTransaction {
            if (dao.source(request.sourceId)?.generation != request.generation) return@withTransaction emptyList()
            // Locked categories stay listed (shown with a lock) so choosing one can ask for the PIN.
            val (where, args) = conditions(request.copy(category = null, query = "", hidden = CategoryLocks()))
            dao.categories(SimpleSQLiteQuery("SELECT DISTINCT e.groupLabel FROM library_entries e WHERE $where AND e.groupLabel IS NOT NULL AND e.groupLabel != '' ORDER BY e.groupLabel COLLATE NOCASE LIMIT 1000", args))
        } }
    }
    private fun BrowseRow.channel() = Channel(id, title, groupLabel, ContentKind.valueOf(kind), categoryKey = categoryKey, year = year, rating = rating, hasArtwork = hasArtwork, favourite = favourite)
    private fun EntryRow.channel(favourite: Boolean = false) = Channel(id, title, groupLabel, ContentKind.valueOf(kind), categoryKey = categoryKey, year = year, rating = rating, hasArtwork = artwork != null, favourite = favourite)
    private fun decrypt(cipher: AesGcm, bytes: ByteArray?, context: String): MediaAddress? {
        val raw = bytes?.let { cipher.open(it, context) }
        return try { raw?.let { MediaAddress.parse(it.toString(Charsets.UTF_8)) ?: error("Invalid protected address") } } finally { raw?.fill(0) }
    }
    override suspend fun item(sourceId: String, generation: String, itemId: Int): PlaylistEntry? = guarded {
        mutex.withLock { database.withTransaction {
            val row = dao.source(sourceId)?.takeIf { it.generation == generation } ?: return@withTransaction null
            val entry = dao.entry(sourceId, itemId) ?: return@withTransaction null
            val authenticated = envelope(row)
            try {
                val address = decrypt(AesGcm { SecretKeySpec(authenticated.key, "AES") }, entry.address, addressContext(row, itemId))
                val channel = entry.channel(dao.isFavourite(sourceId, itemId))
                require((channel.kind == ContentKind.SERIES && entry.seriesId != null) || address != null)
                PlaylistEntry(channel, address, entry.seriesId, entry.providerKey)
            } finally { authenticated.key.fill(0) }
        } }
    }
    override suspend fun artwork(reference: LibraryArtwork): MediaAddress? = guarded {
        mutex.withLock { database.withTransaction {
            val row = dao.source(reference.sourceId)?.takeIf { it.generation == reference.generation } ?: return@withTransaction null
            val entry = dao.entry(reference.sourceId, reference.itemId) ?: return@withTransaction null
            val authenticated = envelope(row)
            try { decrypt(AesGcm { SecretKeySpec(authenticated.key, "AES") }, entry.artwork, artworkContext(row, reference.itemId)) }
            finally { authenticated.key.fill(0) }
        } }
    }
    override suspend fun setFavourite(sourceId: String, generation: String, itemId: Int, favourite: Boolean): Unit = guarded {
        mutex.withLock { database.withTransaction {
            require(dao.source(sourceId)?.generation == generation && dao.entry(sourceId, itemId) != null)
            writeFavourite(sourceId, itemId, favourite, System.currentTimeMillis())
        }; touch(FavouriteTouch(sourceId, itemId)) }
    }
    private suspend fun writeFavourite(sourceId: String, itemId: Int, favourite: Boolean, changedAt: Long) {
        if (favourite) { dao.favourite(FavouriteRow(sourceId, itemId, changedAt)); dao.clearFavouriteRemoval(sourceId, itemId) }
        else { dao.clearFavourite(sourceId, itemId); dao.favouriteRemoval(FavouriteRemovalRow(sourceId, itemId, changedAt)) }
    }

    override suspend fun restore(): SavedLibrary? = guarded {
        mutex.withLock {
            database.withTransaction {
                val row = dao.source()
                if (row == null) { require(dao.sources().isEmpty()); null } else restoreRow(row)
            }
        }
    }

    private suspend fun restoreRow(row: SourceRow): SavedLibrary {
        val envelope = envelope(row)
        return try {
            val rows = dao.entries(row.sourceId)
            require(rows.isNotEmpty() && rows.size <= MAX_CATALOGUE_ENTRIES)
            val cipher = AesGcm { SecretKeySpec(envelope.key, "AES") }
            val favourites = dao.favouriteIds(row.sourceId).toHashSet()
            val entries = rows.map { entry ->
                currentCoroutineContext().ensureActive()
                val raw = entry.address?.let { cipher.open(it, addressContext(row, entry.id)) }
                val address = try { raw?.let { MediaAddress.parse(it.toString(Charsets.UTF_8)) ?: error("Invalid protected address") } } finally { raw?.fill(0) }
                val kind = ContentKind.valueOf(entry.kind)
                require((kind == ContentKind.SERIES && entry.seriesId != null) || address != null)
                PlaylistEntry(entry.channel(entry.id in favourites), address, entry.seriesId, entry.providerKey,
                    decrypt(cipher, entry.artwork, artworkContext(row, entry.id)))
            }
            SavedLibrary(envelope.source, entries, row.savedAt, row.sourceId)
        } finally { envelope.key.fill(0) }
    }

    override suspend fun directory(): SourceDirectory = guarded {
        mutex.withLock {
            database.withTransaction { SourceDirectory(dao.sources().map { summary(it) }, dao.active()) }
        }
    }

    private fun summary(row: SourceRow): SavedSource {
        // An unreadable label must not hide the opaque ID needed for targeted recovery.
        return try {
            var kind = row.kind?.let(SourceKind::valueOf)
            var name: String? = null
            if (row.label != null) {
                val bytes = protector.open(row.label, "label:${row.sourceId}")
                try { name = normalizeSourceName(bytes.toString(Charsets.UTF_8)) ?: error("Invalid protected label") }
                finally { bytes.fill(0) }
            } else if (kind == null) {
                val old = envelope(row)
                try { kind = old.source.kind; name = old.source.name } finally { old.key.fill(0) }
            }
            SavedSource(row.sourceId, name, kind, row.slot)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { SavedSource(row.sourceId, null, null, row.slot) }
    }

    override suspend fun activate(sourceId: String): SavedLibrary = guarded {
        mutex.withLock {
            database.withTransaction {
                val row = dao.source(sourceId) ?: error("Missing saved source")
                // Authenticate the entire target before committing the selected source pointer.
                restoreRow(row).also { dao.active(ActiveRow(sourceId = sourceId)) }
            }
        }
    }

    override suspend fun rename(sourceId: String, name: String): Unit = guarded {
        val normalized = normalizeSourceName(name) ?: throw ImportFailure(ImportError.INVALID_NAME)
        mutex.withLock {
            database.withTransaction {
                val row = dao.source(sourceId) ?: error("Missing saved source")
                val authenticated = envelope(row)
                val kind = authenticated.source.kind.name
                authenticated.key.fill(0)
                dao.source(row.copy(kind = kind, label = sealLabel(normalized, sourceId)))
            }
        }
    }

    override suspend fun remove(sourceId: String): Unit = guarded {
        mutex.withLock {
            val empty = database.withTransaction {
                require(dao.source(sourceId) != null)
                dao.clearSearch(sourceId); dao.clearFavourites(sourceId); dao.clearFavouriteRemovals(sourceId); dao.clearProgress(sourceId); dao.clearEntries(sourceId); dao.clearIdentities(sourceId); dao.clearSource(sourceId)
                dao.clearGuideChannels(sourceId); dao.clearProgrammes(sourceId); dao.clearGuideState(sourceId)
                val remaining = dao.sources()
                if (remaining.isEmpty()) dao.clearActive()
                else {
                    val active = dao.active()
                    if (remaining.none { it.sourceId == active }) dao.active(ActiveRow(sourceId = remaining.first().sourceId))
                }
                remaining.isEmpty()
            }
            // Never destroy another saved source's wrapping key, or a rolled-back snapshot's key.
            if (empty) clearUnusedKey()
        }
    }

    override suspend fun save(source: SourceSpec, entries: List<PlaylistEntry>, refreshing: Boolean, targetSourceId: String?): SavedLibrary {
        val saved = persist(source, entries, refreshing, targetSourceId, retainRemapped = true)
        return SavedLibrary(saved.source, saved.initialEntries, saved.savedAtMillis, saved.sourceId)
    }

    override suspend fun saveSession(source: SourceSpec, entries: List<PlaylistEntry>, refreshing: Boolean, targetSourceId: String?): LibrarySession =
        persist(source, entries, refreshing, targetSourceId, retainRemapped = false)

    private suspend fun persist(source: SourceSpec, entries: List<PlaylistEntry>, refreshing: Boolean, targetSourceId: String?, retainRemapped: Boolean): LibrarySession = guarded {
        mutex.withLock {
            require(entries.isNotEmpty() && entries.size <= MAX_CATALOGUE_ENTRIES)
            val previous = if (refreshing && targetSourceId != null) dao.source(targetSourceId) else dao.source()
            require(previous != null || dao.sources().isEmpty())
            // Retry orphan-key cleanup strictly before a fresh import; no saved source depends on it.
            if (previous == null) protector.clear()
            // Even replacement must fail closed if an existing key/envelope is unreadable.
            val old = previous?.let { envelope(it) }
            val id = if (refreshing) previous?.sourceId ?: error("Missing saved source") else UUID.randomUUID().toString()
            val key = if (refreshing) old!!.key.copyOf() else ByteArray(32).also { SecureRandom().nextBytes(it) }
            try {
                if (refreshing) {
                    val before = old!!.source.encode(); val after = source.encode()
                    try { require(MessageDigest.isEqual(before, after)) } finally { before.fill(0); after.fill(0) }
                }
                val secret = if (refreshing) previous!!.secret else sealEnvelope(source, key, id)
                val slot = if (refreshing) previous!!.slot else (dao.maxSlot().toLong() + 1).also { require(it <= Int.MAX_VALUE) }.toInt()
                val row = SourceRow(slot = slot, sourceId = id,
                    generation = UUID.randomUUID().toString(), secret = secret, savedAt = System.currentTimeMillis(), kind = source.kind.name,
                    label = if (refreshing) previous!!.label ?: old!!.source.name?.let { sealLabel(it, id) } else source.name?.let { sealLabel(it, id) })
                val occurrences = mutableMapOf<String, Int>()
                val aesKey = SecretKeySpec(key, "AES")
                val cipher = AesGcm { aesKey }
                val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
                // Legacy save retains the full remapped output. The paged session path avoids
                // those copies; the parsed input and global occurrence map still remain O(n).
                val remapped = if (retainRemapped) ArrayList<PlaylistEntry>(entries.size) else null
                database.withTransaction {
                    currentCoroutineContext().ensureActive()
                    var nextId = dao.maxId().toLong() + 1
                    dao.clearSearch(id); dao.clearEntries(id)
                    // Reuse one FTS statement across all batches in the same atomic transaction.
                    database.openHelper.writableDatabase.compileStatement("INSERT INTO entry_search(rowid, searchText) VALUES (?, ?)").use { statement ->
                        var start = 0
                        while (start < entries.size) {
                            val end = minOf(start + SAVE_BATCH_SIZE, entries.size)
                            val batch = (start until end).map { index ->
                                currentCoroutineContext().ensureActive()
                                val entry = entries[index]
                                currentCoroutineContext().ensureActive()
                                require((entry.channel.title?.length ?: 0) <= 512 && (entry.channel.group?.length ?: 0) <= 512)
                                val identity = entry.providerKey?.let { "provider:$it" } ?: "locator:${entry.address?.reveal() ?: error("Missing locator")}"
                                val digest = buildString {
                                    for (byte in mac.doFinal(identity.toByteArray(Charsets.UTF_8))) {
                                        val value = byte.toInt() and 255
                                        append("0123456789abcdef"[value ushr 4]); append("0123456789abcdef"[value and 15])
                                    }
                                }
                                // Occurrences are global so duplicates retain their original identity
                                // semantics even when they straddle a batch boundary.
                                val occurrence = occurrences.getOrDefault(digest, 0); occurrences[digest] = occurrence + 1
                                Triple(entry, "$digest:$occurrence", SyncKeys.forItem(source, entry.providerKey, entry.address)?.let { sealSyncKey(key, it) })
                            }
                            val identities = if (refreshing) dao.identities(id, batch.map { it.second }).associateBy { it.identityKey } else emptyMap()
                            val added = ArrayList<IdentityRow>(batch.size)
                            val rows = batch.mapIndexed { offset, (entry, identityKey, syncKey) ->
                                currentCoroutineContext().ensureActive()
                                val stable = identities[identityKey]?.also { kept ->
                                    if (syncKey != null && kept.syncKey != syncKey) dao.setSyncKey(kept.id, syncKey)
                                } ?: run {
                                    require(nextId <= Int.MAX_VALUE)
                                    IdentityRow(nextId++.toInt(), id, identityKey, syncKey).also { added.add(it) }
                                }
                                val channel = entry.channel
                                if (remapped != null) remapped.add(PlaylistEntry(channel.copy(id = stable.id), entry.address, entry.seriesId, entry.providerKey, entry.artwork))
                                val plaintext = entry.address?.reveal()?.toByteArray(Charsets.UTF_8)
                                val encrypted = try { plaintext?.let { cipher.seal(it, addressContext(row, stable.id)) } } finally { plaintext?.fill(0) }
                                val picture = entry.artwork?.reveal()?.toByteArray(Charsets.UTF_8)
                                val artwork = try { picture?.let { cipher.seal(it, artworkContext(row, stable.id)) } } finally { picture?.fill(0) }
                                EntryRow(stable.id, start + offset, channel.title, channel.group, channel.kind.name, entry.seriesId, entry.providerKey, encrypted, id, channel.categoryKey, channel.year, channel.rating, artwork,
                                    guideKey = if (channel.kind == ContentKind.LIVE || channel.kind == ContentKind.UNKNOWN) GuideKeys.forEntry(entry.guideId, channel.title) else null)
                            }
                            dao.insertIdentities(added)
                            dao.insertEntries(rows)
                            rows.forEach { entry ->
                                currentCoroutineContext().ensureActive()
                                statement.bindLong(1, entry.id.toLong())
                                statement.bindString(2, normalizeSearch("${entry.title.orEmpty()} ${entry.groupLabel.orEmpty()}"))
                                statement.executeInsert()
                            }
                            start = end
                        }
                    }
                    dao.source(row)
                    dao.active(ActiveRow(sourceId = id))
                    currentCoroutineContext().ensureActive()
                }
                // Publish the header only after the full transaction commits successfully.
                LibrarySession(source, id, row.generation, row.savedAt, entries.size, remapped ?: emptyList())
            } finally { key.fill(0); old?.key?.fill(0) }
        }
    }

    override suspend fun clear(): Unit = guarded {
        mutex.withLock {
            database.withTransaction {
                dao.clearSearch(); dao.clearFavourites(); dao.clearFavouriteRemovals(); dao.clearProgress(); dao.clearEntries(); dao.clearIdentities(); dao.clearSource(); dao.clearActive()
                dao.clearGuideChannels(); dao.clearProgrammes(); dao.clearGuideState()
            }
            clearUnusedKey()
        }
    }
    fun close() = database.close()

    override suspend fun save(target: ProgressTarget, progress: WatchProgress, snapshot: EpisodeSnapshot?): Unit = guarded {
        mutex.withLock { database.withTransaction {
            val source = dao.source(target.sourceId) ?: error("Missing saved source")
            val root = dao.entry(target.sourceId, target.rootItemId) ?: error("Missing catalogue root")
            val authenticated = envelope(source)
            try { progressStore.save(target, progress, snapshot, root, authenticated.key); progressStore.digest(target, authenticated.key) }
            finally { authenticated.key.fill(0) }
        }.also { touch(ProgressTouch(target.sourceId, it)) } }
    }
    override suspend fun read(target: ProgressTarget): ProgressRecord? = guarded {
        mutex.withLock { database.withTransaction {
            val source = dao.source(target.sourceId) ?: return@withTransaction null
            val root = dao.entry(target.sourceId, target.rootItemId) ?: return@withTransaction null
            val authenticated = envelope(source)
            try { progressStore.read(target, root, authenticated.key) }
            finally { authenticated.key.fill(0) }
        } }
    }
    override suspend fun read(reference: ProgressReference): ProgressRecord? = guarded {
        mutex.withLock { database.withTransaction {
            val source = dao.source(reference.sourceId) ?: return@withTransaction null
            val row = dao.progress(reference.sourceId, reference.refDigest) ?: return@withTransaction null
            val root = dao.entry(reference.sourceId, row.rootItemId) ?: return@withTransaction null
            val authenticated = envelope(source)
            try { progressStore.read(reference, row, root, authenticated.key) }
            finally { authenticated.key.fill(0) }
        } }
    }
    override suspend fun reset(target: ProgressTarget): Unit = guarded {
        mutex.withLock { database.withTransaction {
            val source = dao.source(target.sourceId) ?: error("Missing saved source")
            val authenticated = envelope(source)
            try { dao.clearProgress(target.sourceId, progressStore.digest(target, authenticated.key)) }
            finally { authenticated.key.fill(0) }
        } }
    }
    override suspend fun recent(sourceId: String, kind: ContentKind, limit: Int): List<RecentWatch> = guarded {
        require(limit in 1..20 && kind in setOf(ContentKind.MOVIE, ContentKind.EPISODE))
        mutex.withLock { database.withTransaction {
            val source = dao.source(sourceId) ?: return@withTransaction emptyList()
            val authenticated = envelope(source)
            try { progressStore.recent(sourceId, kind, limit, authenticated.key) }
            finally { authenticated.key.fill(0) }
        } }
    }

    override suspend fun guideState(sourceId: String): GuideState? = guarded {
        mutex.withLock { database.withTransaction {
            if (dao.source(sourceId) == null) return@withTransaction null
            val row = dao.guideState(sourceId) ?: GuideStateRow(sourceId)
            GuideState(sourceId, row.manualLink != null, row.playlistLink != null, row.fetchedAtMs, row.attemptedAtMs, row.programmeCount,
                row.error?.let { name -> ImportError.entries.firstOrNull { it.name == name } })
        } }
    }
    override suspend fun guideLink(sourceId: String): MediaAddress? = guarded {
        mutex.withLock { database.withTransaction {
            val source = dao.source(sourceId) ?: return@withTransaction null
            val row = dao.guideState(sourceId)
            row?.manualLink?.let { return@withTransaction openGuideLink(it, "guide-manual:$sourceId") }
            row?.playlistLink?.let { return@withTransaction openGuideLink(it, "guide-playlist:$sourceId") }
            val authenticated = envelope(source)
            try { authenticated.source.guideAddress() } finally { authenticated.key.fill(0) }
        } }
    }
    override suspend fun setManualGuideLink(sourceId: String, link: MediaAddress?): Unit = guarded {
        mutex.withLock { database.withTransaction {
            require(dao.source(sourceId) != null)
            val row = dao.guideState(sourceId) ?: GuideStateRow(sourceId)
            // A changed link makes the current schedule stale: the next refresh is due at once.
            dao.guideState(row.copy(manualLink = link?.let { sealGuideLink(it, "guide-manual:$sourceId") }, fetchedAtMs = null, attemptedAtMs = null, error = null))
        } }
    }
    override suspend fun setPlaylistGuideLink(sourceId: String, link: MediaAddress?): Unit = guarded {
        mutex.withLock { database.withTransaction {
            require(dao.source(sourceId) != null)
            val row = dao.guideState(sourceId) ?: GuideStateRow(sourceId)
            val old = row.playlistLink?.let { sealed -> runCatching { openGuideLink(sealed, "guide-playlist:$sourceId") }.getOrNull() }
            if (row.playlistLink == null && link == null) return@withTransaction
            if (old != null && link != null && old.reveal() == link.reveal()) return@withTransaction
            // A new playlist link only makes the schedule stale when no manual link overrides it.
            val stale = row.manualLink == null
            dao.guideState(row.copy(playlistLink = link?.let { sealGuideLink(it, "guide-playlist:$sourceId") },
                fetchedAtMs = if (stale) null else row.fetchedAtMs, attemptedAtMs = if (stale) null else row.attemptedAtMs))
        } }
    }
    override suspend fun guideKeys(sourceId: String): Set<String> = guarded {
        mutex.withLock { database.withTransaction { dao.guideKeys(sourceId).toHashSet() } }
    }
    override suspend fun replaceGuide(sourceId: String, guide: ParsedGuide, fetchedAtMs: Long): Unit = guarded {
        mutex.withLock { database.withTransaction {
            require(dao.source(sourceId) != null)
            dao.clearGuideChannels(sourceId); dao.clearProgrammes(sourceId)
            for (batch in guide.aliases.entries.chunked(GUIDE_BATCH_SIZE)) {
                currentCoroutineContext().ensureActive()
                dao.insertGuideChannels(batch.map { GuideChannelRow(sourceId, it.key, it.value) })
            }
            val rows = guide.programmes.entries.asSequence().flatMap { (channel, list) -> list.asSequence().map { GuideProgrammeRow(sourceId, channel, it.startMs, it.endMs, it.title, it.description) } }
            for (batch in rows.chunked(GUIDE_BATCH_SIZE)) { currentCoroutineContext().ensureActive(); dao.insertProgrammes(batch) }
            val row = dao.guideState(sourceId) ?: GuideStateRow(sourceId)
            dao.guideState(row.copy(fetchedAtMs = fetchedAtMs, attemptedAtMs = fetchedAtMs, programmeCount = guide.programmeCount, error = null))
        } }
    }
    override suspend fun guideFailed(sourceId: String, error: ImportError, attemptedAtMs: Long): Unit = guarded {
        mutex.withLock { database.withTransaction {
            if (dao.source(sourceId) == null) return@withTransaction
            // The last good schedule stays; only the attempt and its reason are recorded.
            val row = dao.guideState(sourceId) ?: GuideStateRow(sourceId)
            dao.guideState(row.copy(attemptedAtMs = attemptedAtMs, error = error.name))
        } }
    }
    override suspend fun schedule(sourceId: String, itemId: Int, fromMs: Long, untilMs: Long, limit: Int): List<GuideProgramme> = guarded {
        require(limit in 1..500 && untilMs >= fromMs)
        mutex.withLock { database.withTransaction {
            val key = dao.guideKey(sourceId, itemId) ?: return@withTransaction emptyList()
            val channel = dao.guideChannel(sourceId, key) ?: return@withTransaction emptyList()
            dao.programmes(sourceId, channel, fromMs, untilMs, limit).map { GuideProgramme(it.startMs, it.endMs, it.title, it.description) }
        } }
    }
    override suspend fun nowNext(sourceId: String, itemIds: Collection<Int>, nowMs: Long): Map<Int, GuideNow> = guarded {
        if (itemIds.isEmpty()) return@guarded emptyMap()
        require(itemIds.size <= 500)
        mutex.withLock { database.withTransaction {
            dao.nowNext(sourceId, itemIds.toList(), nowMs, nowMs + 6 * 3_600_000L).groupBy { it.itemId }
                .mapValues { (_, rows) -> GuideNow(rows.take(3).map { GuideSlot(it.title, it.startMs, it.endMs) }) }
        } }
    }
    private fun sealGuideLink(link: MediaAddress, context: String): ByteArray {
        val bytes = link.reveal().toByteArray(Charsets.UTF_8)
        return try { protector.seal(bytes, context) } finally { bytes.fill(0) }
    }
    private fun openGuideLink(sealed: ByteArray, context: String): MediaAddress {
        val bytes = protector.open(sealed, context)
        return try { MediaAddress.parse(bytes.toString(Charsets.UTF_8)) ?: error("Invalid protected guide link") } finally { bytes.fill(0) }
    }

    private fun touch(change: Touch) = synchronized(journalLock) {
        val next = changes.value + 1
        journal.addLast(next to change)
        while (journal.size > MAX_JOURNAL) journalFloor = journal.removeFirst().first
        changes.value = next
    }

    /** The sync key sealed with one playlist's key: matching needs that key, so the stored value reveals nothing. */
    private fun sealSyncKey(key: ByteArray, syncKey: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
        val bytes = "sync\u0000$syncKey".toByteArray(Charsets.UTF_8)
        val sealed = mac.doFinal(bytes)
        return try { hex(sealed) } finally { sealed.fill(0); bytes.fill(0) }
    }
    private fun hex(bytes: ByteArray) = buildString(bytes.size * 2) {
        for (byte in bytes) { val value = byte.toInt() and 255; append("0123456789abcdef"[value ushr 4]); append("0123456789abcdef"[value and 15]) }
    }
    /** The portable key of one stored item; opens its link only when it has no server item number. */
    private fun portableKey(row: SourceRow, envelope: Envelope, entry: EntryRow): String? {
        val address = if (entry.providerKey != null && envelope.source.xtream != null) null
            else decrypt(AesGcm { SecretKeySpec(envelope.key, "AES") }, entry.address, addressContext(row, entry.id))
        return SyncKeys.forItem(envelope.source, entry.providerKey, address)
    }

    override suspend fun syncChanges(after: Long, share: (SyncItemInfo) -> Boolean): SyncChanges = guarded {
        mutex.withLock { database.withTransaction {
            val (cursor, touched) = synchronized(journalLock) {
                val now = changes.value
                if (after <= 0 || after < journalFloor || after > now) now to null
                else now to journal.filter { it.first > after }.map { it.second }.distinct()
            }
            val favouriteRows = if (touched == null) dao.syncFavourites(MAX_SYNC_FAVOURITES)
                else touched.filterIsInstance<FavouriteTouch>().flatMap { dao.syncFavourite(it.sourceId, it.itemId) }
            val progressRows = if (touched == null) dao.syncProgress(MAX_SYNC_PROGRESS)
                else touched.filterIsInstance<ProgressTouch>().groupBy { it.sourceId }.flatMap { (sourceId, list) -> dao.progressRows(sourceId, list.map { it.refDigest }) }
            val opened = HashMap<String, Pair<SourceRow, Envelope>?>()
            suspend fun open(sourceId: String) = if (sourceId in opened) opened[sourceId] else dao.source(sourceId)?.let { it to envelope(it) }.also { opened[sourceId] = it }
            try {
                val favourites = favouriteRows.mapNotNull { row ->
                    currentCoroutineContext().ensureActive()
                    val (source, envelope) = open(row.sourceId) ?: return@mapNotNull null
                    val entry = dao.entry(row.sourceId, row.itemId) ?: return@mapNotNull null
                    if (!share(SyncItemInfo(row.sourceId, ContentKind.valueOf(entry.kind), entry.groupLabel))) return@mapNotNull null
                    portableKey(source, envelope, entry)?.let { FavouriteSync(it, row.favourite, row.changedAt) }
                }.groupBy { it.key }.values.map { same -> same.maxBy { it.changedAtMs } }
                val progress = progressRows.mapNotNull { row ->
                    currentCoroutineContext().ensureActive()
                    val (source, envelope) = open(row.sourceId) ?: return@mapNotNull null
                    val root = dao.entry(row.sourceId, row.rootItemId) ?: return@mapNotNull null
                    if (!share(SyncItemInfo(row.sourceId, ContentKind.valueOf(root.kind), root.groupLabel))) return@mapNotNull null
                    val key = portableKey(source, envelope, root) ?: return@mapNotNull null
                    val record = progressStore.read(ProgressReference(row.sourceId, row.refDigest), row, root, envelope.key) ?: return@mapNotNull null
                    val episode = record.snapshot?.let { EpisodeSync(it.providerKey, it.title, it.season, it.episode) }
                    ProgressSync(key, episode, record.progress)
                }.groupBy { it.key to it.episode?.providerKey }.values.map { same -> same.maxBy { it.progress.watchedAtMs } }
                SyncChanges(SyncSnapshot(favourites, progress), cursor)
            } finally { opened.values.forEach { it?.second?.key?.fill(0) } }
        } }
    }

    override suspend fun applySync(snapshot: SyncSnapshot): SyncApplied = guarded {
        require(snapshot.favourites.size + snapshot.progress.size <= MAX_SYNC_APPLY)
        if (snapshot.isEmpty) return@guarded SyncApplied(false)
        val touched = ArrayList<Touch>()
        val needs = ArrayList<EpisodeNeed>()
        mutex.withLock {
            database.withTransaction {
                for (source in dao.sources()) {
                    currentCoroutineContext().ensureActive()
                    val envelope = envelope(source)
                    try {
                        backfillSyncKeys(source, envelope)
                        val sealed = (snapshot.favourites.map { it.key } + snapshot.progress.map { it.key }).distinct().associateBy { sealSyncKey(envelope.key, it) }
                        val matches = sealed.keys.chunked(500).flatMap { dao.syncMatches(source.sourceId, it) }.groupBy({ sealed.getValue(it.syncKey) }, { it.id })
                        if (matches.isEmpty()) continue
                        for (change in snapshot.favourites) for (itemId in matches[change.key].orEmpty()) {
                            val local = maxOf(dao.favouriteChangedAt(source.sourceId, itemId) ?: -1, dao.favouriteRemovedAt(source.sourceId, itemId) ?: -1)
                            if (change.changedAtMs <= local) continue
                            val current = dao.isFavourite(source.sourceId, itemId)
                            writeFavourite(source.sourceId, itemId, change.favourite, change.changedAtMs)
                            if (current != change.favourite) touched += FavouriteTouch(source.sourceId, itemId)
                        }
                        for (change in snapshot.progress) for (rootId in matches[change.key].orEmpty()) {
                            val root = dao.entry(source.sourceId, rootId) ?: continue
                            val rootKind = ContentKind.valueOf(root.kind)
                            val episode = change.episode
                            val target = when {
                                episode != null && rootKind == ContentKind.SERIES -> ProgressTarget(source.sourceId, rootId, ContentKind.EPISODE, episode.providerKey)
                                episode == null && (rootKind == ContentKind.MOVIE || rootKind == ContentKind.EPISODE) -> ProgressTarget(source.sourceId, rootId, rootKind)
                                else -> continue
                            }
                            val existing = progressStore.read(target, root, envelope.key)
                            if (existing != null && existing.progress.watchedAtMs >= change.progress.watchedAtMs) continue
                            val episodeSnapshot = if (episode == null) null
                                else existing?.snapshot?.let { EpisodeSnapshot(it.providerKey, episode.title ?: it.title, episode.season ?: it.season, episode.episode ?: it.episode, it.address) }
                            if (episode != null && episodeSnapshot == null) {
                                // This device never opened that episode, so it has no link for it yet: the caller looks it up.
                                val connection = envelope.source.xtream
                                val seriesId = root.seriesId
                                if (connection != null && seriesId != null) needs += EpisodeNeed(source.sourceId, rootId, seriesId, connection, change)
                                continue
                            }
                            progressStore.save(target, change.progress, episodeSnapshot, root, envelope.key)
                            touched += ProgressTouch(source.sourceId, progressStore.digest(target, envelope.key))
                        }
                    } finally { envelope.key.fill(0) }
                }
            }
            touched.distinct().forEach(::touch)
        }
        SyncApplied(touched.isNotEmpty(), needs, touched.any { it is FavouriteTouch })
    }

    override suspend fun applyEpisode(need: EpisodeNeed, snapshot: EpisodeSnapshot): Boolean = guarded {
        val episode = need.change.episode ?: return@guarded false
        require(snapshot.providerKey == episode.providerKey)
        mutex.withLock {
            val digest = database.withTransaction {
                val source = dao.source(need.sourceId) ?: return@withTransaction null
                val root = dao.entry(need.sourceId, need.rootItemId)?.takeIf { it.kind == ContentKind.SERIES.name } ?: return@withTransaction null
                val envelope = envelope(source)
                try {
                    val target = ProgressTarget(need.sourceId, need.rootItemId, ContentKind.EPISODE, episode.providerKey)
                    val existing = progressStore.read(target, root, envelope.key)
                    if (existing != null && existing.progress.watchedAtMs >= need.change.progress.watchedAtMs) return@withTransaction null
                    progressStore.save(target, need.change.progress, snapshot, root, envelope.key)
                    progressStore.digest(target, envelope.key)
                } finally { envelope.key.fill(0) }
            }
            digest?.let { touch(ProgressTouch(need.sourceId, it)) }
            digest != null
        }
    }

    /** Gives items saved before sync existed their sealed sync key; once per playlist, in batches. */
    private suspend fun backfillSyncKeys(source: SourceRow, envelope: Envelope) {
        while (true) {
            val rows = dao.syncBackfill(source.sourceId, BACKFILL_BATCH)
            if (rows.isEmpty()) return
            for (row in rows) {
                currentCoroutineContext().ensureActive()
                val address = if (row.providerKey != null && envelope.source.xtream != null) null
                    else decrypt(AesGcm { SecretKeySpec(envelope.key, "AES") }, row.address, addressContext(source, row.id))
                // An item that cannot be matched still gets a value, so it is not visited again.
                val portable = SyncKeys.forItem(envelope.source, row.providerKey, address) ?: "none:${row.id}"
                dao.setSyncKey(row.id, sealSyncKey(envelope.key, portable))
            }
        }
    }

    private fun clearUnusedKey() {
        // The DB deletion is committed. Platform cleanup failure must not revive removed data in UI.
        try { protector.clear() }
        catch (_: GeneralSecurityException) { }
        catch (_: java.security.ProviderException) { }
        catch (_: IOException) { }
        catch (_: SecurityException) { }
    }

    private fun sealEnvelope(source: SourceSpec, key: ByteArray, id: String): ByteArray {
        val sourceBytes = source.encode()
        val bytes = ByteArrayOutputStream().also { DataOutputStream(it).use { out -> out.write(key); out.write(sourceBytes) } }.toByteArray()
        return try { protector.seal(bytes, "source:$id") } finally { sourceBytes.fill(0); bytes.fill(0) }
    }
    private fun sealLabel(name: String, id: String): ByteArray {
        val bytes = name.toByteArray(Charsets.UTF_8)
        return try { protector.seal(bytes, "label:$id") } finally { bytes.fill(0) }
    }
    private fun envelope(row: SourceRow): Envelope {
        val bytes = protector.open(row.secret, "source:${row.sourceId}")
        return try {
            require(bytes.size in 33..16_416)
            val sourceBytes = bytes.copyOfRange(32, bytes.size)
            try { Envelope(SourceSpec.decode(sourceBytes), bytes.copyOfRange(0, 32)) } finally { sourceBytes.fill(0) }
        } finally { bytes.fill(0) }
    }
    private fun addressContext(row: SourceRow, id: Int) = "entry:${row.sourceId}:${row.generation}:$id"
    private fun artworkContext(row: SourceRow, id: Int) = "artwork:${row.sourceId}:${row.generation}:$id"
    private suspend fun <T> guarded(action: suspend () -> T): T = withContext(Dispatchers.IO) {
        try { action() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: ImportFailure) { throw failure }
        catch (_: GeneralSecurityException) { throw ImportFailure(ImportError.STORAGE) }
        catch (_: java.security.ProviderException) { throw ImportFailure(ImportError.STORAGE) }
        catch (_: IOException) { throw ImportFailure(ImportError.STORAGE) }
        catch (_: android.database.SQLException) { throw ImportFailure(ImportError.STORAGE) }
        catch (_: SecurityException) { throw ImportFailure(ImportError.STORAGE) }
        catch (_: IllegalStateException) { throw ImportFailure(ImportError.STORAGE) }
        catch (_: IllegalArgumentException) { throw ImportFailure(ImportError.STORAGE) }
    }
    companion object {
        private const val SAVE_BATCH_SIZE = 250
        private const val MAX_JOURNAL = 2_000
        private const val MAX_SYNC_FAVOURITES = 2_000
        private const val MAX_SYNC_PROGRESS = 300
        private const val MAX_SYNC_APPLY = 2_500
        private const val BACKFILL_BATCH = 500
        private const val GUIDE_BATCH_SIZE = 500
        fun open(context: Context, name: String = "library.db", protector: EnvelopeProtector = KeystoreEnvelope()) =
            RoomLibraryStore(Room.databaseBuilder(context.applicationContext, LibraryDatabase::class.java, name).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8).build(), protector)
    }
}

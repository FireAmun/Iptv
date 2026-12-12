package com.fireamun.iptv.core.storage

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Preserve v1 source UUID/generation/envelope and item IDs; no ciphertext transformation. */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE source_state ADD COLUMN kind TEXT")
        db.execSQL("ALTER TABLE source_state ADD COLUMN label BLOB")
        db.execSQL("ALTER TABLE library_entries ADD COLUMN sourceId TEXT NOT NULL DEFAULT ''")
        db.execSQL("UPDATE library_entries SET sourceId = (SELECT sourceId FROM source_state WHERE slot = 1)")
        db.execSQL("CREATE TABLE IF NOT EXISTS active_library (slot INTEGER NOT NULL, sourceId TEXT NOT NULL, PRIMARY KEY(slot))")
        db.execSQL("INSERT INTO active_library (slot, sourceId) SELECT 1, sourceId FROM source_state WHERE slot = 1")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_source_state_sourceId ON source_state(sourceId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_library_entries_sourceId_position ON library_entries(sourceId, position)")
    }
}

/** Add metadata/indexes only. Existing locator ciphertext and encryption contexts stay intact. */
internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE library_entries ADD COLUMN categoryKey TEXT")
        db.execSQL("ALTER TABLE library_entries ADD COLUMN year INTEGER")
        db.execSQL("ALTER TABLE library_entries ADD COLUMN rating REAL")
        db.execSQL("ALTER TABLE library_entries ADD COLUMN artwork BLOB")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_library_entries_sourceId_kind_position ON library_entries(sourceId, kind, position)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_library_entries_sourceId_groupLabel_position ON library_entries(sourceId, groupLabel, position)")
        db.execSQL("CREATE TABLE IF NOT EXISTS favourites (sourceId TEXT NOT NULL, itemId INTEGER NOT NULL, PRIMARY KEY(sourceId,itemId))")
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS entry_search USING FTS4(searchText TEXT NOT NULL, tokenize=unicode61)")
        // SQL backfill needs no source unwrap or playback decryption. Match normalizeSearch's Arabic map.
        // Limit nested expressions for older SQLite parser stacks; apply batches of replaces in SQL updates.
        db.execSQL("INSERT INTO entry_search(rowid,searchText) SELECT id, lower(coalesce(title,'') || ' ' || coalesce(groupLabel,'')) FROM library_entries")
        for (ch in listOf('\u0640', *('\u064b'..'\u065f').toList().toTypedArray(), '\u0670', *('\u06d6'..'\u06ed').toList().toTypedArray())) {
            db.execSQL("UPDATE entry_search SET searchText = replace(searchText,?, '') WHERE searchText LIKE ?", arrayOf(ch.toString(), "%$ch%"))
        }
        for (ch in "\u0622\u0623\u0625\u0671") db.execSQL("UPDATE entry_search SET searchText = replace(searchText,?, '\u0627') WHERE searchText LIKE ?", arrayOf(ch.toString(), "%$ch%"))
    }
}

/** Add protected progress without changing existing source, identity, or catalogue bytes. */
internal val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS watch_progress (sourceId TEXT NOT NULL, refDigest TEXT NOT NULL, rootItemId INTEGER NOT NULL, kind TEXT NOT NULL, positionMs INTEGER NOT NULL, durationMs INTEGER, completed INTEGER NOT NULL, watchedAtMs INTEGER NOT NULL, snapshot BLOB, PRIMARY KEY(sourceId, refDigest))")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_watch_progress_sourceId_kind_completed_watchedAtMs ON watch_progress(sourceId, kind, completed, watchedAtMs)")
    }
}

/** Add the programme guide. Existing rows get no guide key until their playlist is next refreshed. */
internal val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE library_entries ADD COLUMN guideKey TEXT")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_library_entries_sourceId_guideKey ON library_entries(sourceId, guideKey)")
        db.execSQL("CREATE TABLE IF NOT EXISTS guide_state (sourceId TEXT NOT NULL, manualLink BLOB, playlistLink BLOB, fetchedAtMs INTEGER, attemptedAtMs INTEGER, programmeCount INTEGER NOT NULL, error TEXT, PRIMARY KEY(sourceId))")
        db.execSQL("CREATE TABLE IF NOT EXISTS guide_channels (sourceId TEXT NOT NULL, alias TEXT NOT NULL, channelId TEXT NOT NULL, PRIMARY KEY(sourceId, alias))")
        db.execSQL("CREATE TABLE IF NOT EXISTS guide_programmes (sourceId TEXT NOT NULL, channelId TEXT NOT NULL, startMs INTEGER NOT NULL, endMs INTEGER NOT NULL, title TEXT NOT NULL, description TEXT, PRIMARY KEY(sourceId, channelId, startMs))")
    }
}

/**
 * Add phone/TV sync: a sealed sync key per item identity (filled in on first use or the next refresh), when each
 * favourite changed, and remembered removals. Existing favourites count as changed long ago.
 */
internal val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE item_identities ADD COLUMN syncKey TEXT")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_item_identities_sourceId_syncKey ON item_identities(sourceId, syncKey)")
        db.execSQL("ALTER TABLE favourites ADD COLUMN changedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS favourite_removals (sourceId TEXT NOT NULL, itemId INTEGER NOT NULL, changedAt INTEGER NOT NULL, PRIMARY KEY(sourceId, itemId))")
    }
}

/**
 * Items with no server item number work out their sync key again on first use: a server account's playlist link now
 * gets the same keys as the account added by login (SyncKeys.forItem), so a phone and a TV that added it differently
 * still share favourites and positions. Nothing else changes.
 */
internal val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""UPDATE item_identities SET syncKey = NULL WHERE EXISTS (SELECT 1 FROM library_entries e
            WHERE e.sourceId = item_identities.sourceId AND e.id = item_identities.id AND e.providerKey IS NULL)""")
    }
}

/**
 * Every item works out its sync key again on first use: a server account's items are now named by the account's user
 * name and item number without the server's address (SyncKeys.forItem), so the same account still matches when a
 * login and a playlist link name its server differently. Nothing else changes.
 */
internal val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE item_identities SET syncKey = NULL")
    }
}

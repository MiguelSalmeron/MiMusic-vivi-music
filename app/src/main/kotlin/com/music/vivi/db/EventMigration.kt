package com.music.vivi.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.music.vivi.mimusic.MimusicTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

internal val MIGRATION_40_41 = object : Migration(40, 41) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val zone = ZoneId.systemDefault()
        db.execSQL(
            """CREATE TABLE event41 (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                songId TEXT NOT NULL, timestamp INTEGER NOT NULL, playTime INTEGER NOT NULL,
                playlistKey TEXT, event_uuid TEXT NOT NULL, synced_user_id TEXT, owner_user_id TEXT,
                listened_at_utc_ms INTEGER NOT NULL, origin_device_id TEXT,
                origin_device_label TEXT NOT NULL, is_legacy INTEGER NOT NULL, sync_rejected_reason TEXT,
                FOREIGN KEY(songId) REFERENCES song(id) ON DELETE CASCADE
            )"""
        )
        db.query("SELECT id, songId, timestamp, playTime FROM event ORDER BY id").use { rows ->
            while (rows.moveToNext()) {
                val id = rows.getLong(0)
                val wallMs = rows.getLong(2)
                val uuid = MimusicTime.legacyUuid(id, rows.getString(1), wallMs, rows.getLong(3))
                val local = LocalDateTime.ofInstant(Instant.ofEpochMilli(wallMs), ZoneOffset.UTC)
                db.execSQL(
                    """INSERT INTO event41 (id,songId,timestamp,playTime,playlistKey,event_uuid,
                        listened_at_utc_ms,origin_device_label,is_legacy)
                        SELECT id,songId,timestamp,playTime,playlistKey,?,?,'phone',1 FROM event WHERE id=?""",
                    arrayOf<Any>(uuid, MimusicTime.roomWallClockToUtcMillis(local, zone), id),
                )
            }
        }
        db.execSQL("INSERT INTO sqlite_sequence(name,seq) SELECT 'event41',0 WHERE NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name='event41')")
        db.execSQL("UPDATE sqlite_sequence SET seq=max(seq,coalesce((SELECT seq FROM sqlite_sequence WHERE name='event'),0)) WHERE name='event41'")
        db.execSQL("DROP TABLE event")
        db.execSQL("ALTER TABLE event41 RENAME TO event")
        db.execSQL("CREATE UNIQUE INDEX index_event_event_uuid ON event(event_uuid)")
        for (columns in listOf(
            "songId", "timestamp", "songId,timestamp", "playlistKey,timestamp",
            "owner_user_id,synced_user_id,id", "owner_user_id,listened_at_utc_ms",
        )) {
            db.execSQL("CREATE INDEX index_event_${columns.replace(',', '_')} ON event($columns)")
        }
        db.query("PRAGMA foreign_key_check(event)").use { check(!it.moveToNext()) }
    }
}

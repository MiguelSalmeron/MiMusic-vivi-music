/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.music.vivi.mimusic.MimusicTime
import java.time.LocalDateTime
import java.util.UUID

@Immutable
@Entity(
    tableName = "event",
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["songId"]),
        Index(value = ["timestamp"]),
        Index(value = ["songId", "timestamp"]),
        Index(value = ["playlistKey", "timestamp"]),
        Index(value = ["event_uuid"], unique = true),
        Index(value = ["owner_user_id", "synced_user_id", "id"]),
        Index(value = ["owner_user_id", "listened_at_utc_ms"]),
    ],
)
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val timestamp: LocalDateTime,
    val playTime: Long,
    val playlistKey: String? = null,
    @ColumnInfo(name = "event_uuid") val eventUuid: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "synced_user_id") val syncedUserId: String? = null,
    @ColumnInfo(name = "owner_user_id") val ownerUserId: String? = null,
    @ColumnInfo(name = "listened_at_utc_ms") val listenedAtUtcMs: Long = MimusicTime.roomWallClockToUtcMillis(timestamp),
    @ColumnInfo(name = "origin_device_id") val originDeviceId: String? = null,
    @ColumnInfo(name = "origin_device_label") val originDeviceLabel: String = "phone",
    @ColumnInfo(name = "is_legacy") val isLegacy: Boolean = false,
    @ColumnInfo(name = "sync_rejected_reason") val syncRejectedReason: String? = null,
)

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDateTime

@Immutable
@Entity(tableName = "playlist_origin")
data class PlaylistOriginEntity(
    @PrimaryKey val key: String,
    val localId: String? = null,
    val browseId: String? = null,
    val name: String,
    val thumbnailUrl: String? = null,
    val lastSeenAt: LocalDateTime = LocalDateTime.now(),
)

data class PlaylistPlayStat(
    val playlistKey: String,
    val playTimeMs: Long,
    val playCount: Int,
)

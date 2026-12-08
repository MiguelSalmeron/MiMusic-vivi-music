package com.music.vivi.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDateTime

@Entity(tableName = "download_health")
data class DownloadHealthEntity(
    @PrimaryKey val songId: String,
    val status: String,
    val reason: String = "NONE",
    val generation: String? = null,
    val checkedAt: LocalDateTime = LocalDateTime.now(),
    val attemptCount: Int = 0,
    val nextCheckAt: LocalDateTime? = null,
)

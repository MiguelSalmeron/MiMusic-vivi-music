/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDateTime

/**
 * Fully local measurement of a Recap period. No telemetry leaves the device.
 */
@Entity(tableName = "recap_record")
data class RecapRecordEntity(
    @PrimaryKey val periodKey: String,
    val openedAt: LocalDateTime? = null,
    val completedAt: LocalDateTime? = null,
    /** Reading marks of the period while it was still running; never a closed read. */
    val previewOpenedAt: LocalDateTime? = null,
    val previewCompletedAt: LocalDateTime? = null,
    val lastPageIndex: Int = 0,
    val lastPageUpdatedAt: LocalDateTime? = null,
    val playlistId: String? = null,
    val notifiedAt: LocalDateTime? = null,
)

data class PlayTimeByDay(
    val day: String,
    val playTime: Long,
)

data class PlayTimeByHour(
    val hour: Int,
    val playTime: Long,
)

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.db

/** Lightweight aggregate for one [fromTimeStamp, toTimeStamp) window. */
data class PeriodStats(
    val totalPlayTime: Long,
    val uniqueSongs: Int,
    val totalPlays: Int,
)

data class SongPlayTime(
    val songId: String,
    val totalPlayTime: Long,
)

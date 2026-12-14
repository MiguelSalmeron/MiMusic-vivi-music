package com.music.vivi.ui.screens.wrapped

import com.music.vivi.db.entities.SongEntity

/**
 * Builds minimal [SongEntity] rows for recap playlist membership when cloud tops name
 * songs missing from Room. Callers must insert with [androidx.room.OnConflictStrategy.IGNORE]
 * (never REPLACE) so an existing song's liked/inLibrary fields stay untouched.
 */
internal fun stubSongsForMissingIds(
    existingIds: Set<String>,
    songs: List<RecapSong>,
): List<SongEntity> =
    songs
        .filter { it.id.isNotBlank() && it.id !in existingIds }
        .distinctBy { it.id }
        .map { song ->
            SongEntity(
                id = song.id,
                title = song.title,
                thumbnailUrl = song.thumbnailUrl.takeIf { it.isNotBlank() },
                inLibrary = null,
                liked = false,
                isVideo = song.isVideo,
            )
        }

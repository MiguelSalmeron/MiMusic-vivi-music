/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import com.music.vivi.db.entities.Album
import com.music.vivi.db.entities.Artist
import com.music.vivi.db.entities.SongWithStats

data class BelowThreshold(
    val missingMinutes: Long,
    val missingSongs: Int,
)

data class TopPlaylist(
    val key: String,
    val name: String,
    val playTimeMs: Long,
    val playCount: Int,
    val thumbnailUrl: String? = null,
    val isAvailable: Boolean = true,
    val localId: String? = null,
    val browseId: String? = null,
    val isEstimated: Boolean = false,
    val matchedSongsCount: Int = 0,
)

sealed class PlaylistCreationState {
    object Idle : PlaylistCreationState()
    object Creating : PlaylistCreationState()
    object Success : PlaylistCreationState()
    object Error : PlaylistCreationState()
}

data class WrappedState(
    val period: RecapPeriod? = null,
    val totalMinutes: Long = 0,
    val totalPlayTimeMs: Long = 0,
    val topSongs: List<SongWithStats> = emptyList(),
    val topArtists: List<Artist> = emptyList(),
    val top5Albums: List<Album> = emptyList(),
    val topAlbum: Album? = null,
    val uniqueSongCount: Int = 0,
    val uniqueArtistCount: Int = 0,
    val totalAlbums: Int = 0,
    val isDataReady: Boolean = false,
    val slides: List<RecapSlideType> = emptyList(),
    val trackMap: Map<RecapSlideType, String?> = emptyMap(),
    val comparison: RecapComparison? = null,
    val listenerProfile: ListenerProfile? = null,
    val surpriseFact: SurpriseFact? = null,
    val topPlaylist: TopPlaylist? = null,
    val hasPlaylist: Boolean = false,
    val playlistCreationState: PlaylistCreationState = PlaylistCreationState.Idle,
    val belowThreshold: BelowThreshold? = null,
)

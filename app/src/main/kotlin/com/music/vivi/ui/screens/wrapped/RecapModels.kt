/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import androidx.compose.runtime.Immutable

@Immutable
data class RecapSong(
    val id: String,
    val title: String,
    val artistName: String?,
    val thumbnailUrl: String,
    val songCountListened: Int,
    val timeListened: Long?,
    val isVideo: Boolean = false,
)

@Immutable
data class RecapArtist(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val timeListened: Long?,
)

@Immutable
data class RecapAlbum(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val timeListened: Long?,
    /** Optional, comma separated artist names shown on the share poster. */
    val artistNames: String? = null,
)

@Immutable
@kotlinx.serialization.Serializable
data class RecapSummary(
    val totalPlayTimeMs: Long,
    val plays: Int,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val uniqueAlbums: Int,
    val daily: List<Pair<String, Long>> = emptyList(),
    val hourly: List<Pair<Int, Long>> = emptyList(),
    val byDevice: List<Pair<String, Long>> = emptyList(),
)

@Immutable
@kotlinx.serialization.Serializable
data class RecapBounds(
    val firstAtMs: Long?,
    val lastAtMs: Long?,
    val plays: Int,
)

enum class RecapTopKind { SONG, ARTIST, ALBUM, PLAYLIST }

@Immutable
@kotlinx.serialization.Serializable
data class RecapTopItem(
    val key: String,
    val title: String?,
    val subtitle: String?,
    val thumbnailUrl: String?,
    val playMs: Long,
    val plays: Int,
    val devices: Map<String, Long> = emptyMap(),
)

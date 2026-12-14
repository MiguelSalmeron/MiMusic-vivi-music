/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.RecapAlbum
import com.music.vivi.ui.utils.resize

@Composable
fun WrappedTotalAlbumsScreen(uniqueAlbumCount: Int, isVisible: Boolean) {
    StoryMetricPage(
        heading = stringResource(R.string.wrapped_total_albums_title),
        value = uniqueAlbumCount.toString(),
        unit = stringResource(R.string.wrapped_total_albums_subtitle),
        isVisible = isVisible,
    )
}

@Composable
fun WrappedTopAlbumScreen(topAlbum: RecapAlbum?, isVisible: Boolean) {
    val minutes = (topAlbum?.timeListened ?: 0L) / 60_000
    StoryCoverPage(
        heading = stringResource(R.string.wrapped_top_album_title),
        title = topAlbum?.title ?: stringResource(R.string.wrapped_no_data),
        artwork = topAlbum?.thumbnailUrl?.resize(512, 512),
        fallbackIcon = R.drawable.music_note,
        isVisible = isVisible,
        detail = if (minutes > 0) stringResource(R.string.wrapped_album_listening_time, minutes) else null,
    )
}

@Composable
fun WrappedTop5AlbumsScreen(topAlbums: List<RecapAlbum>, isVisible: Boolean) {
    StoryRankingPage(
        heading = stringResource(R.string.wrapped_top_5_albums_title),
        items = topAlbums.take(5).map { album ->
            val minutes = (album.timeListened ?: 0L) / 60_000
            val detail = if (minutes > 0) {
                stringResource(R.string.wrapped_album_listening_time_minutes, minutes)
            } else {
                null
            }
            StoryRankItem(album.title, detail, album.thumbnailUrl?.resize(128, 128))
        },
        fallbackIcon = R.drawable.music_note,
        isVisible = isVisible,
    )
}

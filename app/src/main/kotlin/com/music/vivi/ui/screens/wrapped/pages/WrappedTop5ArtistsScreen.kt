/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.RecapArtist

@Composable
fun WrappedTop5ArtistsScreen(topArtists: List<RecapArtist>, isVisible: Boolean) {
    StoryRankingPage(
        heading = stringResource(R.string.wrapped_top_5_artists_title),
        items = topArtists.take(5).map { artist ->
            val minutes = (artist.timeListened ?: 0) / 60_000
            val detail = if (minutes > 0) stringResource(R.string.wrapped_artist_listening_time, minutes) else null
            StoryRankItem(artist.title, detail, artist.thumbnailUrl)
        },
        fallbackIcon = R.drawable.artist,
        isVisible = isVisible,
        coverShape = CircleShape,
    )
}

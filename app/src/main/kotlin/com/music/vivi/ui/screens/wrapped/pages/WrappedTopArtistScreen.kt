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
fun WrappedTopArtistScreen(topArtist: RecapArtist?, isVisible: Boolean) {
    val minutes = (topArtist?.timeListened ?: 0) / 60_000
    StoryCoverPage(
        heading = stringResource(R.string.wrapped_top_artist_title),
        title = topArtist?.title ?: stringResource(R.string.wrapped_no_data),
        artwork = topArtist?.thumbnailUrl,
        fallbackIcon = R.drawable.artist,
        isVisible = isVisible,
        detail = if (minutes > 0) stringResource(R.string.wrapped_top_artist_listening_time, minutes) else null,
        coverShape = CircleShape,
    )
}

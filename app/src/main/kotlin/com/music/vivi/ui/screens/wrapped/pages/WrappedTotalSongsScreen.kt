/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.music.vivi.R

@Composable
fun WrappedTotalSongsScreen(uniqueSongCount: Int, isVisible: Boolean) {
    StoryMetricPage(
        heading = stringResource(R.string.wrapped_total_songs_title),
        value = uniqueSongCount.toString(),
        unit = stringResource(R.string.wrapped_total_songs_subtitle),
        isVisible = isVisible,
    )
}

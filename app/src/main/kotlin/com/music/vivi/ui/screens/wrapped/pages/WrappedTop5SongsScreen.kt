/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.music.vivi.R
import com.music.vivi.db.entities.SongWithStats

@Composable
fun WrappedTop5SongsScreen(topSongs: List<SongWithStats>, isVisible: Boolean) {
    StoryRankingPage(
        heading = stringResource(R.string.wrapped_top_5_songs_title),
        items = topSongs.take(5).map { StoryRankItem(it.title, it.artistName, it.thumbnailUrl) },
        fallbackIcon = R.drawable.music_note,
        isVisible = isVisible,
    )
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.music.vivi.R
import com.music.vivi.db.entities.SongWithStats

@Composable
fun WrappedTopSongScreen(topSong: SongWithStats?, isVisible: Boolean) {
    val minutes = (topSong?.timeListened ?: 0L) / 60_000
    val plays = topSong?.songCountListened ?: 0
    val detail = when {
        minutes > 0 -> stringResource(R.string.wrapped_top_song_listening_time, minutes)
        plays > 0 -> pluralStringResource(R.plurals.n_time, plays, plays)
        else -> null
    }
    StoryCoverPage(
        heading = stringResource(R.string.wrapped_top_song_title),
        title = topSong?.title ?: stringResource(R.string.wrapped_no_data),
        artwork = topSong?.thumbnailUrl,
        fallbackIcon = R.drawable.music_note,
        isVisible = isVisible,
        subtitle = topSong?.artistName,
        detail = detail,
    )
}

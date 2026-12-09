/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.TopPlaylist
import com.music.vivi.utils.makeTimeString

@Composable
fun TopPlaylistPage(topPlaylist: TopPlaylist?, isVisible: Boolean) {
    val playlist = topPlaylist ?: return
    val time = makeTimeString(playlist.playTimeMs)
    val detail = if (playlist.isEstimated) {
        stringResource(R.string.recap_top_playlist_estimated_subtitle, time, playlist.matchedSongsCount)
    } else {
        stringResource(R.string.recap_top_playlist_listened, time)
    }
    StoryCoverPage(
        heading = stringResource(
            if (playlist.isEstimated) R.string.recap_top_playlist_estimated_title else R.string.recap_top_playlist_title,
        ),
        title = playlist.name,
        artwork = playlist.thumbnailUrl,
        fallbackIcon = R.drawable.queue_music,
        isVisible = isVisible,
        subtitle = if (playlist.isEstimated) stringResource(R.string.stats_badge_estimated) else null,
        detail = detail,
    )
}

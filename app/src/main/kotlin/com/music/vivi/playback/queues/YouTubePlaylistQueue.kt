/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.playback.queues

import androidx.media3.common.MediaItem
import com.music.innertube.YouTube
import com.music.innertube.models.SongItem
import com.music.vivi.extensions.toMediaItem
import com.music.vivi.extensions.withPlaylistOrigin
import com.music.vivi.models.MediaMetadata
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.withContext

class YouTubePlaylistQueue(
    val playlistId: String,
    val playlistTitle: String? = null,
    private val initialSongs: List<SongItem> = emptyList(),
    private val initialContinuation: String? = null,
    private val startIndex: Int = 0,
    val playlistThumbnailUrl: String? = null,
    override val preloadItem: MediaMetadata? = null,
) : Queue {
    private var continuation: String? = initialContinuation
    private var retryCount = 0
    private val maxRetries = 3

    // Resolved once so continuation pages keep the same name and cover as the first page.
    private var resolvedTitle: String? = playlistTitle
    private var resolvedThumbnailUrl: String? = playlistThumbnailUrl

    override suspend fun getInitialStatus(): Queue.Status {
        return withContext(IO) {
            val canonicalKey = "remote:$playlistId"
            resolvedTitle = playlistTitle
            resolvedThumbnailUrl = playlistThumbnailUrl
            if (initialSongs.isNotEmpty()) {
                Queue.Status(
                    title = playlistTitle,
                    items = initialSongs.map {
                        it.toMediaItem().withPlaylistOrigin(
                            playlistKey = canonicalKey,
                            playlistName = playlistTitle,
                            playlistThumbnailUrl = playlistThumbnailUrl,
                        )
                    },
                    mediaItemIndex = startIndex,
                )
            } else {
                val playlistPage = YouTube.playlist(playlistId).getOrThrow()
                continuation = playlistPage.songsContinuation
                val title = playlistTitle ?: playlistPage.playlist.title
                val thumb = playlistThumbnailUrl ?: playlistPage.playlist.thumbnail
                resolvedTitle = title
                resolvedThumbnailUrl = thumb
                Queue.Status(
                    title = title,
                    items = playlistPage.songs.map {
                        it.toMediaItem().withPlaylistOrigin(
                            playlistKey = canonicalKey,
                            playlistName = title,
                            playlistThumbnailUrl = thumb,
                        )
                    },
                    mediaItemIndex = startIndex,
                )
            }
        }
    }

    override fun hasNextPage(): Boolean = continuation != null

    override suspend fun nextPage(): List<MediaItem> {
        return withContext(IO) {
            val currentContinuation = continuation ?: return@withContext emptyList()
            var lastException: Throwable? = null
            val canonicalKey = "remote:$playlistId"
            
            for (attempt in 0..maxRetries) {
                try {
                    val continuationPage = YouTube.playlistContinuation(currentContinuation).getOrThrow()
                    continuation = continuationPage.continuation
                    retryCount = 0
                    return@withContext continuationPage.songs.map {
                        it.toMediaItem().withPlaylistOrigin(
                            playlistKey = canonicalKey,
                            playlistName = resolvedTitle,
                            playlistThumbnailUrl = resolvedThumbnailUrl,
                        )
                    }
                } catch (e: Exception) {
                    lastException = e
                    retryCount++
                    if (retryCount >= maxRetries) {
                        continuation = null
                    }
                }
            }
            throw lastException ?: Exception("Failed to get next page")
        }
    }
}

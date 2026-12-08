/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.utils

import com.music.vivi.ui.screens.wrapped.TopPlaylist

data class PlaylistCandidate(
    val key: String,
    val localId: String? = null,
    val browseId: String? = null,
    val name: String,
    val thumbnailUrl: String? = null,
    val songIds: Set<String>,
    val isAvailable: Boolean = true,
    val isComplete: Boolean = true,
    val accountContext: String? = null,
)

object PlaylistEstimationCalculator {
    fun resolveCandidates(
        local: List<PlaylistCandidate>,
        remote: List<PlaylistCandidate>,
    ): List<PlaylistCandidate> {
        val localByKey = local.associateBy { it.key }
        val completeRemote = remote.filter { it.isComplete }.associateBy { it.key }
        return (localByKey.keys + completeRemote.keys).mapNotNull { key ->
            val stored = localByKey[key]
            val snapshot = completeRemote[key]
            when {
                snapshot != null -> snapshot.copy(
                    localId = stored?.localId,
                    name = stored?.name ?: snapshot.name,
                    thumbnailUrl = snapshot.thumbnailUrl ?: stored?.thumbnailUrl,
                )
                stored?.isComplete == true -> stored
                else -> null
            }
        }
    }

    /**
     * Calculates estimated top playlists based on song listening history matching
     * known playlist memberships.
     *
     * Rules from Plan 03:
     * - M(p): distinct songs in playlist p.
     * - L(s, range): play time of song s in the active range.
     * - relatedTime(p): sum of L(s, range) for songs in M(p).
     * - matchedSongs(p): distinct songs in playlist with valid listening in range.
     * - Order: relatedTime DESC, matchedSongs DESC, key ASC.
     * - Returns top [limit] items.
     */
    fun calculate(
        candidates: List<PlaylistCandidate>,
        songPlayTimes: Map<String, Long>,
        limit: Int = 5,
        accountContext: String? = null,
    ): List<TopPlaylist> {
        if (songPlayTimes.isEmpty() || candidates.isEmpty()) {
            return emptyList()
        }

        return candidates
            .filter { it.isComplete && (accountContext == null || it.accountContext == null || it.accountContext == accountContext) }
            .mapNotNull { candidate ->
                var relatedTimeMs = 0L
                var matchedSongsCount = 0
                for (songId in candidate.songIds) {
                    val playTime = songPlayTimes[songId]
                    if (playTime != null && playTime > 0L) {
                        relatedTimeMs += playTime
                        matchedSongsCount++
                    }
                }
                if (relatedTimeMs > 0L) {
                    TopPlaylist(
                        key = candidate.key,
                        name = candidate.name,
                        playTimeMs = relatedTimeMs,
                        playCount = 0,
                        thumbnailUrl = candidate.thumbnailUrl,
                        isAvailable = candidate.isAvailable,
                        localId = candidate.localId,
                        browseId = candidate.browseId,
                        isEstimated = true,
                        matchedSongsCount = matchedSongsCount,
                    )
                } else null
            }
            .sortedWith(
                compareByDescending<TopPlaylist> { it.playTimeMs }
                    .thenByDescending { it.matchedSongsCount }
                    .thenBy { it.key }
            )
            .take(limit)
    }
}

package com.music.vivi.viewmodels

import com.music.vivi.ui.screens.wrapped.TopPlaylist
import org.junit.Assert.*
import org.junit.Test

class PlaylistRankingStateTest {
    private val item = TopPlaylist(key = "local:p", name = "P", playTimeMs = 100, playCount = 1)

    @Test
    fun waitsForBothQueriesInsteadOfSelectingEstimateDuringLoading() {
        val estimated = PlaylistRankingState(items = listOf(item), loading = false)
        assertNull(initialPlaylistMode(PlaylistRankingState(), estimated))
        assertEquals(PlaylistStatsMode.REAL,
            initialPlaylistMode(PlaylistRankingState(items = listOf(item), loading = false), estimated))
        assertEquals(PlaylistStatsMode.ESTIMATED,
            initialPlaylistMode(PlaylistRankingState(loading = false), estimated))
    }

    @Test
    fun failedRealQueryCannotBeTreatedAsEmptyHistory() {
        assertNull(initialPlaylistMode(
            PlaylistRankingState(loading = false, failed = true),
            PlaylistRankingState(items = listOf(item), loading = false),
        ))
    }
    @Test
    fun resultsFromPreviousRangeCannotSelectModeForNewRange() {
        val current = PlaylistQueryContext(com.music.vivi.ui.screens.OptionStats.WEEKS, 0, false, "guest")
        val old = current.copy(index = 1)
        assertNull(initialPlaylistMode(
            PlaylistRankingState(items = listOf(item), loading = false, query = old),
            PlaylistRankingState(items = listOf(item), loading = false, query = current),
        ))
    }

}

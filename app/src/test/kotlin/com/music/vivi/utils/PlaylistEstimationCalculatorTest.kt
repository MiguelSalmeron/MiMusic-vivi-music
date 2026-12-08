package com.music.vivi.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEstimationCalculatorTest {

    @Test
    fun sharesSongBetweenPlaylistsWithoutMultiplyingOrAffectingGlobalEventCounts() {
        // Playlist A has s1, s2, s3
        val playlistA = PlaylistCandidate(
            key = "local:1",
            localId = "1",
            name = "Rock Classics",
            songIds = setOf("song-1", "song-2", "song-3"),
        )

        // Playlist B shares song-2 and also has song-4
        val playlistB = PlaylistCandidate(
            key = "remote:PL_CHILL",
            browseId = "PL_CHILL",
            name = "Chill Vibes",
            songIds = setOf("song-2", "song-4"),
        )

        // History listening times:
        // song-1 -> 60,000 ms (1 min)
        // song-2 -> 120,000 ms (2 min) - shared by both
        // song-4 -> 30,000 ms (0.5 min)
        // song-5 -> 300,000 ms (5 min) - not in any playlist
        val songPlayTimes = mapOf(
            "song-1" to 60_000L,
            "song-2" to 120_000L,
            "song-4" to 30_000L,
            "song-5" to 300_000L,
        )

        val result = PlaylistEstimationCalculator.calculate(
            candidates = listOf(playlistA, playlistB),
            songPlayTimes = songPlayTimes,
            limit = 5,
        )

        assertEquals(2, result.size)

        // Playlist A: song-1 (60k) + song-2 (120k) = 180,000 ms, 2 songs
        val first = result[0]
        assertEquals("local:1", first.key)
        assertEquals("Rock Classics", first.name)
        assertEquals(180_000L, first.playTimeMs)
        assertEquals(2, first.matchedSongsCount)
        assertTrue(first.isEstimated)

        // Playlist B: song-2 (120k) + song-4 (30k) = 150,000 ms, 2 songs
        val second = result[1]
        assertEquals("remote:PL_CHILL", second.key)
        assertEquals("Chill Vibes", second.name)
        assertEquals(150_000L, second.playTimeMs)
        assertEquals(2, second.matchedSongsCount)
        assertTrue(second.isEstimated)
    }

    @Test
    fun duplicatesInsidePlaylistAreCountedOnlyOnce() {
        val playlist = PlaylistCandidate(
            key = "local:2",
            name = "Repeated Songs",
            // Set deduplicates entries
            songIds = setOf("song-1"),
        )

        val songPlayTimes = mapOf("song-1" to 50_000L)

        val result = PlaylistEstimationCalculator.calculate(
            candidates = listOf(playlist),
            songPlayTimes = songPlayTimes,
        )

        assertEquals(1, result.size)
        assertEquals(50_000L, result[0].playTimeMs)
        assertEquals(1, result[0].matchedSongsCount)
    }

    @Test
    fun tieBreakingPrefersMoreMatchedSongsThenCanonicalKey() {
        // Both have 100,000 ms total
        // Candidate 1 has 2 songs (50k each)
        val p1 = PlaylistCandidate(
            key = "local:B",
            name = "Two Songs",
            songIds = setOf("song-1", "song-2"),
        )
        // Candidate 2 has 1 song (100k)
        val p2 = PlaylistCandidate(
            key = "local:A",
            name = "One Long Song",
            songIds = setOf("song-3"),
        )

        val songPlayTimes = mapOf(
            "song-1" to 50_000L,
            "song-2" to 50_000L,
            "song-3" to 100_000L,
        )

        val result = PlaylistEstimationCalculator.calculate(
            candidates = listOf(p2, p1),
            songPlayTimes = songPlayTimes,
        )

        assertEquals(2, result.size)
        // p1 wins because matchedSongsCount = 2 > 1
        assertEquals("local:B", result[0].key)
        assertEquals(2, result[0].matchedSongsCount)
        assertEquals("local:A", result[1].key)
        assertEquals(1, result[1].matchedSongsCount)
    }

    @Test
    fun exactTieBreaksByCanonicalKeyAscending() {
        val p1 = PlaylistCandidate(
            key = "remote:PL_Z",
            name = "Z Playlist",
            songIds = setOf("song-1"),
        )
        val p2 = PlaylistCandidate(
            key = "remote:PL_A",
            name = "A Playlist",
            songIds = setOf("song-1"),
        )

        val songPlayTimes = mapOf("song-1" to 50_000L)

        val result = PlaylistEstimationCalculator.calculate(
            candidates = listOf(p1, p2),
            songPlayTimes = songPlayTimes,
        )

        assertEquals(2, result.size)
        assertEquals("remote:PL_A", result[0].key)
        assertEquals("remote:PL_Z", result[1].key)
    }

    @Test
    fun emptyHistoryOrCandidatesReturnsEmpty() {
        assertTrue(
            PlaylistEstimationCalculator.calculate(
                candidates = emptyList(),
                songPlayTimes = mapOf("s" to 10L),
            ).isEmpty()
        )
        assertTrue(
            PlaylistEstimationCalculator.calculate(
                candidates = listOf(PlaylistCandidate("k", name = "P", songIds = setOf("s"))),
                songPlayTimes = emptyMap(),
            ).isEmpty()
        )
    }

    @Test
    fun playlistsWithNoListenedSongsAreExcluded() {
        val p1 = PlaylistCandidate(
            key = "local:1",
            name = "Unheard",
            songIds = setOf("song-unknown"),
        )
        val result = PlaylistEstimationCalculator.calculate(
            candidates = listOf(p1),
            songPlayTimes = mapOf("song-other" to 100_000L),
        )
        assertTrue(result.isEmpty())
    }
    @Test
    fun completeSnapshotReplacesPartialStoredMembershipWithoutDuplicatingPlaylist() {
        val partial = PlaylistCandidate("remote:p", localId = "local-id", browseId = "p", name = "Edited name",
            songIds = setOf("s0"), isComplete = false)
        val full = PlaylistCandidate("remote:p", browseId = "p", name = "Remote name", songIds = (0..99).map { "s$it" }.toSet())
        val resolved = PlaylistEstimationCalculator.resolveCandidates(listOf(partial), listOf(full))
        assertEquals(1, resolved.size)
        assertEquals("local-id", resolved.single().localId)
        assertEquals("Edited name", resolved.single().name)
        val ranking = PlaylistEstimationCalculator.calculate(resolved, mapOf("s0" to 100L, "s99" to 200L))
        assertEquals(300L, ranking.single().playTimeMs)
        assertEquals(2, ranking.single().matchedSongsCount)
        assertTrue(PlaylistEstimationCalculator.resolveCandidates(listOf(partial), emptyList()).isEmpty())
    }

    @Test
    fun delayedPrivateCandidatesCannotEnterNewAccountRanking() {
        val private = PlaylistCandidate("remote:private", name = "Private", songIds = setOf("s"), accountContext = "old")
        val local = PlaylistCandidate("local:kept", name = "Local", songIds = setOf("s"))
        val ranking = PlaylistEstimationCalculator.calculate(listOf(private, local), mapOf("s" to 100L), accountContext = "new")
        assertEquals(listOf("local:kept"), ranking.map { it.key })
    }

}

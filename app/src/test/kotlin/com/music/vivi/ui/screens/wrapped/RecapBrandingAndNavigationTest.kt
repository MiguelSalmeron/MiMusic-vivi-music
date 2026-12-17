/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapBrandingAndNavigationTest {

    @Test
    fun hidesPlayerAndNavigationOnlyOnWrappedRoutes() {
        assertTrue(isWrappedRoute("wrapped"))
        assertTrue(isWrappedRoute("wrapped/2026-H1"))
        assertTrue(isWrappedRoute("wrapped/{periodKey}"))
        assertFalse(isWrappedRoute("home"))
        assertFalse(isWrappedRoute("wrapped-history"))
        assertFalse(isWrappedRoute(null))
    }

    @Test
    fun soundtrackUsesTopSongForOpeningAndMissingTracks() {
        val state = WrappedState(
            topSongs = listOf(RecapSong("main", "Title", null, "", 5, null)),
            trackMap = mapOf(
                RecapSlideType.MINUTES to "intro",
                RecapSlideType.TOP_ARTIST to "artist",
                RecapSlideType.PROFILE to " ",
            ),
        )
        assertEquals("main", state.soundtrackFor(RecapSlideType.MINUTES))
        assertEquals("artist", state.soundtrackFor(RecapSlideType.TOP_ARTIST))
        assertEquals("main", state.soundtrackFor(RecapSlideType.PROFILE))
        assertEquals("main", state.soundtrackFor(RecapSlideType.SUMMARY))
        assertEquals("intro", state.copy(topSongs = emptyList()).soundtrackFor(RecapSlideType.MINUTES))
        assertEquals(null, WrappedState().soundtrackFor(RecapSlideType.MINUTES))
    }

    @Test
    fun wrappedRepositoryMessagesDoNotContainLegacyBrandOrGuilt() {
        val testMinutes = listOf(30L, 500L, 2500L, 8000L, 25000L, 60000L)
        for (m in testMinutes) {
            val msg = WrappedRepository.getMessage(m)
            assertNotNull(msg)
            assertFalse(msg.tease.contains("vivimusic", ignoreCase = true))
            assertFalse(msg.reveal.contains("vivimusic", ignoreCase = true))
            assertFalse(msg.tease.contains("Top 1%", ignoreCase = true))
            assertFalse(msg.reveal.contains("Top 1%", ignoreCase = true))
            assertFalse(msg.tease.contains("eardrums", ignoreCase = true))
            assertFalse(msg.tease.contains("Are you... okay", ignoreCase = true))
            assertTrue(msg.reveal.contains(m.toString()))
        }
    }

    @Test
    fun wrappedConstantsUsesMimusic() {
        assertTrue(WrappedConstants.PLAYLIST_NAME.startsWith("MIMUSIC"))
        assertFalse(WrappedConstants.PLAYLIST_NAME.contains("vivimusic", ignoreCase = true))
    }

    @Test
    fun recapHubCategoryFiltersWorkCorrectly() {
        val now = LocalDateTime.of(2026, 11, 8, 12, 0)
        val week = RecapPeriod.Week(LocalDate.of(2026, 10, 26), now, DayOfWeek.MONDAY)
        val month = RecapPeriod.Month(2026, 10, now)
        val half = RecapPeriod.Half(2026, 1, now)
        val year = RecapPeriod.Year(2025, now)
        val legacy = listOf("DAY_2026-11-07", "SEASON_2026-Q3-N", "ALL_TIME").map {
            RecapPeriods.fromKey(it, now)!!
        }
        val periods = listOf(week, month, half, year) + legacy

        assertEquals(listOf(week, month), periods.filter(RecapFilter.ALL::matches))
        assertEquals(listOf(week), periods.filter(RecapFilter.WEEKLY::matches))
        assertEquals(listOf(month), periods.filter(RecapFilter.MONTHLY::matches))
        assertEquals(listOf(half, year), periods.filter { it.isWrapped })
        assertTrue(legacy.none { it.isEligible(Long.MAX_VALUE, Int.MAX_VALUE) })
    }

    @Test
    fun hubEligibilityRequiresClosureAndBothThresholds() {
        val now = LocalDateTime.of(2026, 12, 15, 12, 0)
        val closed = RecapPeriods.closedCandidates(now).first()
        assertFalse(closed.isEligible(closed.minMinutes - 1, closed.minSongs))
        assertFalse(closed.isEligible(closed.minMinutes, closed.minSongs - 1))
        assertTrue(closed.isEligible(closed.minMinutes, closed.minSongs))

        val open = listOf(
            RecapPeriods.currentWeek(now),
            RecapPeriods.currentMonth(now),
            RecapPeriods.currentHalf(now),
            RecapPeriod.Year(now.year, now),
        )
        assertTrue(open.none { it.isEligible(it.minMinutes, it.minSongs) })
    }
}

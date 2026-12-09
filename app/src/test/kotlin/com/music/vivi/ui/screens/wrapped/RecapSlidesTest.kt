package com.music.vivi.ui.screens.wrapped

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapSlidesTest {
    private val now = LocalDateTime.of(2026, 10, 25, 12, 0)
    private val month = RecapPeriod.Month(2026, 9, now)
    private val week = RecapPeriod.Week(LocalDate.of(2026, 10, 12), now, DayOfWeek.MONDAY)
    private val season = RecapPeriod.Season(2026, 3, RecapHemisphere.NORTH, now)
    private val year = RecapPeriod.Year(2025, now)

    @Test
    fun smallPeriodProducesCompactNarrative() {
        val slides = RecapSlides.build(
            period = month,
            input = RecapSlideInput(
                topSongCount = 3,
                hasArtist = true,
                topArtistCount = 1,
                uniqueSongCount = 3,
                uniqueArtistCount = 1,
            ),
        )

        assertEquals(RecapSlides.MAX_RECAP_SLIDES, slides.size)
        assertEquals(slides.size, slides.toSet().size)
        assertTrue(RecapSlideType.WELCOME in slides)
        assertTrue(RecapSlideType.MINUTES in slides)
        assertTrue(RecapSlideType.TOP_SONG in slides)
        assertTrue(RecapSlideType.TOP_ARTIST in slides)
        assertTrue(RecapSlideType.SUMMARY in slides)
        assertFalse(RecapSlideType.PROFILE in slides)
        assertFalse(RecapSlideType.COMPARISON in slides)
    }

    @Test
    fun recapsKeepTheirShortArcEvenWithLongStoryMetrics() {
        val expected = listOf(
            RecapSlideType.WELCOME,
            RecapSlideType.MINUTES,
            RecapSlideType.TOP_SONG,
            RecapSlideType.TOP5_ARTISTS,
            RecapSlideType.SUMMARY,
        )
        listOf(week, month).forEach { period ->
            val slides = RecapSlides.build(
                period = period,
                input = richInput,
                comparison = RecapComparison(40, 25.0, true),
                profile = ListenerProfile(ListenerProfileKind.ALBUMS, 62),
                surprise = SurpriseFact.MostMusicalDay("12 October", 134),
            )
            assertEquals(expected, slides)
        }
    }

    @Test
    fun recapsUseSongRankingWhenArtistDataIsMissing() {
        val slides = RecapSlides.build(week, RecapSlideInput(topSongCount = 5))
        assertEquals(
            listOf(
                RecapSlideType.WELCOME,
                RecapSlideType.MINUTES,
                RecapSlideType.TOP_SONG,
                RecapSlideType.TOP5_SONGS,
                RecapSlideType.SUMMARY,
            ),
            slides,
        )
        assertEquals(
            listOf(RecapSlideType.WELCOME, RecapSlideType.MINUTES, RecapSlideType.SUMMARY),
            RecapSlides.build(week, RecapSlideInput()),
        )
    }

    @Test
    fun sparseWrappedNeverInsertsSlidesWithoutData() {
        val slides = RecapSlides.build(season, RecapSlideInput(topSongCount = 1, uniqueSongCount = 1))
        assertEquals(
            listOf(
                RecapSlideType.WELCOME,
                RecapSlideType.MINUTES,
                RecapSlideType.TOTAL_SONGS,
                RecapSlideType.TOP_SONG,
                RecapSlideType.PLAYLIST,
                RecapSlideType.SUMMARY,
            ),
            slides,
        )
        assertEquals(
            listOf(RecapSlideType.WELCOME, RecapSlideType.MINUTES, RecapSlideType.SUMMARY),
            RecapSlides.build(year, RecapSlideInput()),
        )
    }

    @Test
    fun richWrappedIncludesCoreDetailsInNarrativeOrder() {
        val expected = listOf(
            RecapSlideType.WELCOME,
            RecapSlideType.MINUTES,
            RecapSlideType.TOP_SONG,
            RecapSlideType.TOP5_ALBUMS,
            RecapSlideType.TOP5_ARTISTS,
            RecapSlideType.COMPARISON,
            RecapSlideType.PROFILE,
            RecapSlideType.SURPRISE,
            RecapSlideType.PLAYLIST,
            RecapSlideType.SUMMARY,
        )
        listOf(season, year).forEach { period ->
            val slides = RecapSlides.build(
                period = period,
                input = richInput,
                comparison = RecapComparison(40, 25.0, true),
                profile = ListenerProfile(ListenerProfileKind.ALBUMS, 62),
                surprise = SurpriseFact.MostMusicalDay("12 October", 134),
            )
            assertEquals(expected, slides)
            assertEquals(RecapSlides.MAX_WRAPPED_SLIDES, slides.size)
            assertTrue(RecapSlides.build(period, richInput).size in
                RecapSlides.MIN_WRAPPED_SLIDES..RecapSlides.MAX_WRAPPED_SLIDES)
        }
    }

    private val richInput = RecapSlideInput(
        topSongCount = 30,
        hasAlbum = true,
        topAlbumCount = 5,
        hasArtist = true,
        topArtistCount = 5,
        uniqueSongCount = 120,
        uniqueAlbumCount = 20,
        uniqueArtistCount = 15,
        hasTopPlaylist = true,
    )

    @Test
    fun comparisonRequiresMeaningfulChangeInBothTerms() {
        assertNull(buildRecapComparison(120, null, previousClosed = true, previousMeetsThreshold = true))
        assertNull(buildRecapComparison(120, 0, previousClosed = true, previousMeetsThreshold = true))
        assertNull(buildRecapComparison(120, 100, previousClosed = false, previousMeetsThreshold = true))
        assertNull(buildRecapComparison(120, 100, previousClosed = true, previousMeetsThreshold = false))

        assertNull(buildRecapComparison(114, 100, previousClosed = true, previousMeetsThreshold = true))
        assertNull(buildRecapComparison(218, 200, previousClosed = true, previousMeetsThreshold = true))

        val up = buildRecapComparison(130, 100, previousClosed = true, previousMeetsThreshold = true)
        assertNotNull(up)
        assertEquals(30L, up!!.deltaMinutes)
        assertEquals(30.0, up.percent, 0.001)
        assertTrue(up.isUp)

        val down = buildRecapComparison(70, 100, previousClosed = true, previousMeetsThreshold = true)
        assertNotNull(down)
        assertEquals(-30L, down!!.deltaMinutes)
        assertEquals(30.0, down.percent, 0.001)
        assertFalse(down.isUp)
    }

    @Test
    fun listenerProfilePrioritisesLateNightAndAlbumHabits() {
        val lateNight = computeListenerProfile(
            ListenerProfileStats(totalPlayTime = 1_000, lateNightPlayTime = 420),
        )
        assertEquals(ListenerProfileKind.LATE_NIGHT, lateNight!!.kind)
        assertEquals(42L, lateNight.metric)
        assertTrue(lateNight.isPercent)

        val albums = computeListenerProfile(
            ListenerProfileStats(totalPlayTime = 1_000, topAlbumTime = 610),
        )
        assertEquals(ListenerProfileKind.ALBUMS, albums!!.kind)
        assertEquals(61L, albums.metric)
    }

    @Test
    fun listenerProfileDetectsRepeatersExplorersAndDevotees() {
        val repeater = computeListenerProfile(
            ListenerProfileStats(totalPlayTime = 1_000, topSongPlays = 12),
        )
        assertEquals(ListenerProfileKind.REPEATER, repeater!!.kind)
        assertEquals(12L, repeater.metric)
        assertFalse(repeater.isPercent)

        val explorer = computeListenerProfile(
            ListenerProfileStats(
                totalPlayTime = 1_000,
                uniqueSongCount = 5,
                totalPlays = 6,
                uniqueArtistCount = 4,
            ),
        )
        assertEquals(ListenerProfileKind.EXPLORER, explorer!!.kind)
        assertEquals(5L, explorer.metric)

        val devoted = computeListenerProfile(
            ListenerProfileStats(
                totalPlayTime = 1_000,
                topArtistTime = 450,
                uniqueSongCount = 1,
                totalPlays = 100,
                uniqueArtistCount = 3,
            ),
        )
        assertEquals(ListenerProfileKind.DEVOTED, devoted!!.kind)
        assertEquals(45L, devoted.metric)
    }

    @Test
    fun listenerProfileFallsBackToCuriousAndSkipsEmptyPeriods() {
        val curious = computeListenerProfile(
            ListenerProfileStats(
                totalPlayTime = 1_000,
                uniqueSongCount = 1,
                totalPlays = 100,
                uniqueArtistCount = 7,
            ),
        )
        assertEquals(ListenerProfileKind.CURIOUS, curious!!.kind)
        assertEquals(7L, curious.metric)

        assertNull(computeListenerProfile(ListenerProfileStats()))
    }
}

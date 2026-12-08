package com.music.vivi.ui.screens.wrapped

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

        assertTrue(slides.size <= RecapSlides.MAX_MONTH_SLIDES)
        assertEquals(slides.size, slides.toSet().size)
        assertTrue(RecapSlideType.WELCOME in slides)
        assertTrue(RecapSlideType.MINUTES in slides)
        assertTrue(RecapSlideType.TOP_SONG in slides)
        assertTrue(RecapSlideType.SUMMARY in slides)
        assertFalse(RecapSlideType.PROFILE in slides)
        assertFalse(RecapSlideType.COMPARISON in slides)
    }

    @Test
    fun richPeriodNeverExceedsMaxSlides() {
        val slides = RecapSlides.build(
            period = month,
            input = RecapSlideInput(
                topSongCount = 30,
                hasAlbum = true,
                topAlbumCount = 5,
                hasArtist = true,
                topArtistCount = 5,
                uniqueSongCount = 120,
                uniqueAlbumCount = 20,
                uniqueArtistCount = 15,
                hasTopPlaylist = true,
            ),
            comparison = RecapComparison(deltaMinutes = 40, percent = 25.0, isUp = true),
            profile = ListenerProfile(ListenerProfileKind.ALBUMS, 62),
            surprise = SurpriseFact.MostMusicalDay("12 October", 134),
        )

        assertEquals(RecapSlides.MAX_MONTH_SLIDES, slides.size)
        assertEquals(slides.size, slides.toSet().size)
        assertEquals(RecapSlideType.WELCOME, slides.first())
        assertEquals(RecapSlideType.SUMMARY, slides.last())
        assertTrue(RecapSlideType.TOP_PLAYLIST in slides)
    }

    @Test
    fun weeklySlidesNeverExceedMaxSix() {
        val week = RecapPeriod.Week(
            startDate = java.time.LocalDate.of(2026, 10, 19),
            now = now,
            firstDay = java.time.DayOfWeek.MONDAY,
        )

        val slidesWithPlaylist = RecapSlides.build(
            period = week,
            input = RecapSlideInput(
                topSongCount = 5,
                hasArtist = true,
                topArtistCount = 3,
                hasTopPlaylist = true,
            ),
        )
        assertEquals(6, slidesWithPlaylist.size)
        assertTrue(RecapSlideType.TOP_PLAYLIST in slidesWithPlaylist)

        val slidesWithoutPlaylist = RecapSlides.build(
            period = week,
            input = RecapSlideInput(
                topSongCount = 5,
                hasArtist = true,
                topArtistCount = 3,
                hasTopPlaylist = false,
            ),
        )
        assertEquals(5, slidesWithoutPlaylist.size)
        assertFalse(RecapSlideType.TOP_PLAYLIST in slidesWithoutPlaylist)
    }

    @Test
    fun generalPeriodReachesMinimumSlides() {
        val season = RecapPeriod.Season(2026, 4, RecapHemisphere.NORTH, now)
        val slides = RecapSlides.build(
            period = season,
            input = RecapSlideInput(topSongCount = 1, uniqueSongCount = 1),
        )

        assertEquals(RecapSlides.MIN_SLIDES, slides.size)
        assertTrue(RecapSlideType.PLAYLIST in slides)
        assertTrue(RecapSlideType.TOTAL_SONGS in slides)
        assertFalse(RecapSlideType.TOP5_SONGS in slides)
        assertFalse(RecapSlideType.TOP_ARTIST in slides)
    }

    @Test
    fun slidesFollowNarrativeOrder() {
        val season = RecapPeriod.Season(2026, 4, RecapHemisphere.NORTH, now)
        val slides = RecapSlides.build(
            period = season,
            input = RecapSlideInput(
                topSongCount = 10,
                hasAlbum = true,
                topAlbumCount = 4,
                hasArtist = true,
                topArtistCount = 4,
                uniqueSongCount = 40,
                uniqueAlbumCount = 8,
                uniqueArtistCount = 6,
            ),
        )

        assertEquals(RecapSlideType.WELCOME, slides.first())
        assertEquals(RecapSlideType.MINUTES, slides[1])
        assertTrue(slides.indexOf(RecapSlideType.TOP_SONG) < slides.indexOf(RecapSlideType.TOP5_SONGS))
        assertTrue(slides.indexOf(RecapSlideType.TOP_ALBUM) < slides.indexOf(RecapSlideType.TOP_ARTIST))
        assertEquals(RecapSlideType.SUMMARY, slides.last())
    }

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

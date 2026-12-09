/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.stats

import com.music.vivi.db.entities.PlayTimeByDay
import com.music.vivi.db.entities.PlayTimeByHour
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsShareMathTest {

    @Test
    fun listeningFigureRoundsSubMinuteUpAndSplitsHours() {
        assertEquals(ListeningFigure("0", ListeningUnit.MINUTES, 0), listeningFigure(0))
        assertEquals(ListeningFigure("1", ListeningUnit.MINUTES, 0), listeningFigure(30_000))
        assertEquals(ListeningFigure("45", ListeningUnit.MINUTES, 0), listeningFigure(45 * 60_000L))

        val hourAndHalf = listeningFigure(90 * 60_000L)
        assertEquals("1", hourAndHalf.value)
        assertEquals(ListeningUnit.HOURS, hourAndHalf.unit)
        assertEquals(30, hourAndHalf.remainderMinutes)
        assertTrue(hourAndHalf.showRemainder)
    }

    @Test
    fun longSessionsDropTheRemainderLine() {
        val under = listeningFigure((47 * 60 + 10) * 60_000L)
        assertTrue(under.showRemainder)
        val over = listeningFigure((48 * 60 + 10) * 60_000L)
        assertEquals("48", over.value)
        assertFalse(over.showRemainder)
    }

    @Test
    fun shareDesignsFollowWhatThePeriodActuallyHas() {
        assertEquals(
            listOf(
                StatsShareDesign.TIME,
                StatsShareDesign.PROFILE,
                StatsShareDesign.SONG,
                StatsShareDesign.ARTIST,
                StatsShareDesign.LINEUP,
            ),
            shareDesigns(
                hasListening = true,
                hasProfile = true,
                hasSong = true,
                hasArtist = true,
                lineupCount = 5,
            ),
        )
        assertEquals(
            listOf(StatsShareDesign.TIME, StatsShareDesign.SONG, StatsShareDesign.ARTIST, StatsShareDesign.LINEUP),
            shareDesigns(
                hasListening = true,
                hasProfile = false,
                hasSong = true,
                hasArtist = true,
                lineupCount = 5,
            ),
        )
        assertEquals(
            listOf(StatsShareDesign.SONG),
            shareDesigns(
                hasListening = false,
                hasProfile = false,
                hasSong = true,
                hasArtist = false,
                lineupCount = 1,
            ),
        )
        assertTrue(shareDesigns(false, false, false, false, 0).isEmpty())
    }

    @Test
    fun computePeakWindowFindsDaytimeAndMidnightWrapWindows() {
        assertNull(computePeakWindow(emptyList(), 60_000L))
        assertNull(computePeakWindow(listOf(PlayTimeByHour(hour = 14, playTime = 60_000L)), 0L))

        val daytime = computePeakWindow(
            hourly = listOf(
                PlayTimeByHour(hour = 9, playTime = 10_000L),
                PlayTimeByHour(hour = 14, playTime = 40_000L),
                PlayTimeByHour(hour = 15, playTime = 30_000L),
                PlayTimeByHour(hour = 16, playTime = 20_000L),
            ),
            totalPlayTimeMs = 100_000L,
        )
        assertEquals(PeakListeningWindow(startHour = 14, endHour = 17, sharePercent = 90), daytime)

        val wrap = computePeakWindow(
            hourly = listOf(
                PlayTimeByHour(hour = 23, playTime = 45_000L),
                PlayTimeByHour(hour = 0, playTime = 35_000L),
                PlayTimeByHour(hour = 1, playTime = 20_000L),
                PlayTimeByHour(hour = 12, playTime = 25_000L),
            ),
            totalPlayTimeMs = 125_000L,
        )
        assertEquals(PeakListeningWindow(startHour = 23, endHour = 2, sharePercent = 80), wrap)
    }

    @Test
    fun formatPeakWindowSupports24HourAnd12Hour() {
        val lateNight = PeakListeningWindow(startHour = 23, endHour = 2, sharePercent = 80)
        assertEquals("23:00 – 02:00", formatPeakWindow(lateNight, is24Hour = true))
        assertEquals("11 PM – 2 AM", formatPeakWindow(lateNight, is24Hour = false))

        val midnight = PeakListeningWindow(startHour = 0, endHour = 3, sharePercent = 50)
        assertEquals("00:00 – 03:00", formatPeakWindow(midnight, is24Hour = true))
        assertEquals("12 AM – 3 AM", formatPeakWindow(midnight, is24Hour = false))
    }

    @Test
    fun bestMusicalDayIgnoresSubMinuteAndPicksHighest() {
        assertNull(bestMusicalDay(emptyList()))
        assertNull(bestMusicalDay(listOf(PlayTimeByDay(day = "2026-12-07", playTime = 59_999L))))

        val best = bestMusicalDay(
            listOf(
                PlayTimeByDay(day = "invalid-date", playTime = 999 * 60_000L),
                PlayTimeByDay(day = "2026-12-06", playTime = 45 * 60_000L),
                PlayTimeByDay(day = "2026-12-07", playTime = 95 * 60_000L),
                PlayTimeByDay(day = "2026-12-08", playTime = 60 * 60_000L),
            ),
        )
        assertEquals(LocalDate.of(2026, 12, 7) to 95L, best)
    }

    @Test
    fun posterColorsStayOpaqueAndDarkerTowardTheBottom() {
        val (top, bottom) = posterColors(0xFFFF4488.toInt())
        assertEquals(0xFF, top ushr 24)
        assertEquals(0xFF, bottom ushr 24)
        assertTrue(channelSum(top) > channelSum(bottom))
    }
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            listOf(StatsShareDesign.TIME, StatsShareDesign.SONG, StatsShareDesign.ARTIST, StatsShareDesign.LINEUP),
            shareDesigns(hasListening = true, hasSong = true, hasArtist = true, lineupCount = 5),
        )
        assertEquals(
            listOf(StatsShareDesign.SONG),
            shareDesigns(hasListening = false, hasSong = true, hasArtist = false, lineupCount = 1),
        )
        assertTrue(shareDesigns(false, false, false, 0).isEmpty())
    }

    @Test
    fun posterColorsStayOpaqueAndDarkerTowardTheBottom() {
        val (top, bottom) = posterColors(0xFFFF4488.toInt())
        assertEquals(0xFF, top ushr 24)
        assertEquals(0xFF, bottom ushr 24)
        assertTrue(channelSum(top) > channelSum(bottom))
    }
}

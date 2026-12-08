/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapBrandingAndNavigationTest {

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
        val week = RecapPeriod.Week(LocalDate.of(2026, 11, 2), now, DayOfWeek.MONDAY)
        val month = RecapPeriod.Month(2026, 10, now)
        val day = RecapPeriod.Day(LocalDate.of(2026, 11, 7), now)
        val year = RecapPeriod.Year(2025, now)

        val weekItem = RecapHubItem(week, "Semana 45", 120L, RecapStatus.SEEN)
        val monthItem = RecapHubItem(month, "Octubre 2026", 300L, RecapStatus.SEEN)
        val dayItem = RecapHubItem(day, "7 de Noviembre", 25L, RecapStatus.SEEN)
        val yearItem = RecapHubItem(year, "2025", 1500L, RecapStatus.SEEN)

        val allItems = listOf(weekItem, monthItem, dayItem, yearItem)

        val weeksOnly = allItems.filter { it.period is RecapPeriod.Week }
        assertEquals(listOf(weekItem), weeksOnly)

        val monthsOnly = allItems.filter { it.period is RecapPeriod.Month }
        assertEquals(listOf(monthItem), monthsOnly)

        val othersOnly = allItems.filter { it.period !is RecapPeriod.Week && it.period !is RecapPeriod.Month }
        assertEquals(listOf(dayItem, yearItem), othersOnly)
    }
}

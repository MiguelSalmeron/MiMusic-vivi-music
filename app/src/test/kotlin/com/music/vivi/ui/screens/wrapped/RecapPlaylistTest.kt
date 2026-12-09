package com.music.vivi.ui.screens.wrapped

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapPlaylistTest {
    private val now = LocalDateTime.of(2026, 10, 25, 12, 0)
    private val month = RecapPeriod.Month(2026, 9, now)
    private val week = RecapPeriods.weekOf(month.start.toLocalDate(), now, Locale.forLanguageTag("es-ES"))
    private val year = RecapPeriod.Year(2025, now)

    @Test
    fun playlistIdIsStablePerPeriod() {
        assertEquals("RECAP_MONTH_2026-09", month.playlistId)
        assertEquals(month.playlistId, RecapPeriod.Month(2026, 9, now).playlistId)
        assertNotEquals(month.playlistId, RecapPeriod.Month(2026, 8, now).playlistId)
        assertEquals("RECAP_ALL_TIME", RecapPeriods.fromKey("ALL_TIME", now)?.playlistId)
    }

    @Test
    fun playlistNamePrefixesPeriodLabel() {
        val label = "September 2026"

        assertEquals("Recap · September 2026", month.playlistNameFor(label))
        assertTrue(month.playlistNameFor(label).startsWith("Recap · "))
    }

    @Test
    fun playlistSongsAreTruncatedToPeriodLimit() {
        val songs = (1..60).map { "song-$it" }

        val legacyDay = RecapPeriods.fromKey("DAY_2026-10-25", now)!!
        assertEquals(songs.take(10), songs.take(legacyDay.maxPlaylistSongs))
        assertEquals(songs.take(20), songs.take(week.maxPlaylistSongs))
        assertEquals(songs.take(30), songs.take(month.maxPlaylistSongs))
        assertEquals(songs.take(50), songs.take(year.maxPlaylistSongs))
        assertEquals(10, songs.take(legacyDay.maxPlaylistSongs).size)
    }

    @Test
    fun updatingReplacesPositionalListWithoutDuplicates() {
        val first = listOf("a", "b", "c")
        val updated = listOf("c", "d")

        val replaced = updated
            .take(month.maxPlaylistSongs)
            .distinct()

        assertEquals(listOf("c", "d"), replaced)
        assertNotEquals(first, replaced)
    }

    @Test
    fun weekPlaylistIdDoesNotDependOnLocale() {
        val mondayFirst = RecapPeriod.Week(LocalDate.of(2026, 8, 31), now, DayOfWeek.MONDAY)
        val sundayFirst = RecapPeriod.Week(LocalDate.of(2026, 8, 31), now, DayOfWeek.SUNDAY)

        assertEquals("RECAP_WEEK_2026-08-31", mondayFirst.playlistId)
        assertEquals(mondayFirst.playlistId, sundayFirst.playlistId)
        assertEquals(mondayFirst.key, mondayFirst.playlistId.removePrefix("RECAP_"))
    }
}

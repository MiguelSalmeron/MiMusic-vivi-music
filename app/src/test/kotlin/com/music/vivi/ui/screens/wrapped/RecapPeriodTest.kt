package com.music.vivi.ui.screens.wrapped

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapPeriodTest {
    private val now = LocalDateTime.of(2026, 10, 25, 12, 0)
    private val us = Locale.US
    private val es = Locale.forLanguageTag("es-ES")

    @Test
    fun weekStartFollowsFirstDayOfWeekOfLocale() {
        val start = LocalDate.of(2026, 10, 25)

        val usWeek = RecapPeriods.weekOf(start, now, us)
        val esWeek = RecapPeriods.weekOf(start, now, es)

        assertEquals(LocalDate.of(2026, 10, 25), usWeek.startDate)
        assertEquals(LocalDate.of(2026, 10, 19), esWeek.startDate)
        assertEquals("WEEK_2026-10-19", esWeek.key)
        assertEquals(LocalDate.of(2026, 10, 26), esWeek.endExclusive.toLocalDate())
    }

    @Test
    fun weekLabelUsesRealDatesAndASCIIHyphen() {
        val week = RecapPeriods.weekOf(LocalDate.of(2026, 10, 19), now, es)

        val sameMonth = week.weekLabel(es)
        assertEquals("19 - 25 oct", sameMonth)
        assertFalse(sameMonth.contains("Semana"))

        val crossing = RecapPeriods.weekOf(LocalDate.of(2026, 9, 28), now, es).weekLabel(es)
        assertEquals("28 sept - 4 oct", crossing)
        assertTrue(crossing.contains(" - "))
    }

    @Test
    fun weekIsClosedOnlyAfterItsLastDay() {
        val week = RecapPeriods.weekOf(LocalDate.of(2026, 10, 19), now, es)

        assertFalse(week.isClosed)
        assertTrue(week.copy(now = LocalDateTime.of(2026, 10, 26, 0, 0)).isClosed)
    }

    @Test
    fun hemisphereComesFromCountryAndIsStoredInKey() {
        assertEquals(RecapHemisphere.SOUTH, RecapHemisphere.from(Locale.forLanguageTag("es-AR")))
        assertEquals(RecapHemisphere.NORTH, RecapHemisphere.from(Locale.US))
        assertEquals(RecapHemisphere.UNKNOWN, RecapHemisphere.from(Locale.ROOT))

        assertEquals(
            "SEASON_2026-Q4-S",
            RecapPeriod.Season(2026, 4, RecapHemisphere.SOUTH, now).key,
        )
        assertEquals(
            "SEASON_2026-Q1-N",
            RecapPeriod.Season(2026, 1, RecapHemisphere.NORTH, now).key,
        )
        assertEquals(
            "SEASON_2026-Q2-U",
            RecapPeriod.Season(2026, 2, RecapHemisphere.UNKNOWN, now).key,
        )
    }

    @Test
    fun seasonRangesAreCalendarQuarters() {
        val season = RecapPeriod.Season(2026, 4, RecapHemisphere.NORTH, now)

        assertEquals(LocalDate.of(2026, 10, 1), season.start.toLocalDate())
        assertEquals(LocalDate.of(2027, 1, 1), season.endExclusive.toLocalDate())
        assertEquals("SEASON_2026-Q3-N", (season.previous as RecapPeriod.Season).key)
    }

    @Test
    fun halfIsCalendarSemester() {
        assertEquals(
            "HALF_2026-H1",
            RecapPeriods.currentHalf(LocalDateTime.of(2026, 6, 30, 23, 0)).key,
        )
        assertEquals(
            "HALF_2026-H2",
            RecapPeriods.currentHalf(LocalDateTime.of(2026, 7, 1, 0, 0)).key,
        )
        assertEquals(
            "HALF_2025-H2",
            RecapPeriods.currentHalf(LocalDateTime.of(2026, 2, 1, 0, 0)).let {
                (it.previous as RecapPeriod.Half).key
            },
        )
    }

    @Test
    fun yearIsOfferedOnlyFromDecember() {
        assertNull(RecapPeriods.year(2026, LocalDateTime.of(2026, 11, 30, 23, 59)))
        assertNotNull(RecapPeriods.year(2026, LocalDateTime.of(2026, 12, 1, 0, 0)))

        val december = LocalDateTime.of(2026, 12, 15, 10, 0)
        val current = RecapPeriods.year(2026, december)!!
        assertFalse(current.isClosed)
        assertEquals(december, current.endExclusive)

        val lastYear = RecapPeriods.year(2025, december)!!
        assertTrue(lastYear.isClosed)
        assertEquals(LocalDate.of(2026, 1, 1), lastYear.endExclusive.toLocalDate())
    }

    @Test
    fun allTimeStartsAtFirstEventAndIsOpen() {
        val first = LocalDateTime.of(2024, 3, 2, 8, 30)
        val period = RecapPeriods.allTime(first, now)

        assertEquals("ALL_TIME", period.key)
        assertEquals(first, period.start)
        assertEquals(now, period.endExclusive)
        assertFalse(period.isClosed)
        assertNull(period.previous)
    }

    @Test
    fun fromKeyRoundTripsEveryPeriodKind() {
        val keys = listOf(
            "DAY_2026-10-25",
            "WEEK_2026-10-19",
            "MONTH_2026-10",
            "SEASON_2026-Q4-S",
            "HALF_2026-H2",
            "YEAR_2025",
            "ALL_TIME",
        )

        keys.forEach { key ->
            val period = RecapPeriods.fromKey(key, now, es)
            assertNotNull("$key should parse", period)
            assertEquals(key, period!!.key)
        }

        assertNull(RecapPeriods.fromKey("MONTH_not-a-month", now, es))
        assertNull(RecapPeriods.fromKey("nonsense", now, es))
    }

    @Test
    fun fromKeyKeepsArchivedWeekStartWhenLocaleChanges() {
        val archived = RecapPeriods.fromKey("WEEK_2026-10-19", now, us)

        assertEquals(LocalDate.of(2026, 10, 19), archived!!.start.toLocalDate())
    }

    @Test
    fun windowBoundsAreHalfOpenAndUseUtcWallClock() {
        val day = RecapPeriods.day(LocalDate.of(2026, 10, 24), now)
        val start = Instant.parse("2026-10-24T00:00:00Z").toEpochMilli()
        val end = Instant.parse("2026-10-25T00:00:00Z").toEpochMilli()

        assertEquals(start, day.fromMillis)
        assertEquals(end, day.toExclusiveMillis)
        assertEquals(end - 1, day.toInclusiveMillis)
        assertEquals(day.start, day.fromMillis.toWallClockLocalDateTime())
        assertTrue(day.isClosed)
    }

    @Test
    fun closedCandidatesStayInsideArchiveWindow() {
        val candidates = RecapPeriods.closedCandidates(now, es, yearsBack = 1)
        val keys = candidates.map { it.key }

        assertEquals(keys.size, keys.toSet().size)
        assertTrue("MONTH_2026-09" in keys)
        assertTrue("SEASON_2026-Q3-N" in keys)
        assertTrue("HALF_2026-H1" in keys)
        assertTrue("WEEK_2026-10-12" in keys)
        assertTrue(candidates.none { it.key == "MONTH_2026-10" })
        assertTrue(candidates.none { !it.isClosed })
    }

    @Test
    fun thresholdsAndPlaylistLimitsFollowPeriodLength() {
        val day = RecapPeriods.today(now)
        val week = RecapPeriods.currentWeek(now, es)
        val month = RecapPeriods.currentMonth(now)
        val season = RecapPeriods.currentSeason(now, es)
        val year = RecapPeriods.year(2025, now)!!

        assertEquals(10L, day.minMinutes)
        assertEquals(3, day.minSongs)
        assertEquals(30L, week.minMinutes)
        assertEquals(5, week.minSongs)
        assertEquals(120L, month.minMinutes)
        assertEquals(15, month.minSongs)
        assertEquals(300L, season.minMinutes)
        assertEquals(25, season.minSongs)
        assertEquals(600L, year.minMinutes)
        assertEquals(30, year.minSongs)

        assertEquals(10, day.maxPlaylistSongs)
        assertEquals(20, week.maxPlaylistSongs)
        assertEquals(30, month.maxPlaylistSongs)
        assertEquals(40, season.maxPlaylistSongs)
        assertEquals(50, year.maxPlaylistSongs)
    }

    @Test
    fun missingDataIsClampedToZero() {
        val week = RecapPeriods.currentWeek(now, es)

        assertEquals(0L, week.missingMinutes(120L))
        assertEquals(0, week.missingSongs(40))
        assertEquals(30L, week.missingMinutes(0L))
        assertEquals(5, week.missingSongs(0))
    }
}

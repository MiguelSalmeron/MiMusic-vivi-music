package com.music.vivi.ui.screens.wrapped

import com.music.vivi.db.entities.Event
import com.music.vivi.db.entities.EventWithSong
import com.music.vivi.db.entities.RecapRecordEntity
import com.music.vivi.db.entities.Song
import com.music.vivi.db.entities.SongEntity
import java.time.DayOfWeek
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
        // Always Monday, even for Locale.US (Sunday-first) and es-ES.
        val start = LocalDate.of(2026, 10, 25) // Sunday

        val usWeek = RecapPeriods.weekOf(start, now, us)
        val esWeek = RecapPeriods.weekOf(start, now, es)

        assertEquals(LocalDate.of(2026, 10, 19), usWeek.startDate)
        assertEquals(LocalDate.of(2026, 10, 19), esWeek.startDate)
        assertEquals("WEEK_2026-10-19", usWeek.key)
        assertEquals("WEEK_2026-10-19", esWeek.key)
        assertEquals(DayOfWeek.MONDAY, usWeek.firstDay)
        assertEquals(DayOfWeek.MONDAY, esWeek.firstDay)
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
        val july = LocalDateTime.of(2026, 7, 1, 0, 0)
        val first = RecapPeriods.fromKey("HALF_2026-H1", july)!!
        val second = RecapPeriods.fromKey("HALF_2026-H2", july)!!
        assertEquals(july, first.endExclusive)
        assertEquals(july, second.start)
        assertTrue(first.isClosed)
        assertFalse(second.isClosed)
        assertEquals(first.key, second.previous?.key)
        assertEquals("HALF_2025-H2", first.previous?.key)
    }

    @Test
    fun halfHelpersFollowTheCalendarSemester() {
        val spring = LocalDateTime.of(2026, 3, 10, 12, 0)
        val autumn = LocalDateTime.of(2026, 10, 25, 12, 0)

        assertEquals("HALF_2026-H1", RecapPeriods.currentHalf(spring).key)
        assertEquals("HALF_2025-H2", RecapPeriods.previousHalf(spring).key)
        assertEquals("HALF_2026-H2", RecapPeriods.currentHalf(autumn).key)
        assertEquals("HALF_2026-H1", RecapPeriods.previousHalf(autumn).key)
        assertTrue(RecapPeriods.previousHalf(autumn).isWrapped)
        assertTrue(RecapPeriods.previousHalf(autumn).isEligible(300, 25))
        assertFalse(RecapPeriods.currentHalf(autumn).isEligible(300, 25))
    }

    @Test
    fun yearClosesAtStartOfJanuary() {
        val december = LocalDateTime.of(2026, 12, 31, 23, 59)
        val january = LocalDateTime.of(2027, 1, 1, 0, 0)
        val current = RecapPeriods.fromKey("YEAR_2026", december)!!
        assertFalse(current.isClosed)
        assertFalse(current.isEligible(900, 50))
        assertTrue(RecapPeriods.closedCandidates(december, es).none { it.key == current.key })

        val closed = RecapPeriods.closedCandidates(january, es).single { it.key == current.key }
        assertTrue(closed.isClosed)
        assertEquals(january, closed.endExclusive)
        assertTrue(closed.isEligible(900, 50))
    }

    @Test
    fun legacyAllTimeLinkCoversTheHistoryAndStaysOpen() {
        val period = RecapPeriods.fromKey("ALL_TIME", now)!!

        assertEquals("ALL_TIME", period.key)
        assertEquals(LocalDate.of(1970, 1, 1).atStartOfDay(), period.start)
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
        assertNull(RecapPeriods.fromKey("MONTH_2026-13", now, es))
        assertNull(RecapPeriods.fromKey("SEASON_2026-Q5-N", now, es))
        assertNull(RecapPeriods.fromKey("HALF_2026-H3", now, es))
        assertNull(RecapPeriods.fromKey("nonsense", now, es))
    }

    @Test
    fun fromKeyKeepsArchivedWeekStartWhenLocaleChanges() {
        val archived = RecapPeriods.fromKey("WEEK_2026-10-19", now, us)

        assertEquals(LocalDate.of(2026, 10, 19), archived!!.start.toLocalDate())
    }

    @Test
    fun windowBoundsAreHalfOpenAndUseUtcWallClock() {
        val day = RecapPeriods.fromKey("DAY_2026-10-24", now)!!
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
        assertTrue("HALF_2026-H1" in keys)
        assertTrue("YEAR_2025" in keys)
        assertTrue("WEEK_2026-10-12" in keys)
        assertEquals(8, candidates.count { it is RecapPeriod.Week })
        assertEquals(2, candidates.count { it is RecapPeriod.Half })
        assertEquals(0, candidates.count { it is RecapPeriod.Season })
        assertEquals(12, candidates.count { it is RecapPeriod.Month })
        assertEquals(1, candidates.count { it is RecapPeriod.Year })
        assertTrue(candidates.all { it.isClosed && it.isEligible(it.minMinutes, it.minSongs) })
    }

    @Test
    fun latestClosedForHomeDoesNotFallBackAfterBeingOpened() {
        val january = LocalDateTime.of(2027, 1, 1, 0, 0)
        val first = EventWithSong(
            event = Event(songId = "song", timestamp = january.minusMonths(3), playTime = 200_000),
            song = Song(SongEntity(id = "song", title = "Song"), emptyList()),
        )
        val annualKey = "YEAR_2026"
        val preview = RecapRecordEntity(periodKey = annualKey, previewOpenedAt = january.minusDays(1))

        assertEquals(
            annualKey,
            RecapPeriods.latestClosedUnopened(listOf(preview), january, es, first)?.key,
        )
        assertNull(
            RecapPeriods.latestClosedUnopened(listOf(preview.copy(openedAt = january)), january, es, first),
        )
        assertNull(RecapPeriods.latestClosedUnopened(emptyList(), january, es, first.copy(
            event = first.event.copy(timestamp = january),
        )))
    }

    @Test
    fun thresholdsAndPlaylistLimitsFollowPeriodLength() {
        val day = RecapPeriods.fromKey("DAY_2026-10-25", now)!!
        val week = RecapPeriods.currentWeek(now, es)
        val month = RecapPeriods.currentMonth(now)
        val half = RecapPeriods.currentHalf(now)
        val year = RecapPeriod.Year(2025, now)

        assertEquals(10L, day.minMinutes)
        assertEquals(3, day.minSongs)
        assertEquals(30L, week.minMinutes)
        assertEquals(5, week.minSongs)
        assertEquals(120L, month.minMinutes)
        assertEquals(15, month.minSongs)
        assertEquals(300L, half.minMinutes)
        assertEquals(25, half.minSongs)
        assertEquals(600L, year.minMinutes)
        assertEquals(30, year.minSongs)

        assertEquals(10, day.maxPlaylistSongs)
        assertEquals(20, week.maxPlaylistSongs)
        assertEquals(30, month.maxPlaylistSongs)
        assertEquals(40, half.maxPlaylistSongs)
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

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import com.music.vivi.R
import com.music.vivi.db.entities.EventWithSong
import com.music.vivi.db.entities.RecapRecordEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Event timestamps are stored as a wall clock [LocalDateTime] interpreted in UTC
 * (see [com.music.vivi.db.Converters]). All Recap boundaries must use the same convention,
 * never [java.util.Calendar] or the default zone.
 */
fun Long.toWallClockLocalDateTime(): LocalDateTime =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneOffset.UTC)

fun LocalDateTime.toWallClockMillis(): Long =
    atZone(ZoneOffset.UTC).toInstant().toEpochMilli()

private const val DAY_MIN_MINUTES = 10L
private const val DAY_MIN_SONGS = 3
private const val DAY_PLAYLIST_LIMIT = 10

private const val WEEK_MIN_MINUTES = 30L
private const val WEEK_MIN_SONGS = 5
private const val WEEK_PLAYLIST_LIMIT = 20

private const val MONTH_MIN_MINUTES = 120L
private const val MONTH_MIN_SONGS = 15
private const val MONTH_PLAYLIST_LIMIT = 30

private const val LONG_MIN_MINUTES = 300L
private const val LONG_MIN_SONGS = 25
private const val LONG_PLAYLIST_LIMIT = 40

private const val YEAR_MIN_MINUTES = 600L
private const val YEAR_MIN_SONGS = 30
private const val YEAR_PLAYLIST_LIMIT = 50

enum class RecapHemisphere(val suffix: String) {
    NORTH("N"),
    SOUTH("S"),
    UNKNOWN("U"),
    ;

    companion object {
        private val southernCountries = setOf(
            "AR", "AU", "BO", "BR", "CL", "NZ", "PY", "PE", "UY", "ZA", "NA", "BW",
            "ZW", "ZM", "MZ", "MG", "MU", "RE", "NC", "FJ", "PG", "TL", "AQ", "GS",
            "TF", "ST", "AO", "LS", "SZ", "MW",
        )

        fun from(locale: Locale): RecapHemisphere {
            val country = locale.country.uppercase(Locale.ROOT)
            return when {
                country.isBlank() -> UNKNOWN
                country in southernCountries -> SOUTH
                else -> NORTH
            }
        }
    }
}

/**
 * A closed or in-progress Recap window. Windows are always `[start, endExclusive)`.
 */
sealed class RecapPeriod {
    abstract val key: String
    abstract val start: LocalDateTime
    abstract val endExclusive: LocalDateTime
    abstract val isClosed: Boolean

    open val minMinutes: Long get() = DAY_MIN_MINUTES
    open val minSongs: Int get() = DAY_MIN_SONGS
    open val maxPlaylistSongs: Int get() = DAY_PLAYLIST_LIMIT
    open val previous: RecapPeriod? get() = null

    /** Whether the listener profile slide is allowed for this period. */
    open val supportsProfile: Boolean get() = false

    val fromMillis: Long get() = start.toWallClockMillis()

    /** Value to pass to queries that use `timestamp < to`. */
    val toExclusiveMillis: Long get() = endExclusive.toWallClockMillis()

    /** Value to pass to legacy queries that use `timestamp <= to`. */
    val toInclusiveMillis: Long get() = toExclusiveMillis - 1

    open fun label(context: Context): String = key

    /** Stable playlist id: the same period always maps to the same local playlist. */
    val playlistId: String get() = "RECAP_$key"

    fun playlistName(context: Context): String = playlistNameFor(label(context))

    /** Pure variant used by tests and by callers that already resolved the label. */
    fun playlistNameFor(label: String): String = buildString {
        append("Recap · ")
        append(label)
    }

    fun missingMinutes(period: Long): Long = (minMinutes - period).coerceAtLeast(0)

    fun missingSongs(songs: Int): Int = (minSongs - songs).coerceAtLeast(0)

    data class Day(
        val date: LocalDate,
        val now: LocalDateTime,
    ) : RecapPeriod() {
        override val key: String get() = "DAY_$date"
        override val start: LocalDateTime get() = date.atStartOfDay()
        override val endExclusive: LocalDateTime get() = date.plusDays(1).atStartOfDay()
        override val isClosed: Boolean get() = date.isBefore(now.toLocalDate())
        override val minMinutes: Long get() = DAY_MIN_MINUTES
        override val minSongs: Int get() = DAY_MIN_SONGS
        override val maxPlaylistSongs: Int get() = DAY_PLAYLIST_LIMIT
        override val previous: RecapPeriod? get() = Day(date.minusDays(1), now)

        override fun label(context: Context): String {
            val today = now.toLocalDate()
            return when (date) {
                today -> context.getString(R.string.recap_today)
                today.minusDays(1) -> context.getString(R.string.recap_yesterday)
                else -> dayLabel(Locale.getDefault())
            }
        }

        fun dayLabel(locale: Locale): String =
            "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, locale)} ${date.year}"
    }

    data class Week(
        val startDate: LocalDate,
        val now: LocalDateTime,
        val firstDay: DayOfWeek,
    ) : RecapPeriod() {
        override val key: String get() = "WEEK_$startDate"
        override val start: LocalDateTime get() = startDate.atStartOfDay()
        override val endExclusive: LocalDateTime get() = startDate.plusWeeks(1).atStartOfDay()
        override val isClosed: Boolean get() = !now.isBefore(endExclusive)
        override val minMinutes: Long get() = WEEK_MIN_MINUTES
        override val minSongs: Int get() = WEEK_MIN_SONGS
        override val maxPlaylistSongs: Int get() = WEEK_PLAYLIST_LIMIT
        override val previous: RecapPeriod? get() = Week(startDate.minusWeeks(1), now, firstDay)

        override fun label(context: Context): String =
            weekLabel(context.resources.configuration.locales[0] ?: Locale.getDefault())

        /** Real dates, never week numbers. ASCII hyphen keeps the BBH fallback away. */
        fun weekLabel(locale: Locale): String {
            val first = startDate
            val last = endExclusive.minusDays(1).toLocalDate()
            val short = DateTimeFormatter.ofPattern("d MMM", locale)
            val shortWithYear = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
            return when {
                first.year != last.year -> "${shortWithYear.format(first)} - ${shortWithYear.format(last)}"
                first.month == last.month && first.year == last.year -> "${first.dayOfMonth} - ${short.format(last)}"
                else -> "${short.format(first)} - ${short.format(last)}"
            }
        }
    }

    data class Month(
        val year: Int,
        val month: Int,
        val now: LocalDateTime,
    ) : RecapPeriod() {
        override val key: String get() = "MONTH_$year-${month.toString().padStart(2, '0')}"
        override val start: LocalDateTime get() = LocalDate.of(year, month, 1).atStartOfDay()
        override val endExclusive: LocalDateTime get() = start.plusMonths(1)
        override val isClosed: Boolean get() = !now.isBefore(endExclusive)
        override val minMinutes: Long get() = MONTH_MIN_MINUTES
        override val minSongs: Int get() = MONTH_MIN_SONGS
        override val maxPlaylistSongs: Int get() = MONTH_PLAYLIST_LIMIT
        override val supportsProfile: Boolean get() = true

        override val previous: RecapPeriod?
            get() {
                val prev = start.minusMonths(1)
                return Month(prev.year, prev.monthValue, now)
            }

        override fun label(context: Context): String =
            monthLabel(context.resources.configuration.locales[0] ?: Locale.getDefault())

        fun monthLabel(locale: Locale): String {
            val name = start.month.getDisplayName(TextStyle.FULL, locale)
            val capitalized = name.replaceFirstChar { it.titlecase(locale) }
            return "$capitalized $year"
        }
    }

    data class Season(
        val year: Int,
        val quarter: Int,
        val hemisphere: RecapHemisphere,
        val now: LocalDateTime,
    ) : RecapPeriod() {
        override val key: String get() = "SEASON_$year-Q$quarter-${hemisphere.suffix}"
        override val start: LocalDateTime
            get() = LocalDate.of(year, (quarter - 1) * 3 + 1, 1).atStartOfDay()
        override val endExclusive: LocalDateTime get() = start.plusMonths(3)
        override val isClosed: Boolean get() = !now.isBefore(endExclusive)
        override val minMinutes: Long get() = LONG_MIN_MINUTES
        override val minSongs: Int get() = LONG_MIN_SONGS
        override val maxPlaylistSongs: Int get() = LONG_PLAYLIST_LIMIT
        override val supportsProfile: Boolean get() = true

        override val previous: RecapPeriod?
            get() = if (quarter == 1) {
                Season(year - 1, 4, hemisphere, now)
            } else {
                Season(year, quarter - 1, hemisphere, now)
            }

        override fun label(context: Context): String {
            val nameRes = seasonNameRes()
            val name = context.getString(nameRes)
            return context.getString(R.string.recap_season_label, name, year)
        }

        fun seasonNameRes(): Int = when (hemisphere) {
            RecapHemisphere.NORTH -> when (quarter) {
                1 -> R.string.recap_season_winter
                2 -> R.string.recap_season_spring
                3 -> R.string.recap_season_summer
                else -> R.string.recap_season_autumn
            }

            RecapHemisphere.SOUTH -> when (quarter) {
                1 -> R.string.recap_season_summer
                2 -> R.string.recap_season_autumn
                3 -> R.string.recap_season_winter
                else -> R.string.recap_season_spring
            }

            RecapHemisphere.UNKNOWN -> when (quarter) {
                1 -> R.string.recap_season_q1
                2 -> R.string.recap_season_q2
                3 -> R.string.recap_season_q3
                else -> R.string.recap_season_q4
            }
        }
    }

    data class Half(
        val year: Int,
        val half: Int,
        val now: LocalDateTime,
    ) : RecapPeriod() {
        override val key: String get() = "HALF_$year-H$half"
        override val start: LocalDateTime
            get() = LocalDate.of(year, if (half == 1) 1 else 7, 1).atStartOfDay()
        override val endExclusive: LocalDateTime get() = start.plusMonths(6)
        override val isClosed: Boolean get() = !now.isBefore(endExclusive)
        override val minMinutes: Long get() = LONG_MIN_MINUTES
        override val minSongs: Int get() = LONG_MIN_SONGS
        override val maxPlaylistSongs: Int get() = LONG_PLAYLIST_LIMIT
        override val supportsProfile: Boolean get() = true

        override val previous: RecapPeriod?
            get() = if (half == 1) Half(year - 1, 2, now) else Half(year, 1, now)

        override fun label(context: Context): String = context.getString(
            if (half == 1) R.string.recap_half_h1 else R.string.recap_half_h2,
            year,
        )
    }

    data class Year(
        val year: Int,
        val now: LocalDateTime,
    ) : RecapPeriod() {
        val isAvailable: Boolean
            get() = year < now.year || (year == now.year && now.monthValue >= 12)

        override val key: String get() = "YEAR_$year"
        override val start: LocalDateTime get() = LocalDate.of(year, 1, 1).atStartOfDay()
        override val endExclusive: LocalDateTime
            get() = if (year < now.year) LocalDate.of(year + 1, 1, 1).atStartOfDay() else now
        override val isClosed: Boolean get() = year < now.year
        override val minMinutes: Long get() = YEAR_MIN_MINUTES
        override val minSongs: Int get() = YEAR_MIN_SONGS
        override val maxPlaylistSongs: Int get() = YEAR_PLAYLIST_LIMIT
        override val supportsProfile: Boolean get() = true

        override val previous: RecapPeriod?
            get() = if (year > 1970) Year(year - 1, now) else null

        override fun label(context: Context): String = year.toString()
    }

    data class AllTime(
        val firstEvent: LocalDateTime?,
        val now: LocalDateTime,
    ) : RecapPeriod() {
        override val key: String get() = "ALL_TIME"
        override val start: LocalDateTime
            get() = firstEvent ?: LocalDate.of(1970, 1, 1).atStartOfDay()
        override val endExclusive: LocalDateTime get() = now
        override val isClosed: Boolean get() = false
        override val minMinutes: Long get() = YEAR_MIN_MINUTES
        override val minSongs: Int get() = YEAR_MIN_SONGS
        override val maxPlaylistSongs: Int get() = YEAR_PLAYLIST_LIMIT
        override val supportsProfile: Boolean get() = true
        override val previous: RecapPeriod? get() = null

        override fun label(context: Context): String = context.getString(R.string.recap_all_time)
    }
}

enum class RecapReadState {
    NEW,
    UNFINISHED,
    SEEN,
}

/**
 * Reading state of [period]. Preview marks are stored apart from the closed read, so opening a
 * period before it ends never consumes the "new" badge of the closed recap.
 */
fun RecapRecordEntity?.readState(period: RecapPeriod): RecapReadState {
    if (this == null) return RecapReadState.NEW
    return if (period.isClosed) {
        when {
            completedAt != null -> RecapReadState.SEEN
            openedAt != null -> RecapReadState.UNFINISHED
            else -> RecapReadState.NEW
        }
    } else {
        when {
            previewCompletedAt != null -> RecapReadState.SEEN
            previewOpenedAt != null -> RecapReadState.UNFINISHED
            else -> RecapReadState.NEW
        }
    }
}

object RecapPeriods {
    fun day(date: LocalDate, now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Day =
        RecapPeriod.Day(date, now)

    fun today(now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Day =
        RecapPeriod.Day(now.toLocalDate(), now)

    fun yesterday(now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Day =
        RecapPeriod.Day(now.toLocalDate().minusDays(1), now)

    fun firstDayOfWeek(locale: Locale): DayOfWeek =
        WeekFields.of(locale).firstDayOfWeek

    fun weekOf(date: LocalDate, now: LocalDateTime, locale: Locale): RecapPeriod.Week {
        val firstDay = firstDayOfWeek(locale)
        val start = date.with(TemporalAdjusters.previousOrSame(firstDay))
        return RecapPeriod.Week(start, now, firstDay)
    }

    fun currentWeek(now: LocalDateTime = LocalDateTime.now(), locale: Locale = Locale.getDefault()): RecapPeriod.Week =
        weekOf(now.toLocalDate(), now, locale)

    fun lastClosedWeek(now: LocalDateTime = LocalDateTime.now(), locale: Locale = Locale.getDefault()): RecapPeriod.Week {
        val current = currentWeek(now, locale)
        return if (current.isClosed) current else current.previous as RecapPeriod.Week
    }

    fun monthOf(year: Int, month: Int, now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Month =
        RecapPeriod.Month(year, month, now)

    fun currentMonth(now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Month =
        RecapPeriod.Month(now.year, now.monthValue, now)

    fun previousMonth(now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Month {
        val prev = now.toLocalDate().withDayOfMonth(1).minusMonths(1)
        return RecapPeriod.Month(prev.year, prev.monthValue, now)
    }

    fun seasonOf(
        year: Int,
        quarter: Int,
        hemisphere: RecapHemisphere,
        now: LocalDateTime = LocalDateTime.now(),
    ): RecapPeriod.Season = RecapPeriod.Season(year, quarter, hemisphere, now)

    fun currentSeason(now: LocalDateTime = LocalDateTime.now(), locale: Locale = Locale.getDefault()): RecapPeriod.Season {
        val quarter = ((now.monthValue - 1) / 3) + 1
        return RecapPeriod.Season(now.year, quarter, RecapHemisphere.from(locale), now)
    }

    fun previousSeason(now: LocalDateTime = LocalDateTime.now(), locale: Locale = Locale.getDefault()): RecapPeriod.Season {
        val current = currentSeason(now, locale)
        return RecapPeriod.Season(
            if (current.quarter == 1) current.year - 1 else current.year,
            if (current.quarter == 1) 4 else current.quarter - 1,
            current.hemisphere,
            now,
        )
    }

    fun currentHalf(now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Half =
        RecapPeriod.Half(now.year, if (now.monthValue <= 6) 1 else 2, now)

    fun previousHalf(now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Half {
        val current = currentHalf(now)
        return if (current.half == 1) {
            RecapPeriod.Half(current.year - 1, 2, now)
        } else {
            RecapPeriod.Half(current.year, 1, now)
        }
    }

    /** Only offered from December 1st onwards. */
    fun year(year: Int, now: LocalDateTime = LocalDateTime.now()): RecapPeriod.Year? =
        RecapPeriod.Year(year, now).takeIf { it.isAvailable }

    fun allTime(firstEvent: LocalDateTime? = null, now: LocalDateTime = LocalDateTime.now()): RecapPeriod.AllTime =
        RecapPeriod.AllTime(firstEvent, now)

    fun fromKey(
        key: String,
        now: LocalDateTime = LocalDateTime.now(),
        locale: Locale = Locale.getDefault(),
    ): RecapPeriod? {
        return try {
            when {
                key == "ALL_TIME" -> RecapPeriod.AllTime(null, now)
                key.startsWith("DAY_") -> {
                    val date = LocalDate.parse(key.removePrefix("DAY_"))
                    RecapPeriod.Day(date, now)
                }

                key.startsWith("WEEK_") -> {
                    val date = LocalDate.parse(key.removePrefix("WEEK_"))
                    RecapPeriod.Week(date, now, firstDayOfWeek(locale))
                }

                key.startsWith("MONTH_") -> {
                    val parts = key.removePrefix("MONTH_").split("-")
                    RecapPeriod.Month(parts[0].toInt(), parts[1].toInt(), now)
                }

                key.startsWith("SEASON_") -> {
                    val body = key.removePrefix("SEASON_")
                    val parts = body.split("-")
                    val year = parts[0].toInt()
                    val quarter = parts[1].removePrefix("Q").toInt()
                    val hemisphere = RecapHemisphere.entries
                        .firstOrNull { it.suffix == parts[2] } ?: RecapHemisphere.UNKNOWN
                    RecapPeriod.Season(year, quarter, hemisphere, now)
                }

                key.startsWith("HALF_") -> {
                    val parts = key.removePrefix("HALF_").split("-")
                    RecapPeriod.Half(parts[0].toInt(), parts[1].removePrefix("H").toInt(), now)
                }

                key.startsWith("YEAR_") -> RecapPeriod.Year(key.removePrefix("YEAR_").toInt(), now)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Closed periods offered by the Hub archive. Weeks are limited to the last 8 so the
     * archive never queries a full year of weeks at once.
     */
    fun closedCandidates(
        now: LocalDateTime = LocalDateTime.now(),
        locale: Locale = Locale.getDefault(),
        yearsBack: Int = 3,
    ): List<RecapPeriod> = buildList {
        var month = previousMonth(now)
        repeat(yearsBack * 12) {
            add(month)
            month = month.previous as RecapPeriod.Month
        }

        var season = previousSeason(now, locale)
        repeat(yearsBack * 4) {
            add(season)
            season = season.previous as RecapPeriod.Season
        }

        var half = previousHalf(now)
        repeat(yearsBack * 2) {
            add(half)
            half = half.previous as RecapPeriod.Half
        }

        for (y in now.year downTo (now.year - yearsBack)) {
            val candidate = RecapPeriod.Year(y, now)
            if (candidate.isClosed) add(candidate)
        }

        var week = lastClosedWeek(now, locale)
        repeat(8) {
            add(week)
            week = week.previous as RecapPeriod.Week
        }
    }

    /**
     * Latest closed period the user has never opened. Used by the Home card.
     */
    fun latestClosedUnopened(
        records: List<RecapRecordEntity>,
        now: LocalDateTime = LocalDateTime.now(),
        locale: Locale = Locale.getDefault(),
        firstEvent: EventWithSong? = null,
    ): RecapPeriod? {
        val firstEventTime = firstEvent?.event?.timestamp ?: return null
        val openedKeys = records.filter { it.openedAt != null }.map { it.periodKey }.toSet()
        val candidates = buildList {
            addAll(listOf(previousMonth(now), previousHalf(now), previousSeason(now, locale)))
            add(lastClosedWeek(now, locale))
            val prevYear = RecapPeriod.Year(now.year - 1, now)
            if (prevYear.isClosed) add(prevYear)
        }

        // Newest first: a closed week is the most frequent recap, months/halves come next.
        val ordered = candidates.sortedByDescending { it.endExclusive }
        return ordered.firstOrNull {
            it.isClosed && it.key !in openedKeys && it.endExclusive.isAfter(firstEventTime)
        }
    }
}

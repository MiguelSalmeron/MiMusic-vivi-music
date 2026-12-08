/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import com.music.vivi.R
import kotlin.math.abs

enum class RecapSlideType {
    WELCOME,
    MINUTES,
    TOTAL_SONGS,
    TOP_SONG,
    TOP5_SONGS,
    TOTAL_ALBUMS,
    TOP_ALBUM,
    TOP5_ALBUMS,
    TOTAL_ARTISTS,
    TOP_ARTIST,
    TOP5_ARTISTS,
    TOP_PLAYLIST,
    COMPARISON,
    PROFILE,
    SURPRISE,
    PLAYLIST,
    SUMMARY,
}

data class RecapComparison(
    val deltaMinutes: Long,
    val percent: Double,
    val isUp: Boolean,
)

enum class ListenerProfileKind {
    LATE_NIGHT,
    ALBUMS,
    REPEATER,
    EXPLORER,
    DEVOTED,
    CURIOUS,
}

data class ListenerProfile(
    val kind: ListenerProfileKind,
    val metric: Long,
) {
    val titleRes: Int
        get() = when (kind) {
            ListenerProfileKind.LATE_NIGHT -> R.string.recap_profile_late_night
            ListenerProfileKind.ALBUMS -> R.string.recap_profile_albums
            ListenerProfileKind.REPEATER -> R.string.recap_profile_repeater
            ListenerProfileKind.EXPLORER -> R.string.recap_profile_explorer
            ListenerProfileKind.DEVOTED -> R.string.recap_profile_devoted
            ListenerProfileKind.CURIOUS -> R.string.recap_profile_curious
        }

    val descriptionRes: Int
        get() = when (kind) {
            ListenerProfileKind.LATE_NIGHT -> R.string.recap_profile_late_night_desc
            ListenerProfileKind.ALBUMS -> R.string.recap_profile_albums_desc
            ListenerProfileKind.REPEATER -> R.string.recap_profile_repeater_desc
            ListenerProfileKind.EXPLORER -> R.string.recap_profile_explorer_desc
            ListenerProfileKind.DEVOTED -> R.string.recap_profile_devoted_desc
            ListenerProfileKind.CURIOUS -> R.string.recap_profile_curious_desc
        }

    /** Percent metrics are rendered as `NN%`; counts are rendered as plain numbers. */
    val isPercent: Boolean
        get() = kind == ListenerProfileKind.LATE_NIGHT ||
            kind == ListenerProfileKind.ALBUMS ||
            kind == ListenerProfileKind.DEVOTED
}

sealed class SurpriseFact {
    data class MostMusicalDay(val dayLabel: String, val minutes: Long) : SurpriseFact()
    data class MostRepeatedSong(val title: String, val plays: Int) : SurpriseFact()
}

data class ListenerProfileStats(
    val totalPlayTime: Long = 0,
    val lateNightPlayTime: Long = 0,
    val topAlbumTime: Long = 0,
    val topArtistTime: Long = 0,
    val topSongTime: Long = 0,
    val topSongPlays: Int = 0,
    val uniqueSongCount: Int = 0,
    val uniqueArtistCount: Int = 0,
    val totalPlays: Int = 0,
)

data class RecapSlideInput(
    val topSongCount: Int = 0,
    val hasAlbum: Boolean = false,
    val topAlbumCount: Int = 0,
    val hasArtist: Boolean = false,
    val topArtistCount: Int = 0,
    val uniqueSongCount: Int = 0,
    val uniqueAlbumCount: Int = 0,
    val uniqueArtistCount: Int = 0,
    val hasTopPlaylist: Boolean = false,
)

object RecapSlides {
    private val narrativeOrder = listOf(
        RecapSlideType.WELCOME,
        RecapSlideType.MINUTES,
        RecapSlideType.TOTAL_SONGS,
        RecapSlideType.TOTAL_ALBUMS,
        RecapSlideType.TOTAL_ARTISTS,
        RecapSlideType.TOP_SONG,
        RecapSlideType.TOP5_SONGS,
        RecapSlideType.TOP_ALBUM,
        RecapSlideType.TOP5_ALBUMS,
        RecapSlideType.TOP_ARTIST,
        RecapSlideType.TOP5_ARTISTS,
        RecapSlideType.TOP_PLAYLIST,
        RecapSlideType.COMPARISON,
        RecapSlideType.PROFILE,
        RecapSlideType.SURPRISE,
        RecapSlideType.PLAYLIST,
        RecapSlideType.SUMMARY,
    )

    const val MAX_SLIDES = 10
    const val MIN_SLIDES = 6
    const val MAX_WEEK_SLIDES = 6
    const val MAX_MONTH_SLIDES = 8

    fun build(
        period: RecapPeriod,
        input: RecapSlideInput,
        comparison: RecapComparison? = null,
        profile: ListenerProfile? = null,
        surprise: SurpriseFact? = null,
    ): List<RecapSlideType> {
        return when (period) {
            is RecapPeriod.Week -> buildWeekly(input)
            is RecapPeriod.Month -> buildMonthly(input, comparison)
            else -> buildGeneral(period, input, comparison, profile, surprise)
        }
    }

    private fun buildWeekly(input: RecapSlideInput): List<RecapSlideType> = buildList {
        add(RecapSlideType.WELCOME)
        add(RecapSlideType.MINUTES)
        if (input.topSongCount > 0) add(RecapSlideType.TOP_SONG)
        if (input.topArtistCount >= 3) {
            add(RecapSlideType.TOP5_ARTISTS)
        } else if (input.hasArtist) {
            add(RecapSlideType.TOP_ARTIST)
        }
        if (input.hasTopPlaylist) {
            add(RecapSlideType.TOP_PLAYLIST)
        }
        add(RecapSlideType.SUMMARY)
    }.distinct().sortedBy { narrativeOrder.indexOf(it) }.take(MAX_WEEK_SLIDES)

    private fun buildMonthly(
        input: RecapSlideInput,
        comparison: RecapComparison?,
    ): List<RecapSlideType> = buildList {
        add(RecapSlideType.WELCOME)
        add(RecapSlideType.MINUTES)
        if (input.topSongCount > 0) add(RecapSlideType.TOP_SONG)
        if (input.topSongCount >= 3) add(RecapSlideType.TOP5_SONGS)
        if (input.topArtistCount >= 3) {
            add(RecapSlideType.TOP5_ARTISTS)
        } else if (input.hasArtist) {
            add(RecapSlideType.TOP_ARTIST)
        }
        if (input.hasTopPlaylist) add(RecapSlideType.TOP_PLAYLIST)
        if (comparison != null) add(RecapSlideType.COMPARISON)
        add(RecapSlideType.SUMMARY)
    }.distinct().sortedBy { narrativeOrder.indexOf(it) }.take(MAX_MONTH_SLIDES)

    private fun buildGeneral(
        period: RecapPeriod,
        input: RecapSlideInput,
        comparison: RecapComparison?,
        profile: ListenerProfile?,
        surprise: SurpriseFact?,
    ): List<RecapSlideType> {
        val mandatory = listOf(
            RecapSlideType.WELCOME,
            RecapSlideType.MINUTES,
            RecapSlideType.TOP_SONG,
            RecapSlideType.SUMMARY,
        )

        val optionals = buildList {
            if (input.topSongCount >= 3) add(RecapSlideType.TOP5_SONGS)
            if (input.hasAlbum) add(RecapSlideType.TOP_ALBUM)
            if (input.hasArtist) add(RecapSlideType.TOP_ARTIST)
            if (input.hasTopPlaylist) add(RecapSlideType.TOP_PLAYLIST)
            if (input.topSongCount > 0) add(RecapSlideType.PLAYLIST)
            if (period.supportsProfile && profile != null) add(RecapSlideType.PROFILE)
            if (comparison != null) add(RecapSlideType.COMPARISON)
            if (input.topAlbumCount >= 3) add(RecapSlideType.TOP5_ALBUMS)
            if (input.topArtistCount >= 3) add(RecapSlideType.TOP5_ARTISTS)
            if (surprise != null) add(RecapSlideType.SURPRISE)
            if (input.uniqueSongCount > 0) add(RecapSlideType.TOTAL_SONGS)
            if (input.uniqueAlbumCount > 0) add(RecapSlideType.TOTAL_ALBUMS)
            if (input.uniqueArtistCount > 0) add(RecapSlideType.TOTAL_ARTISTS)
        }

        val selected = (mandatory + optionals.take(MAX_SLIDES - mandatory.size)).toMutableList()

        if (selected.size < MIN_SLIDES) {
            listOf(
                RecapSlideType.TOTAL_SONGS,
                RecapSlideType.TOTAL_ALBUMS,
                RecapSlideType.TOTAL_ARTISTS,
            ).filter { it in optionals && it !in selected }
                .forEach { if (selected.size < MIN_SLIDES) selected.add(it) }
        }

        return selected
            .distinct()
            .sortedBy { narrativeOrder.indexOf(it) }
    }
}

/**
 * Comparison is only shown when the previous period is closed, meets its own threshold and
 * the change is meaningful in both absolute and relative terms.
 */
fun buildRecapComparison(
    currentMinutes: Long,
    previousMinutes: Long?,
    previousClosed: Boolean,
    previousMeetsThreshold: Boolean,
): RecapComparison? {
    if (previousMinutes == null || previousMinutes <= 0) return null
    if (!previousClosed || !previousMeetsThreshold) return null

    val delta = currentMinutes - previousMinutes
    val percent = delta * 100.0 / previousMinutes
    if (abs(delta) < 15) return null
    if (abs(percent) < 10.0) return null

    return RecapComparison(
        deltaMinutes = delta,
        percent = abs(percent),
        isUp = delta > 0,
    )
}

fun computeListenerProfile(stats: ListenerProfileStats): ListenerProfile? {
    if (stats.totalPlayTime <= 0) return null
    val total = stats.totalPlayTime.toDouble()

    val lateNightShare = stats.lateNightPlayTime / total
    if (lateNightShare >= 0.40) {
        return ListenerProfile(ListenerProfileKind.LATE_NIGHT, (lateNightShare * 100).toLong())
    }

    val albumShare = stats.topAlbumTime / total
    if (albumShare >= 0.50) {
        return ListenerProfile(ListenerProfileKind.ALBUMS, (albumShare * 100).toLong())
    }

    val songShare = stats.topSongTime / total
    if (stats.topSongPlays >= 10 || songShare >= 0.25) {
        return ListenerProfile(ListenerProfileKind.REPEATER, stats.topSongPlays.toLong())
    }

    val explorer = if (stats.totalPlays > 0) {
        stats.uniqueSongCount >= 0.70 * stats.totalPlays
    } else {
        stats.uniqueSongCount >= 30
    }
    if (explorer) {
        return ListenerProfile(ListenerProfileKind.EXPLORER, stats.uniqueSongCount.toLong())
    }

    val artistShare = stats.topArtistTime / total
    if (artistShare >= 0.40) {
        return ListenerProfile(ListenerProfileKind.DEVOTED, (artistShare * 100).toLong())
    }

    return ListenerProfile(ListenerProfileKind.CURIOUS, stats.uniqueArtistCount.toLong())
}

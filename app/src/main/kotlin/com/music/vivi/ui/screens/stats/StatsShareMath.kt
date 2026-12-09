/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.stats

import com.music.vivi.db.entities.PlayTimeByDay
import com.music.vivi.db.entities.PlayTimeByHour
import java.time.LocalDate
import kotlin.math.roundToInt

enum class ListeningUnit { HOURS, MINUTES }

data class ListeningFigure(
    val value: String,
    val unit: ListeningUnit,
    val remainderMinutes: Int,
) {
    val showRemainder: Boolean
        get() = unit == ListeningUnit.HOURS &&
            remainderMinutes > 0 &&
            (value.toLongOrNull() ?: 0L) < 48L
}

enum class StatsShareDesign { TIME, PROFILE, SONG, ARTIST, LINEUP }

data class PeakListeningWindow(
    val startHour: Int,
    val endHour: Int,
    val sharePercent: Int,
)

data class StatsShareLine(
    val title: String,
    val detail: String,
    val artUrl: String?,
)

data class StatsShareModel(
    val periodLabel: String,
    val figureValue: String,
    val figureUnit: String,
    val figureExtra: String?,
    val songsCount: String,
    val songsLabel: String,
    val artistsCount: String,
    val artistsLabel: String,
    val albumsCount: String,
    val albumsLabel: String,
    val songTitle: String?,
    val songArtist: String?,
    val songDetail: String?,
    val songArtUrl: String?,
    val artistName: String?,
    val artistDetail: String?,
    val artistArtUrl: String?,
    val lineup: List<StatsShareLine>,
    val profileTitle: String? = null,
    val profileMetric: String? = null,
    val profileDescription: String? = null,
    val profilePeakWindow: String? = null,
    val profilePeakShare: String? = null,
    val profileBestDay: String? = null,
    val profileFootprint: String? = null,
)

fun listeningFigure(playTimeMs: Long): ListeningFigure {
    val totalMinutes = when {
        playTimeMs <= 0L -> 0L
        playTimeMs < 60_000L -> 1L
        else -> playTimeMs / 60_000L
    }
    val hours = totalMinutes / 60L
    return if (hours >= 1L) {
        ListeningFigure(hours.toString(), ListeningUnit.HOURS, (totalMinutes % 60L).toInt())
    } else {
        ListeningFigure(totalMinutes.toString(), ListeningUnit.MINUTES, 0)
    }
}

fun shareDesigns(
    hasListening: Boolean,
    hasProfile: Boolean = false,
    hasSong: Boolean,
    hasArtist: Boolean,
    lineupCount: Int,
): List<StatsShareDesign> = buildList {
    if (hasListening) add(StatsShareDesign.TIME)
    if (hasProfile) add(StatsShareDesign.PROFILE)
    if (hasSong) add(StatsShareDesign.SONG)
    if (hasArtist) add(StatsShareDesign.ARTIST)
    if (lineupCount >= 2) add(StatsShareDesign.LINEUP)
}

fun computePeakWindow(
    hourly: List<PlayTimeByHour>,
    totalPlayTimeMs: Long,
): PeakListeningWindow? {
    if (totalPlayTimeMs <= 0L || hourly.isEmpty()) return null
    val buckets = LongArray(24)
    for (entry in hourly) {
        if (entry.hour in 0..23 && entry.playTime > 0L) {
            buckets[entry.hour] += entry.playTime
        }
    }
    var bestStart = 0
    var bestSum = 0L
    for (start in 0 until 24) {
        val windowSum = buckets[start] + buckets[(start + 1) % 24] + buckets[(start + 2) % 24]
        if (windowSum > bestSum) {
            bestSum = windowSum
            bestStart = start
        }
    }
    if (bestSum <= 0L) return null
    val sharePercent = ((bestSum.toDouble() * 100.0) / totalPlayTimeMs.toDouble())
        .roundToInt()
        .coerceIn(1, 100)
    return PeakListeningWindow(
        startHour = bestStart,
        endHour = (bestStart + 3) % 24,
        sharePercent = sharePercent,
    )
}

fun formatPeakWindow(window: PeakListeningWindow, is24Hour: Boolean): String =
    "${formatHourMark(window.startHour, is24Hour)} – ${formatHourMark(window.endHour, is24Hour)}"

private fun formatHourMark(hour: Int, is24Hour: Boolean): String {
    val h = ((hour % 24) + 24) % 24
    if (is24Hour) {
        return "%02d:00".format(h)
    }
    val period = if (h < 12) "AM" else "PM"
    val h12 = when (h % 12) {
        0 -> 12
        else -> h % 12
    }
    return "$h12 $period"
}

fun bestMusicalDay(daily: List<PlayTimeByDay>): Pair<LocalDate, Long>? {
    if (daily.isEmpty()) return null
    var bestDate: LocalDate? = null
    var bestPlayTimeMs = 0L
    for (entry in daily) {
        if (entry.playTime < 60_000L || entry.playTime <= bestPlayTimeMs) continue
        val parsed = runCatching { LocalDate.parse(entry.day) }.getOrNull() ?: continue
        bestDate = parsed
        bestPlayTimeMs = entry.playTime
    }
    val resolvedDate = bestDate ?: return null
    return resolvedDate to (bestPlayTimeMs / 60_000L)
}

fun mixColor(from: Int, to: Int, amount: Float): Int {
    val t = amount.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val start = (from shr shift) and 0xFF
        val end = (to shr shift) and 0xFF
        return (start + (end - start) * t).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

fun withAlpha(color: Int, alpha: Int): Int =
    (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

fun posterColors(accent: Int?): Pair<Int, Int> {
    val seed = accent ?: 0xFF6A2A8C.toInt()
    val lifted = mixColor(seed, 0xFF6A2A8C.toInt(), 0.35f)
    val top = mixColor(lifted, 0xFF140814.toInt(), 0.42f)
    val bottom = mixColor(lifted, 0xFF07060C.toInt(), 0.78f)
    return top to bottom
}

fun channelSum(color: Int): Int =
    ((color shr 16) and 0xFF) + ((color shr 8) and 0xFF) + (color and 0xFF)

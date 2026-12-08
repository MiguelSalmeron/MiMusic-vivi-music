/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.stats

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

enum class StatsShareDesign { TIME, SONG, ARTIST, LINEUP }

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
    hasSong: Boolean,
    hasArtist: Boolean,
    lineupCount: Int,
): List<StatsShareDesign> = buildList {
    if (hasListening) add(StatsShareDesign.TIME)
    if (hasSong) add(StatsShareDesign.SONG)
    if (hasArtist) add(StatsShareDesign.ARTIST)
    if (lineupCount >= 2) add(StatsShareDesign.LINEUP)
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

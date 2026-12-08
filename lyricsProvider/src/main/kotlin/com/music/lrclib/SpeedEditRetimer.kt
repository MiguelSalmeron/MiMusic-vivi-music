package com.music.lrclib

import com.music.lrclib.models.Track
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Port of ytm-rs's `SpeedEdit` original-retimed lyrics resolver:
 * strips `(slowed)`, `(super slowed)`, `(daycore)`, `(sped up)`, `(nightcore)` markers,
 * fetches original synced lyrics from LRCLib, validates `duration / originalDuration`,
 * and scales all line/word timestamps proportionally.
 */
object SpeedEditRetimer {

    enum class SpeedEditKind {
        SLOWED,
        SPED_UP,
    }

    data class SpeedEditMatch(
        val originalTitle: String,
        val kind: SpeedEditKind,
    )

    private val bracketPairs = listOf(
        '(' to ')', '[' to ']', '{' to '}', '<' to '>',
        '（' to '）', '［' to '］', '｛' to '｝', '＜' to '＞',
        '【' to '】', '「' to '」', '『' to '』', '〈' to '〉', '《' to '》',
        '〔' to '〕', '⟨' to '⟩',
    )

    private val dashSeparators = listOf("-", "–", "—")

    private val lrcStampRegex = Regex("""\[(\d{1,3}):(\d{2})\.(\d{2,3})]""")
    private val inlineWordStampRegex = Regex("""<(\d{1,3}):(\d{2})\.(\d{2,3})>""")
    private val endTagRegex = Regex("""^<end:(\d+)>$""")

    internal fun normalizeWhitespace(name: String): String {
        val nfkc = Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return nfkc.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }

    internal fun parseMarker(marker: String): SpeedEditKind? {
        val cleaned = normalizeWhitespace(marker.replace('-', ' '))
        val plusIdx = cleaned.indexOf('+')
        val core = if (plusIdx >= 0 && cleaned.substring(plusIdx + 1).trim() == "reverb") {
            cleaned.substring(0, plusIdx).trim()
        } else {
            cleaned
        }
        return when (core) {
            "slowed down", "slowed", "super slowed", "ultra slowed", "daycore" -> SpeedEditKind.SLOWED
            "sped up", "speed up", "nightcore" -> SpeedEditKind.SPED_UP
            else -> null
        }
    }

    fun validRatio(kind: SpeedEditKind, currentDurationSec: Double, originalDurationSec: Double): Double? {
        if (currentDurationSec <= 0.0 || originalDurationSec <= 0.0) return null
        val ratio = currentDurationSec / originalDurationSec
        val valid = when (kind) {
            SpeedEditKind.SLOWED -> ratio in 1.02..2.0
            SpeedEditKind.SPED_UP -> ratio in 0.50..0.98
        }
        return ratio.takeIf { valid }
    }

    fun detectSpeedEdit(title: String): SpeedEditMatch? {
        if (title.isBlank()) return null

        // Check bracketed markers anywhere in title
        for (i in title.indices) {
            val openChar = title[i]
            val closeChar = bracketPairs.firstOrNull { it.first == openChar }?.second ?: continue
            val closeIdx = title.indexOf(closeChar, startIndex = i + 1)
            if (closeIdx <= i + 1) continue
            val marker = title.substring(i + 1, closeIdx)
            val kind = parseMarker(marker) ?: continue
            val before = title.substring(0, i).trim()
            val after = title.substring(closeIdx + 1).trim()
            val original = listOf(before, after).filter { it.isNotEmpty() }.joinToString(" ")
            if (original.isNotEmpty()) {
                return SpeedEditMatch(originalTitle = original, kind = kind)
            }
        }

        // Check dash-separated markers ("Title - Slowed" or "Slowed - Title")
        for (i in title.indices) {
            val ch = title[i].toString()
            if (ch !in dashSeparators) continue
            val lead = title.substring(0, i).trim()
            val tail = title.substring(i + 1).trim()
            if (lead.isEmpty() || tail.isEmpty()) continue
            parseMarker(lead)?.let { return SpeedEditMatch(originalTitle = tail, kind = it) }
            parseMarker(tail)?.let { return SpeedEditMatch(originalTitle = lead, kind = it) }
        }

        return null
    }

    private fun parseStampToMs(minStr: String, secStr: String, fracStr: String): Long {
        val min = minStr.toLongOrNull() ?: 0L
        val sec = secStr.toLongOrNull() ?: 0L
        val frac = fracStr.toLongOrNull() ?: 0L
        val msPart = when (fracStr.length) {
            2 -> frac * 10L
            else -> frac
        }
        return min * 60_000L + sec * 1_000L + msPart
    }

    private fun formatMsBracketed(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val minutes = clamped / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val centis = (clamped % 1_000L) / 10L
        return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
    }

    private fun formatMsAngle(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val minutes = clamped / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val centis = (clamped % 1_000L) / 10L
        return String.format(Locale.US, "<%02d:%02d.%02d>", minutes, seconds, centis)
    }

    fun scaleLrcTimestamps(lrc: String, ratio: Double): String {
        if (lrc.isBlank() || ratio <= 0.0) return lrc
        return lrc.lines().joinToString("\n") { line ->
            val trimmed = line.trim()
            val endMatch = endTagRegex.matchEntire(trimmed)
            if (endMatch != null) {
                val oldEnd = endMatch.groupValues[1].toLongOrNull() ?: 0L
                val newEnd = (oldEnd * ratio).roundToLong()
                return@joinToString "<end:$newEnd>"
            }
            if (trimmed.startsWith("<") && trimmed.endsWith(">") &&
                !trimmed.startsWith("<tr:") && !trimmed.startsWith("<rm:") &&
                trimmed.count { it == ':' } >= 2
            ) {
                val inner = trimmed.removeSurrounding("<", ">")
                val scaledWords = inner.split("|").joinToString("|") { wordData ->
                    val lastColon = wordData.lastIndexOf(':')
                    val secondLastColon = if (lastColon > 0) wordData.lastIndexOf(':', lastColon - 1) else -1
                    if (lastColon > 0 && secondLastColon > 0) {
                        val wordText = wordData.substring(0, secondLastColon)
                        val s = wordData.substring(secondLastColon + 1, lastColon).toDoubleOrNull()
                        val e = wordData.substring(lastColon + 1).toDoubleOrNull()
                        if (s != null && e != null) {
                            "$wordText:${s * ratio}:${e * ratio}"
                        } else {
                            wordData
                        }
                    } else {
                        wordData
                    }
                }
                return@joinToString "<$scaledWords>"
            }
            var updated = lrcStampRegex.replace(line) { m ->
                val ms = parseStampToMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                formatMsBracketed((ms * ratio).roundToLong())
            }
            updated = inlineWordStampRegex.replace(updated) { m ->
                val ms = parseStampToMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                formatMsAngle((ms * ratio).roundToLong())
            }
            updated
        }
    }

    internal fun selectOriginalSyncedLyrics(
        hits: List<Track>,
        originalTitle: String,
        artist: String,
        kind: SpeedEditKind,
        currentDurationSec: Double,
    ): String? {
        val normTitle = normalizeWhitespace(originalTitle)
        val normArtist = normalizeWhitespace(artist)
        val candidates = hits.filter { track ->
            track.duration > 0.0 &&
                !track.syncedLyrics.isNullOrBlank() &&
                normalizeWhitespace(track.trackName) == normTitle &&
                normalizeWhitespace(track.artistName) == normArtist &&
                validRatio(kind, currentDurationSec, track.duration) != null
        }
        if (candidates.isEmpty()) return null

        // Most uploads within 1s of the same length, then first in search order
        var bestCentre = candidates[0].duration
        var bestCount = -1
        for (candidate in candidates) {
            val count = candidates.count { abs(it.duration - candidate.duration) <= 1.0 }
            if (count > bestCount) {
                bestCount = count
                bestCentre = candidate.duration
            }
        }
        val chosen = candidates.firstOrNull { abs(it.duration - bestCentre) <= 1.0 } ?: candidates.first()
        val ratio = validRatio(kind, currentDurationSec, chosen.duration) ?: return null
        val synced = chosen.syncedLyrics ?: return null
        return scaleLrcTimestamps(synced, ratio)
    }

    suspend fun getRetimedLyrics(
        title: String,
        artist: String,
        durationSec: Int,
    ): Result<String> = runCatching {
        if (durationSec <= 0 || artist.isBlank()) {
            throw IllegalStateException("Lyrics unavailable")
        }
        val match = detectSpeedEdit(title)
            ?: throw IllegalStateException("Not a speed edit")
        val primaryArtist = artist.split(
            Regex("""\s*(?:,|&|/| x | feat\.? | ft\.? | featuring )\s*""", RegexOption.IGNORE_CASE),
            limit = 2,
        ).firstOrNull()?.trim().orEmpty()
        if (primaryArtist.isEmpty()) throw IllegalStateException("Lyrics unavailable")

        val hits = LrcLib.lyrics(artist = primaryArtist, title = match.originalTitle).getOrThrow()
        selectOriginalSyncedLyrics(
            hits = hits,
            originalTitle = match.originalTitle,
            artist = primaryArtist,
            kind = match.kind,
            currentDurationSec = durationSec.toDouble(),
        ) ?: throw IllegalStateException("Lyrics unavailable")
    }
}

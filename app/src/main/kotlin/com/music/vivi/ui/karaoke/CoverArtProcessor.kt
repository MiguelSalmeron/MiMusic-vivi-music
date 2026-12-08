/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.karaoke

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * Port of `ytm-rs/src/art.rs` (Kawarp album-art processing):
 * 1. Center square-crops and scales art to 64x64.
 * 2. Scores vividness across 12 hue bins (30 deg each) with greyscale guard.
 * 3. Pulls near-black pixels toward a bounded-luma accent (`TINT=0.45`, `TINT_LUMA=110`).
 * 4. Runs 3 separable box-blur passes (`r=6`) for smooth backdrop gradients.
 */
object CoverArtProcessor {

    const val TEXTURE_SIZE = 64
    private const val TINT = 0.45f
    private const val TINT_LUMA = 110f
    private const val VIVID_SCORE = 0.05f
    private const val VIVID_SHARE = 0.015f
    private const val HUE_BINS = 12
    private const val ACCENT_LUMA = 90f
    private const val GREYSCALE = 0.05f
    private const val READABLE_KNEE = 0.20f
    private const val READABLE_CAP = 0.30f

    val DEFAULT_ORANGE_ACCENT = Color(0xFFFF931F)

    data class ProcessedCoverArt(
        val warpBitmap: Bitmap,
        val accentColor: Color,
        val dimFactor: Float,
        val avgLuma: Float,
    )

    private data class CoverLook(
        val rawAccentR: Float,
        val rawAccentG: Float,
        val rawAccentB: Float,
        val colourfulness: Float,
    )

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun readableDim(shownBrightness: Float): Float {
        if (!shownBrightness.isFinite() || shownBrightness <= READABLE_KNEE) return 1f
        val room = READABLE_CAP - READABLE_KNEE
        val eased = READABLE_KNEE + room * (1f - exp(-(shownBrightness - READABLE_KNEE) / room))
        return (eased / shownBrightness).coerceIn(0.25f, 1f)
    }

    fun createIdleArt(): ProcessedCoverArt {
        val n = TEXTURE_SIZE
        val pixels = IntArray(n * n)
        for (y in 0 until n) {
            val fy = y.toFloat() / n
            for (x in 0 until n) {
                val fx = x.toFloat() / n
                val r = (40f + 70f * (1f - fy) * fx).toInt().coerceIn(0, 255)
                val g = (18f + 10f * fy).toInt().coerceIn(0, 255)
                val b = (46f + 60f * fy * (1f - fx)).toInt().coerceIn(0, 255)
                pixels[y * n + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val bmp = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
        return ProcessedCoverArt(
            warpBitmap = bmp,
            accentColor = DEFAULT_ORANGE_ACCENT,
            dimFactor = 0.78f,
            avgLuma = 0.14f,
        )
    }

    fun processCoverBitmap(source: Bitmap): ProcessedCoverArt {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return createIdleArt()

        val side = min(w, h)
        val x0 = (w - side) / 2
        val y0 = (h - side) / 2
        val cropped = if (x0 > 0 || y0 > 0) {
            Bitmap.createBitmap(source, x0, y0, side, side)
        } else {
            source
        }
        val small = if (cropped.width == TEXTURE_SIZE && cropped.height == TEXTURE_SIZE) {
            cropped.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            Bitmap.createScaledBitmap(cropped, TEXTURE_SIZE, TEXTURE_SIZE, true)
        }
        if (cropped !== source) {
            cropped.recycle()
        }

        val intPixels = IntArray(TEXTURE_SIZE * TEXTURE_SIZE)
        small.getPixels(intPixels, 0, TEXTURE_SIZE, 0, 0, TEXTURE_SIZE, TEXTURE_SIZE)
        small.recycle()

        val rgb = Array(TEXTURE_SIZE * TEXTURE_SIZE) { idx ->
            val px = intPixels[idx]
            floatArrayOf(
                ((px ushr 16) and 0xFF).toFloat(),
                ((px ushr 8) and 0xFF).toFloat(),
                (px and 0xFF).toFloat(),
            )
        }

        val look = analyse(rgb)
        var brightnessSum = 0f
        for (p in rgb) {
            brightnessSum += (0.299f * p[0] + 0.587f * p[1] + 0.114f * p[2]) / 255f
        }
        val avgLuma = (brightnessSum / rgb.size.coerceAtLeast(1)).coerceIn(0f, 1f)

        // Kawarp dark-pixel tint pull
        var tintR = look.rawAccentR
        var tintG = look.rawAccentG
        var tintB = look.rawAccentB
        val tintLuma = 0.299f * tintR + 0.587f * tintG + 0.114f * tintB
        if (tintLuma > TINT_LUMA) {
            val k = TINT_LUMA / tintLuma
            tintR *= k
            tintG *= k
            tintB *= k
        }
        for (p in rgb) {
            val luma = (0.299f * p[0] + 0.587f * p[1] + 0.114f * p[2]) / 255f
            val dark = 1f - smoothstep(0f, 0.5f, luma)
            val pull = dark * TINT * look.colourfulness
            p[0] += (tintR - p[0]) * pull
            p[1] += (tintG - p[1]) * pull
            p[2] += (tintB - p[2]) * pull
        }

        var blurred = rgb
        repeat(3) {
            blurred = boxBlur(blurred, TEXTURE_SIZE, 6)
        }

        val outPixels = IntArray(TEXTURE_SIZE * TEXTURE_SIZE) { idx ->
            val p = blurred[idx]
            val r = p[0].toInt().coerceIn(0, 255)
            val g = p[1].toInt().coerceIn(0, 255)
            val b = p[2].toInt().coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val warpBitmap = Bitmap.createBitmap(outPixels, TEXTURE_SIZE, TEXTURE_SIZE, Bitmap.Config.ARGB_8888)
        val uiAccent = readableAccent(look.rawAccentR, look.rawAccentG, look.rawAccentB)
        val npDim = 0.74f
        val effectiveDim = (npDim * readableDim(avgLuma * npDim)).coerceIn(0.32f, 0.88f)

        return ProcessedCoverArt(
            warpBitmap = warpBitmap,
            accentColor = uiAccent,
            dimFactor = effectiveDim,
            avgLuma = avgLuma,
        )
    }

    private fun analyse(pixels: Array<FloatArray>): CoverLook {
        var sumR = 0f
        var sumG = 0f
        var sumB = 0f
        var chromaSum = 0f
        var bucketN = 0f
        val bins = Array(HUE_BINS) { FloatArray(5) } // [rSum, gSum, bSum, scoreSum, count]
        val n = pixels.size.toFloat()

        for (p in pixels) {
            val r = p[0] / 255f
            val g = p[1] / 255f
            val b = p[2] / 255f
            sumR += r
            sumG += g
            sumB += b
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            chromaSum += (max - min)
            if (max <= 0.45f || max == min) continue

            val sat = (max - min) / max
            val score = sat * sat * (1f - abs(max - 0.75f)) * smoothstep(0.45f, 0.6f, max)
            if (score > VIVID_SCORE) {
                val bin = bins[hueBin(r, g, b, max, min)]
                bin[0] += r * score
                bin[1] += g * score
                bin[2] += b * score
                bin[3] += score
                bin[4] += 1f
                bucketN += 1f
            }
        }

        val meanR = sumR / n
        val meanG = sumG / n
        val meanB = sumB / n
        val rawColour = ((chromaSum / n) + (bucketN / n) * 0.35f).coerceIn(0f, 1f)
        val colour = smoothstep(GREYSCALE, 0.26f, rawColour)
        val luma = 0.299f * meanR + 0.587f * meanG + 0.114f * meanB
        val neutral = if (luma > 0.6f) 140f else 210f

        fun group(i: Int): FloatArray {
            val g = FloatArray(5)
            for (d in intArrayOf(HUE_BINS - 1, 0, 1)) {
                val bin = bins[(i + d) % HUE_BINS]
                for (c in 0 until 5) g[c] += bin[c]
            }
            return g
        }

        val bestVivid = (0 until HUE_BINS)
            .filter { i -> bins[i][3] * 4f >= group(i)[3] }
            .map { group(it) }
            .filter { g -> g[4] / n >= VIVID_SHARE }
            .maxByOrNull { g -> g[3] }

        if (bestVivid != null) {
            val lifted = lift(
                bestVivid[0] / bestVivid[3] * 255f,
                bestVivid[1] / bestVivid[3] * 255f,
                bestVivid[2] / bestVivid[3] * 255f,
                gainCap = 3.5f,
            )
            return CoverLook(lifted[0], lifted[1], lifted[2], colour)
        }

        if (colour <= 0f) {
            return CoverLook(neutral, neutral, neutral, 0f)
        }

        val meanLifted = lift(meanR * 255f, meanG * 255f, meanB * 255f, gainCap = 3.0f)
        val keep = (colour * 2f).coerceAtMost(1f)
        return CoverLook(
            rawAccentR = neutral + (meanLifted[0] - neutral) * keep,
            rawAccentG = neutral + (meanLifted[1] - neutral) * keep,
            rawAccentB = neutral + (meanLifted[2] - neutral) * keep,
            colourfulness = colour,
        )
    }

    private fun hueBin(r: Float, g: Float, b: Float, max: Float, min: Float): Int {
        val d = max - min
        val h = when (max) {
            r -> ((g - b) / d).mod(6f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        return ((h / 6f) * HUE_BINS).toInt().coerceIn(0, HUE_BINS - 1)
    }

    private fun lift(r: Float, g: Float, b: Float, gainCap: Float): FloatArray {
        val max = maxOf(r, g, b, 1f)
        val k = (220f / max).coerceIn(1f, gainCap)
        return floatArrayOf(
            (r * k).coerceAtMost(255f),
            (g * k).coerceAtMost(255f),
            (b * k).coerceAtMost(255f),
        )
    }

    private fun readableAccent(r: Float, g: Float, b: Float): Color {
        val l = 0.299f * r + 0.587f * g + 0.114f * b
        val t = ((ACCENT_LUMA - l) / (255f - l).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val rr = (r + (255f - r) * t).toInt().coerceIn(0, 255)
        val gg = (g + (255f - g) * t).toInt().coerceIn(0, 255)
        val bb = (b + (255f - b) * t).toInt().coerceIn(0, 255)
        return Color(rr, gg, bb)
    }

    private fun boxBlur(src: Array<FloatArray>, n: Int, r: Int): Array<FloatArray> {
        val pass1 = boxPass(src, n, r, horizontal = true)
        return boxPass(pass1, n, r, horizontal = false)
    }

    private fun boxPass(src: Array<FloatArray>, n: Int, r: Int, horizontal: Boolean): Array<FloatArray> {
        val out = Array(n * n) { FloatArray(3) }
        val denom = (2 * r + 1).toFloat()
        for (y in 0 until n) {
            for (x in 0 until n) {
                var ar = 0f
                var ag = 0f
                var ab = 0f
                for (k in -r..r) {
                    val sx = if (horizontal) (x + k).coerceIn(0, n - 1) else x
                    val sy = if (horizontal) y else (y + k).coerceIn(0, n - 1)
                    val p = src[sy * n + sx]
                    ar += p[0]
                    ag += p[1]
                    ab += p[2]
                }
                val dst = out[y * n + x]
                dst[0] = ar / denom
                dst[1] = ag / denom
                dst[2] = ab / denom
            }
        }
        return out
    }
}

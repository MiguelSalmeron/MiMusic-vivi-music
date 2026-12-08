/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Normalized Bayer 4x4 ordered dithering matrix mapped to [-0.9375, +0.9375] (±1 LSB)
 * to eliminate 8-bit color banding when upscaling low-resolution blurred backdrops.
 */
private val BAYER_4X4 = floatArrayOf(
    -0.9375f,  0.0625f, -0.6875f,  0.3125f,
     0.5625f, -0.4375f,  0.8125f, -0.1875f,
    -0.5625f,  0.4375f, -0.8125f,  0.1875f,
     0.9375f, -0.0625f,  0.6875f, -0.3125f,
)

/**
 * Loads [imageUrl] and produces a CPU pre-blurred (and optionally pre-saturated) [ImageBitmap]
 * on [Dispatchers.Default]. Indexed by [imageUrl] so rapid track skips immediately cancel any
 * in-flight work.
 */
@Composable
fun rememberAmbientBlurredBitmap(
    imageUrl: String?,
    size: Int = 96,
    blurRadius: Int = 6,
    saturation: Float = 1f,
): ImageBitmap? {
    val context = LocalContext.current
    val blurred by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = imageUrl,
        key2 = size,
        key3 = saturation,
    ) {
        if (imageUrl.isNullOrBlank()) {
            value = null
            return@produceState
        }
        val computed = withContext(Dispatchers.Default) {
            runCatching {
                val requestSize = size.coerceAtLeast(96)
                val req = ImageRequest.Builder(context)
                    .data(imageUrl)
                    .size(requestSize, requestSize)
                    .allowHardware(false)
                    .build()
                val result = SingletonImageLoader.get(context).execute(req)
                val src = (result as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
                createAmbientBlurredBitmap(
                    source = src,
                    size = size,
                    blurRadius = blurRadius,
                    saturation = saturation,
                ).asImageBitmap()
            }.getOrNull()
        }
        value = computed
    }
    return blurred
}

/**
 * Generates a smooth low-resolution blurred bitmap in <4 ms on CPU with zero GPU RenderEffect
 * overhead, optional saturation bake-in, and Bayer 4x4 spatial dithering (±1 LSB) before
 * quantizing to ARGB_8888 to suppress dark-gradient banding.
 */
fun createAmbientBlurredBitmap(
    source: Bitmap,
    size: Int = 96,
    blurRadius: Int = 6,
    saturation: Float = 1f,
): Bitmap {
    val prepared = centerCropAndPrepareBitmap(source, size, size, saturation)
    val pixels = IntArray(size * size)
    prepared.getPixels(pixels, 0, size, 0, 0, size, size)
    val scratch = IntArray(size * size)
    repeat(2) {
        boxBlurHorizontal(pixels, scratch, size, size, blurRadius)
        boxBlurVertical(scratch, pixels, size, size, blurRadius, applyDither = false)
    }
    boxBlurHorizontal(pixels, scratch, size, size, blurRadius)
    boxBlurVertical(scratch, pixels, size, size, blurRadius, applyDither = true)
    prepared.setPixels(pixels, 0, size, 0, 0, size, size)
    return prepared
}

private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
    val div = r * 2 + 1
    for (y in 0 until h) {
        val rowOffset = y * w
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in -r..r) {
            val c = src[rowOffset + i.coerceIn(0, w - 1)]
            rSum += (c shr 16) and 0xFF
            gSum += (c shr 8) and 0xFF
            bSum += c and 0xFF
        }
        for (x in 0 until w) {
            dst[rowOffset + x] = (0xFF shl 24) or
                ((rSum / div) shl 16) or
                ((gSum / div) shl 8) or
                (bSum / div)
            val removeIdx = (x - r).coerceIn(0, w - 1)
            val addIdx = (x + r + 1).coerceIn(0, w - 1)
            val cOut = src[rowOffset + removeIdx]
            val cIn = src[rowOffset + addIdx]
            rSum += ((cIn shr 16) and 0xFF) - ((cOut shr 16) and 0xFF)
            gSum += ((cIn shr 8) and 0xFF) - ((cOut shr 8) and 0xFF)
            bSum += (cIn and 0xFF) - (cOut and 0xFF)
        }
    }
}

private fun boxBlurVertical(
    src: IntArray,
    dst: IntArray,
    w: Int,
    h: Int,
    r: Int,
    applyDither: Boolean,
) {
    val div = r * 2 + 1
    val invDiv = 1f / div.toFloat()
    for (x in 0 until w) {
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in -r..r) {
            val c = src[i.coerceIn(0, h - 1) * w + x]
            rSum += (c shr 16) and 0xFF
            gSum += (c shr 8) and 0xFF
            bSum += c and 0xFF
        }
        val bayerCol = x and 3
        for (y in 0 until h) {
            val packed = if (applyDither) {
                val dither = BAYER_4X4[((y and 3) shl 2) or bayerCol]
                val rOut = (rSum * invDiv + dither + 0.5f).toInt().coerceIn(0, 255)
                val gOut = (gSum * invDiv + dither + 0.5f).toInt().coerceIn(0, 255)
                val bOut = (bSum * invDiv + dither + 0.5f).toInt().coerceIn(0, 255)
                (0xFF shl 24) or (rOut shl 16) or (gOut shl 8) or bOut
            } else {
                (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)
            }
            dst[y * w + x] = packed
            val removeIdx = (y - r).coerceIn(0, h - 1)
            val addIdx = (y + r + 1).coerceIn(0, h - 1)
            val cOut = src[removeIdx * w + x]
            val cIn = src[addIdx * w + x]
            rSum += ((cIn shr 16) and 0xFF) - ((cOut shr 16) and 0xFF)
            gSum += ((cIn shr 8) and 0xFF) - ((cOut shr 8) and 0xFF)
            bSum += (cIn and 0xFF) - (cOut and 0xFF)
        }
    }
}

private fun centerCropSrcRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
    val srcRatio = srcW.toFloat() / srcH.toFloat()
    val dstRatio = dstW.toFloat() / dstH.toFloat()
    return if (srcRatio > dstRatio) {
        val cropW = (srcH * dstRatio).roundToInt().coerceAtLeast(1)
        val offset = (srcW - cropW) / 2
        Rect(offset, 0, offset + cropW, srcH)
    } else {
        val cropH = (srcW / dstRatio).roundToInt().coerceAtLeast(1)
        val offset = (srcH - cropH) / 2
        Rect(0, offset, srcW, offset + cropH)
    }
}

private fun centerCropAndPrepareBitmap(
    source: Bitmap,
    targetW: Int,
    targetH: Int,
    saturation: Float,
): Bitmap {
    val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    if (saturation != 1f) {
        val matrix = ColorMatrix().apply { setSaturation(saturation) }
        paint.colorFilter = ColorMatrixColorFilter(matrix)
    }
    val srcRect = centerCropSrcRect(source.width, source.height, targetW, targetH)
    canvas.drawBitmap(source, srcRect, Rect(0, 0, targetW, targetH), paint)
    return out
}

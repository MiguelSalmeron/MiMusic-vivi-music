/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import coil3.imageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.CancellationException

object RecapCoverGenerator {

    private const val COVER_SIZE = 800

    fun isLegacyAutomaticCover(filesDir: File, periodKey: String, uri: String?): Boolean = runCatching {
        val parsed = URI(uri ?: return@runCatching false)
        parsed.scheme == "file" && File(parsed).canonicalFile ==
            File(File(filesDir, "recap_covers"), "$periodKey.png").canonicalFile
    }.getOrDefault(false)

    /**
     * Composes and saves a modern 800x800 Recap playlist cover bearing the MIMUSIC brand
     * and real artwork mosaic from [topSongThumbnails], without relying on legacy templates.
     */
    suspend fun createAndSaveCover(
        context: Context,
        period: RecapPeriod,
        topSongThumbnails: List<String?>,
    ): String? = withContext(Dispatchers.IO) {
        try {
            val bitmaps = fetchBitmaps(context, topSongThumbnails.filterNotNull().take(4))
            val coverBitmap = generateCover(context, period, bitmaps) ?: return@withContext null

            val dir = File(context.filesDir, "recap_covers").apply { mkdirs() }
            val v2File = File(dir, "${period.key}_mimusic_v2_${UUID.randomUUID()}.png")

            FileOutputStream(v2File).use { output ->
                coverBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }

            v2File.toURI().toString()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchBitmaps(context: Context, urls: List<String>): List<Bitmap> {
        val result = mutableListOf<Bitmap>()
        for (url in urls) {
            val request = ImageRequest.Builder(context)
                .data(url)
                .allowHardware(false)
                .size(400, 400)
                .build()
            when (val res = context.imageLoader.execute(request)) {
                is SuccessResult -> result.add(res.image.toBitmap())
                is ErrorResult -> {}
            }
        }
        return result
    }

    fun generateCover(
        context: Context,
        period: RecapPeriod,
        artworks: List<Bitmap>,
    ): Bitmap? = runCatching {
        val output = Bitmap.createBitmap(COVER_SIZE, COVER_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 1. Draw Background Mosaic or Brand Gradient
        if (artworks.isNotEmpty()) {
            drawArtworkMosaic(canvas, artworks, paint)
        } else {
            drawBrandGradientBackground(canvas, paint)
        }

        // 2. Draw Dark Scrim Overlays for legibility
        drawScrims(canvas, paint)

        // 3. Draw Brand Branding & Period Typography
        drawBrandTypography(canvas, context, period, paint)

        // 4. Subtle Inner Card Border
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = Color.argb(40, 255, 255, 255)
        paint.strokeWidth = 4f
        canvas.drawRoundRect(RectF(4f, 4f, COVER_SIZE - 4f, COVER_SIZE - 4f), 24f, 24f, paint)

        output
    }.getOrNull()

    private fun drawArtworkMosaic(canvas: Canvas, artworks: List<Bitmap>, paint: Paint) {
        val size = COVER_SIZE.toFloat()
        when (artworks.size) {
            1 -> {
                drawScaledBitmap(canvas, artworks[0], RectF(0f, 0f, size, size), paint)
            }
            2 -> {
                val halfW = size / 2f
                drawScaledBitmap(canvas, artworks[0], RectF(0f, 0f, halfW, size), paint)
                drawScaledBitmap(canvas, artworks[1], RectF(halfW, 0f, size, size), paint)
            }
            3 -> {
                val halfH = size / 2f
                val halfW = size / 2f
                drawScaledBitmap(canvas, artworks[0], RectF(0f, 0f, size, halfH), paint)
                drawScaledBitmap(canvas, artworks[1], RectF(0f, halfH, halfW, size), paint)
                drawScaledBitmap(canvas, artworks[2], RectF(halfW, halfH, size, size), paint)
            }
            else -> {
                // 4 or more: 2x2 grid
                val half = size / 2f
                drawScaledBitmap(canvas, artworks[0], RectF(0f, 0f, half, half), paint)
                drawScaledBitmap(canvas, artworks[1], RectF(half, 0f, size, half), paint)
                drawScaledBitmap(canvas, artworks[2], RectF(0f, half, half, size), paint)
                drawScaledBitmap(canvas, artworks[3], RectF(half, half, size, size), paint)
            }
        }
    }

    private fun drawScaledBitmap(canvas: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
        val srcRect = Rect(0, 0, src.width, src.height)
        canvas.drawBitmap(src, srcRect, dst, paint)
    }

    private fun drawBrandGradientBackground(canvas: Canvas, paint: Paint) {
        paint.shader = LinearGradient(
            0f, 0f, COVER_SIZE.toFloat(), COVER_SIZE.toFloat(),
            intArrayOf(
                Color.rgb(15, 6, 32),   // Deep Indigo Base
                Color.rgb(59, 13, 94),  // Rich Purple
                Color.rgb(15, 30, 75)   // Deep Midnight Blue
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, COVER_SIZE.toFloat(), COVER_SIZE.toFloat(), paint)
        paint.shader = null
    }

    private fun drawScrims(canvas: Canvas, paint: Paint) {
        val size = COVER_SIZE.toFloat()

        // Overall dark tint to ensure contrast
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(90, 0, 0, 0)
        canvas.drawRect(0f, 0f, size, size, paint)

        // Top gradient for badge legibility
        paint.shader = LinearGradient(
            0f, 0f, 0f, size * 0.35f,
            Color.argb(180, 5, 5, 12),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size, size * 0.35f, paint)

        // Bottom heavy gradient for metadata readability
        paint.shader = LinearGradient(
            0f, size * 0.45f, 0f, size,
            Color.TRANSPARENT,
            Color.argb(230, 6, 4, 16),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, size * 0.45f, size, size, paint)
        paint.shader = null
    }

    private fun drawBrandTypography(
        canvas: Canvas,
        context: Context,
        period: RecapPeriod,
        paint: Paint
    ) {
        val size = COVER_SIZE.toFloat()
        paint.shader = null
        paint.style = Paint.Style.FILL

        // 1. Top Brand Tag: "MIMUSIC"
        val brandTagBg = RectF(48f, 48f, 210f, 96f)
        paint.color = Color.argb(160, 255, 255, 255)
        canvas.drawRoundRect(brandTagBg, 24f, 24f, paint)

        paint.color = Color.BLACK
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textSize = 24f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("MIMUSIC", brandTagBg.centerX(), brandTagBg.centerY() + 8f, paint)

        // 2. Bottom Area: "RECAP" and Period Label
        val label = period.label(context).uppercase(Locale.getDefault())

        paint.color = Color.argb(220, 255, 255, 255)
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        paint.textSize = 26f
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText("RECAP", 52f, size - 120f, paint)

        paint.color = Color.WHITE
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textSize = 42f
        canvas.drawText(label, 52f, size - 64f, paint)
    }
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.stats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.vivi.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object StatsShareRenderer {
    const val WIDTH = 1080
    const val HEIGHT = 1920

    private const val MARGIN = 80f
    private const val BRAND = "MIMUSIC"

    suspend fun render(
        context: Context,
        design: StatsShareDesign,
        model: StatsShareModel,
    ): Bitmap = withContext(Dispatchers.IO) {
        val art = loadArt(context, model)
        val fonts = Fonts(context)
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }
        val accent = accentOf(art[model.songArtUrl] ?: art[model.artistArtUrl] ?: art.values.firstOrNull())
        val colors = posterColors(accent)
        when (design) {
            StatsShareDesign.TIME -> drawTime(canvas, paint, fonts, model, art[model.songArtUrl], colors)
            StatsShareDesign.PROFILE -> drawProfile(
                context = context,
                canvas = canvas,
                paint = paint,
                fonts = fonts,
                model = model,
                cover = art[model.songArtUrl ?: model.artistArtUrl],
                colors = colors,
            )
            StatsShareDesign.SONG -> drawSong(canvas, paint, fonts, model, art[model.songArtUrl], colors)
            StatsShareDesign.ARTIST -> drawArtist(canvas, paint, fonts, model, art[model.artistArtUrl], colors)
            StatsShareDesign.LINEUP -> drawLineup(canvas, paint, fonts, model, art, colors)
        }
        bitmap
    }

    private suspend fun loadArt(context: Context, model: StatsShareModel): Map<String, Bitmap> {
        val urls = buildList {
            model.songArtUrl?.let { add(it) }
            model.artistArtUrl?.let { add(it) }
            model.lineup.mapNotNullTo(this) { it.artUrl }
        }.distinct()
        val loaded = LinkedHashMap<String, Bitmap>()
        for (url in urls) {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(900)
                .allowHardware(false)
                .build()
            val result = context.imageLoader.execute(request)
            if (result is SuccessResult) {
                loaded[url] = result.image.toBitmap()
            }
        }
        return loaded
    }

    private fun accentOf(bitmap: Bitmap?): Int? {
        bitmap ?: return null
        val tiny = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
        return try {
            val palette = Palette.from(tiny).maximumColorCount(16).generate()
            palette.vibrantSwatch?.rgb
                ?: palette.lightVibrantSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
                ?: palette.dominantSwatch?.rgb
        } catch (_: Exception) {
            null
        } finally {
            if (tiny !== bitmap) tiny.recycle()
        }
    }

    private fun drawTime(
        canvas: Canvas,
        paint: TextPaint,
        fonts: Fonts,
        model: StatsShareModel,
        cover: Bitmap?,
        colors: Pair<Int, Int>,
    ) {
        if (cover != null) {
            drawCropped(canvas, cover, RectF(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat()), paint)
            paint.shader = null
            paint.color = 0x59000000
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        } else {
            fillGradient(canvas, paint, colors)
            drawGlow(canvas, paint, colors.first)
        }
        paint.shader = LinearGradient(
            0f,
            HEIGHT * 0.22f,
            0f,
            HEIGHT * 0.48f,
            intArrayOf(0x00000000, colors.second),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, HEIGHT * 0.22f, WIDTH.toFloat(), HEIGHT * 0.48f, paint)
        paint.shader = null
        paint.color = colors.second
        canvas.drawRect(0f, HEIGHT * 0.48f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        drawBrand(canvas, paint, fonts, MARGIN, 132f)

        var baseline = HEIGHT * 0.64f
        paint.typeface = fonts.display
        paint.color = 0xFFFFFFFF.toInt()
        paint.textAlign = Paint.Align.LEFT
        paint.letterSpacing = -0.03f
        paint.textSize = when (model.figureValue.length) {
            1, 2 -> 300f
            3 -> 230f
            else -> 168f
        }
        val numberWidth = paint.measureText(model.figureValue)
        val numberSize = paint.textSize
        paint.typeface = fonts.textBold
        paint.letterSpacing = 0f
        paint.textSize = 64f
        val unitWidth = paint.measureText(model.figureUnit)
        val fitsBeside = MARGIN + numberWidth + 28f + unitWidth <= WIDTH - MARGIN
        paint.typeface = fonts.display
        paint.textSize = numberSize
        paint.letterSpacing = -0.03f
        canvas.drawText(model.figureValue, MARGIN, baseline, paint)
        paint.letterSpacing = 0f
        paint.typeface = fonts.textBold
        paint.textSize = 64f
        if (fitsBeside) {
            canvas.drawText(model.figureUnit, MARGIN + numberWidth + 28f, baseline - 18f, paint)
        } else {
            baseline += 78f
            canvas.drawText(model.figureUnit, MARGIN, baseline, paint)
        }

        var cursor = baseline + 28f
        if (!model.figureExtra.isNullOrBlank()) {
            paint.typeface = fonts.text
            paint.textSize = 40f
            paint.color = 0xD9FFFFFF.toInt()
            cursor += drawBlock(canvas, paint, model.figureExtra, MARGIN, cursor, (WIDTH - MARGIN * 2).toInt(), 1)
            cursor += 12f
        }
        if (model.periodLabel.isNotBlank()) {
            paint.typeface = fonts.textBold
            paint.textSize = 46f
            paint.color = 0xFFFFFFFF.toInt()
            cursor += drawBlock(canvas, paint, model.periodLabel, MARGIN, cursor, (WIDTH - MARGIN * 2).toInt(), 2)
            cursor += 28f
        }
        val counts = listOf(
            model.songsCount to model.songsLabel,
            model.artistsCount to model.artistsLabel,
            model.albumsCount to model.albumsLabel,
        ).filter { it.first.isNotBlank() }
            .joinToString("   ·   ") { "${it.first} ${it.second}" }
        if (counts.isNotBlank()) {
            paint.typeface = fonts.text
            paint.textSize = 34f
            paint.color = 0xD9FFFFFF.toInt()
            drawBlock(canvas, paint, counts, MARGIN, cursor, (WIDTH - MARGIN * 2).toInt(), 2)
        }
    }

    private fun drawSong(
        canvas: Canvas,
        paint: TextPaint,
        fonts: Fonts,
        model: StatsShareModel,
        cover: Bitmap?,
        colors: Pair<Int, Int>,
    ) {
        fillGradient(canvas, paint, colors)
        val coverBottom = 1120f
        if (cover != null) {
            drawCropped(canvas, cover, RectF(0f, 0f, WIDTH.toFloat(), coverBottom), paint)
        }
        paint.shader = LinearGradient(
            0f,
            coverBottom - 280f,
            0f,
            coverBottom + 40f,
            intArrayOf(0x00000000, colors.second),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, coverBottom - 280f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        paint.shader = null
        paint.color = colors.second
        canvas.drawRect(0f, coverBottom, WIDTH.toFloat(), HEIGHT.toFloat(), paint)

        var cursor = coverBottom + 8f
        paint.color = 0xFFFFFFFF.toInt()
        paint.typeface = fonts.textBold
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = 76f
        cursor += drawBlock(
            canvas,
            paint,
            model.songTitle.orEmpty(),
            MARGIN,
            cursor,
            (WIDTH - MARGIN * 2).toInt(),
            3,
        )
        cursor += 16f
        if (!model.songArtist.isNullOrBlank()) {
            paint.typeface = fonts.text
            paint.textSize = 40f
            paint.color = 0xD9FFFFFF.toInt()
            cursor += drawBlock(canvas, paint, model.songArtist, MARGIN, cursor, (WIDTH - MARGIN * 2).toInt(), 2)
            cursor += 12f
        }
        if (!model.songDetail.isNullOrBlank() && cursor < HEIGHT - 220f) {
            paint.typeface = fonts.text
            paint.textSize = 34f
            paint.color = 0xD9FFFFFF.toInt()
            drawBlock(canvas, paint, model.songDetail, MARGIN, cursor, (WIDTH - MARGIN * 2).toInt(), 1)
        }
        drawBrand(canvas, paint, fonts, MARGIN, HEIGHT - 96f)
    }

    private fun drawArtist(
        canvas: Canvas,
        paint: TextPaint,
        fonts: Fonts,
        model: StatsShareModel,
        cover: Bitmap?,
        colors: Pair<Int, Int>,
    ) {
        fillGradient(canvas, paint, colors)
        drawGlow(canvas, paint, colors.first)
        val side = 720f
        val left = (WIDTH - side) / 2f
        val top = 300f
        val dst = RectF(left, top, left + side, top + side)
        if (cover != null) {
            drawCoverShadow(canvas, dst, 48f, paint)
            drawCropped(canvas, cover, dst, paint, 48f)
        }
        var cursor = dst.bottom + 72f
        paint.color = 0xFFFFFFFF.toInt()
        paint.typeface = fonts.textBold
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 72f
        cursor += drawBlock(
            canvas,
            paint,
            model.artistName.orEmpty(),
            MARGIN,
            cursor,
            (WIDTH - MARGIN * 2).toInt(),
            2,
            Layout.Alignment.ALIGN_CENTER,
        )
        cursor += 18f
        if (!model.artistDetail.isNullOrBlank()) {
            paint.typeface = fonts.text
            paint.textSize = 36f
            paint.color = 0xD9FFFFFF.toInt()
            cursor += drawBlock(
                canvas,
                paint,
                model.artistDetail,
                MARGIN,
                cursor,
                (WIDTH - MARGIN * 2).toInt(),
                2,
                Layout.Alignment.ALIGN_CENTER,
            )
        }
        if (model.periodLabel.isNotBlank() && cursor < HEIGHT - 220f) {
            paint.typeface = fonts.text
            paint.textSize = 32f
            paint.color = 0xD9FFFFFF.toInt()
            drawBlock(
                canvas,
                paint,
                model.periodLabel,
                MARGIN,
                cursor + 20f,
                (WIDTH - MARGIN * 2).toInt(),
                1,
                Layout.Alignment.ALIGN_CENTER,
            )
        }
        paint.textAlign = Paint.Align.LEFT
        drawBrand(canvas, paint, fonts, MARGIN, HEIGHT - 96f)
    }

    private fun drawLineup(
        canvas: Canvas,
        paint: TextPaint,
        fonts: Fonts,
        model: StatsShareModel,
        art: Map<String, Bitmap>,
        colors: Pair<Int, Int>,
    ) {
        fillGradient(canvas, paint, colors)
        drawGlow(canvas, paint, colors.first)
        drawBrand(canvas, paint, fonts, MARGIN, 128f)
        paint.color = 0xFFFFFFFF.toInt()
        paint.typeface = fonts.textBold
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = 64f
        var cursor = 180f
        if (model.periodLabel.isNotBlank()) {
            cursor += drawBlock(canvas, paint, model.periodLabel, MARGIN, cursor, (WIDTH - MARGIN * 2).toInt(), 2)
        }
        cursor += 36f
        val rowHeight = 230f
        model.lineup.take(5).forEachIndexed { index, line ->
            val top = cursor + index * rowHeight
            paint.color = 0xFFFFFFFF.toInt()
            paint.typeface = fonts.display
            paint.textSize = 48f
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText("${index + 1}", MARGIN, top + 108f, paint)

            val coverRect = RectF(170f, top + 28f, 340f, top + 198f)
            val cover = line.artUrl?.let { art[it] }
            if (cover != null) {
                drawCropped(canvas, cover, coverRect, paint, 28f)
            } else {
                paint.color = withAlpha(0xFFFFFFFF.toInt(), 28)
                canvas.drawRoundRect(coverRect, 28f, 28f, paint)
            }

            val textX = 376f
            val textWidth = (WIDTH - MARGIN - textX).toInt()
            paint.color = 0xFFFFFFFF.toInt()
            paint.typeface = fonts.textBold
            paint.textSize = 40f
            val titleHeight = drawBlock(canvas, paint, line.title, textX, top + 48f, textWidth, 2)
            if (line.detail.isNotBlank()) {
                paint.typeface = fonts.text
                paint.textSize = 30f
                paint.color = 0xD9FFFFFF.toInt()
                drawBlock(canvas, paint, line.detail, textX, top + 56f + titleHeight, textWidth, 1)
            }
        }
    }

    private fun drawProfile(
        context: Context,
        canvas: Canvas,
        paint: TextPaint,
        fonts: Fonts,
        model: StatsShareModel,
        cover: Bitmap?,
        colors: Pair<Int, Int>,
    ) {
        fillGradient(canvas, paint, colors)
        drawGlow(canvas, paint, colors.first)
        drawBrand(canvas, paint, fonts, MARGIN, 132f)

        if (model.periodLabel.isNotBlank()) {
            paint.shader = null
            paint.typeface = fonts.text
            paint.color = 0xCCFFFFFF.toInt()
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = 30f
            canvas.drawText(model.periodLabel, WIDTH - MARGIN, 130f, paint)
            paint.textAlign = Paint.Align.LEFT
        }

        val badgeText = context.getString(R.string.stats_profile_badge).uppercase()
        paint.typeface = fonts.textBold
        paint.textSize = 24f
        paint.letterSpacing = 0.08f
        val badgeW = paint.measureText(badgeText) + 48f
        val badgeRect = RectF(MARGIN, 184f, MARGIN + badgeW, 236f)
        paint.shader = null
        paint.color = withAlpha(0xFFFFFFFF.toInt(), 36)
        canvas.drawRoundRect(badgeRect, 26f, 26f, paint)
        paint.color = 0xF2FFFFFF.toInt()
        canvas.drawText(badgeText, MARGIN + 24f, 219f, paint)
        paint.letterSpacing = 0f

        val heroTop = 286f
        val coverSize = 216f
        val textStart = if (cover != null) {
            val coverRect = RectF(MARGIN, heroTop, MARGIN + coverSize, heroTop + coverSize)
            drawCoverShadow(canvas, coverRect, 36f, paint)
            drawCropped(canvas, cover, coverRect, paint, 36f)
            MARGIN + coverSize + 36f
        } else {
            MARGIN
        }
        val titleWidth = (WIDTH - MARGIN - textStart).toInt()
        paint.shader = null
        paint.color = 0xFFFFFFFF.toInt()
        paint.typeface = fonts.textBold
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = if (cover != null) 72f else 88f
        drawBlock(
            canvas = canvas,
            paint = paint,
            text = model.profileTitle.orEmpty(),
            x = textStart,
            y = heroTop + 14f,
            width = titleWidth,
            maxLines = 2,
        )

        var cursor = heroTop + coverSize + 132f
        val rawMetric = model.profileMetric.orEmpty()
        if (rawMetric.isNotBlank()) {
            val isPercent = rawMetric.endsWith("%")
            val numberPart = if (isPercent) rawMetric.dropLast(1) else rawMetric
            paint.typeface = fonts.display
            paint.textSize = if (numberPart.length >= 4) 136f else 174f
            paint.letterSpacing = -0.03f
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawText(numberPart, MARGIN, cursor, paint)
            val numW = paint.measureText(numberPart)
            paint.letterSpacing = 0f
            if (isPercent) {
                paint.typeface = fonts.textBold
                paint.textSize = 86f
                paint.color = 0xE6FFFFFF.toInt()
                canvas.drawText("%", MARGIN + numW + 10f, cursor - 28f, paint)
            }
            cursor += 46f
        }

        if (!model.profileDescription.isNullOrBlank()) {
            paint.typeface = fonts.text
            paint.textSize = 40f
            paint.color = 0xD9FFFFFF.toInt()
            cursor += drawBlock(
                canvas = canvas,
                paint = paint,
                text = model.profileDescription,
                x = MARGIN,
                y = cursor,
                width = (WIDTH - MARGIN * 2).toInt(),
                maxLines = 2,
            )
        }

        val traits = buildList {
            val peakWindow = model.profilePeakWindow
            if (!peakWindow.isNullOrBlank()) {
                add(
                    Triple(
                        context.getString(R.string.stats_profile_peak_label),
                        peakWindow,
                        model.profilePeakShare,
                    ),
                )
            }
            val bestDay = model.profileBestDay
            if (!bestDay.isNullOrBlank()) {
                add(
                    Triple(
                        context.getString(R.string.stats_profile_best_day_label),
                        bestDay,
                        null,
                    ),
                )
            }
            val footprint = model.profileFootprint
            if (!footprint.isNullOrBlank()) {
                add(
                    Triple(
                        context.getString(R.string.stats_profile_footprint_label),
                        footprint,
                        null,
                    ),
                )
            }
        }

        var traitTop = maxOf(cursor + 64f, 1010f)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = withAlpha(0xFFFFFFFF.toInt(), 38)
        }
        val boxW = (WIDTH - MARGIN * 2 - 72f).toInt()
        for ((label, value, detail) in traits) {
            val cardHeight = if (!detail.isNullOrBlank()) 208f else 172f
            if (traitTop + cardHeight > HEIGHT - 84f) break
            val rect = RectF(MARGIN, traitTop, WIDTH - MARGIN, traitTop + cardHeight)
            paint.shader = null
            paint.color = 0x36000000
            canvas.drawRoundRect(rect, 34f, 34f, paint)
            canvas.drawRoundRect(rect, 34f, 34f, strokePaint)

            var innerY = traitTop + 34f
            paint.typeface = fonts.textBold
            paint.textSize = 26f
            paint.color = 0xA6FFFFFF.toInt()
            innerY += drawBlock(canvas, paint, label.uppercase(), MARGIN + 36f, innerY, boxW, 1)
            innerY += 10f

            paint.typeface = fonts.textBold
            paint.textSize = 44f
            paint.color = 0xFFFFFFFF.toInt()
            innerY += drawBlock(canvas, paint, value, MARGIN + 36f, innerY, boxW, 1)

            if (!detail.isNullOrBlank()) {
                innerY += 8f
                paint.typeface = fonts.text
                paint.textSize = 30f
                paint.color = 0xCCFFFFFF.toInt()
                drawBlock(canvas, paint, detail, MARGIN + 36f, innerY, boxW, 1)
            }
            traitTop += cardHeight + 24f
        }
    }

    private fun fillGradient(canvas: Canvas, paint: Paint, colors: Pair<Int, Int>) {
        paint.shader = LinearGradient(
            0f,
            0f,
            WIDTH * 0.2f,
            HEIGHT.toFloat(),
            colors.first,
            colors.second,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        paint.shader = null
    }

    private fun drawGlow(canvas: Canvas, paint: Paint, color: Int) {
        paint.shader = RadialGradient(
            WIDTH * 0.82f,
            HEIGHT * 0.08f,
            WIDTH * 0.75f,
            withAlpha(color, 150),
            0x00000000,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        paint.shader = null
    }

    private fun drawBrand(canvas: Canvas, paint: TextPaint, fonts: Fonts, x: Float, baseline: Float) {
        paint.shader = null
        paint.typeface = fonts.display
        paint.color = 0xF2FFFFFF.toInt()
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = 34f
        paint.letterSpacing = 0.18f
        canvas.drawText(BRAND, x, baseline, paint)
        paint.letterSpacing = 0f
    }

    private fun drawCoverShadow(canvas: Canvas, dst: RectF, radius: Float, paint: Paint) {
        paint.shader = null
        paint.color = 0x73000000
        canvas.drawRoundRect(
            RectF(dst.left, dst.top + 22f, dst.right, dst.bottom + 22f),
            radius,
            radius,
            paint,
        )
    }

    private fun drawCropped(
        canvas: Canvas,
        bitmap: Bitmap,
        dst: RectF,
        paint: Paint,
        radius: Float = 0f,
    ) {
        val checkpoint = canvas.save()
        if (radius > 0f) {
            val path = Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) }
            canvas.clipPath(path)
        } else {
            canvas.clipRect(dst)
        }
        canvas.drawBitmap(bitmap, cropSource(bitmap, dst), dst, paint)
        canvas.restoreToCount(checkpoint)
    }

    private fun cropSource(bitmap: Bitmap, dst: RectF): Rect {
        if (bitmap.width <= 0 || bitmap.height <= 0) return Rect(0, 0, bitmap.width, bitmap.height)
        val scale = maxOf(dst.width() / bitmap.width, dst.height() / bitmap.height)
        val srcW = dst.width() / scale
        val srcH = dst.height() / scale
        val left = ((bitmap.width - srcW) / 2f).toInt().coerceAtLeast(0)
        val top = ((bitmap.height - srcH) / 2f).toInt().coerceAtLeast(0)
        val right = (left + srcW).toInt().coerceAtMost(bitmap.width)
        val bottom = (top + srcH).toInt().coerceAtMost(bitmap.height)
        return Rect(left, top, right.coerceAtLeast(left + 1), bottom.coerceAtLeast(top + 1))
    }

    private fun drawBlock(
        canvas: Canvas,
        paint: TextPaint,
        text: String,
        x: Float,
        y: Float,
        width: Int,
        maxLines: Int,
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
    ): Float {
        if (text.isBlank() || width <= 0) return 0f
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(align)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
        return layout.height.toFloat()
    }

    private class Fonts(context: Context) {
        val display: Typeface = ResourcesCompat.getFont(context, R.font.bbh_bartle_regular) ?: Typeface.DEFAULT_BOLD
        val text: Typeface = ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.SANS_SERIF
        val textBold: Typeface = Typeface.create(text, Typeface.BOLD)
    }
}

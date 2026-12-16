/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.MetricAffectingSpan
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Data-driven renderer for the 1080×1920 Códice portrait layouts.
 * Used both for live Compose Canvas rendering (uniformly scaled) and offscreen 1080×1920 PNG export.
 */
class CodiceCanvasPainter(
    private val store: CodiceAssetStore,
) {
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private var tileShaderCache: Pair<Bitmap, BitmapShader>? = null

    fun drawTiledBackground(canvas: Canvas, width: Float, height: Float) {
        val tile = store.layerBitmap("layers/papel_base_mosaico.png")
        if (tile != null) {
            val shader = tileShader(tile)
            shapePaint.reset()
            shapePaint.isAntiAlias = true
            shapePaint.shader = shader
            canvas.drawRect(0f, 0f, width, height, shapePaint)
            shapePaint.shader = null
        } else {
            shapePaint.reset()
            shapePaint.color = CodiceThemeResolver.DEFAULT_IVORY_ARGB
            canvas.drawRect(0f, 0f, width, height, shapePaint)
        }
    }

    fun drawCard(
        canvas: Canvas,
        layout: CodiceLayout,
        cardData: CodiceCardData,
        tokens: CodiceTokens,
        animations: List<CodiceAnimationEntry>,
        slotBitmaps: Map<String, Bitmap>,
        elapsedMs: Long,
        reduceMotion: Boolean,
        isExport: Boolean = false,
        locale: Locale = Locale.US,
    ) {
        val portrait = layout.portrait
        val elements = CodiceParser.sortedElements(portrait.elements)
        val periodKey = cardData.periodKey

        for (element in elements) {
            if (element.id in cardData.hiddenElementIds) continue
            if (isExport && element.id == "footer_share") continue
            if (!CodiceThemeResolver.isVisible(element.visibleWhen, periodKey)) continue

            val rawText = if (element.type == CodiceElement.TYPE_TEXT) {
                resolveText(element, cardData, tokens)
            } else {
                null
            }

            val anim = CodiceAnimationEngine.evaluateElement(
                elementId = element.id,
                baseOpacity = element.opacity,
                baseText = rawText,
                periodKey = periodKey,
                animations = animations,
                elapsedMs = elapsedMs,
                reduceMotion = reduceMotion,
                locale = locale,
            )

            if (anim.alpha <= 0.001f) continue
            if (anim.inkRevealDirection != null && anim.inkRevealProgress <= 0.001f) continue

            val rect = RectF(
                element.rect.x + anim.offsetX,
                element.rect.y + anim.offsetY,
                element.rect.x + element.rect.w + anim.offsetX,
                element.rect.y + element.rect.h + anim.offsetY,
            )

            val checkpoint = canvas.save()
            try {
                if (anim.scale != 1f) {
                    canvas.scale(anim.scale, anim.scale, rect.centerX(), rect.centerY())
                }
                if (anim.inkRevealDirection != null && anim.inkRevealProgress < 0.999f) {
                    applyInkRevealClip(canvas, rect, anim.inkRevealDirection, anim.inkRevealProgress)
                }

                when (element.type) {
                    CodiceElement.TYPE_IMAGE -> drawImage(canvas, element, rect, periodKey, tokens, anim.alpha)
                    CodiceElement.TYPE_PHOTO_SLOT -> drawPhotoSlot(
                        canvas = canvas,
                        element = element,
                        rect = rect,
                        periodKey = periodKey,
                        tokens = tokens,
                        alpha = anim.alpha,
                        bitmap = element.slot?.let { slotBitmaps[it] },
                        fallbackInitial = element.slot?.let { cardData.fallbackInitials[it] } ?: "M",
                    )
                    CodiceElement.TYPE_SHAPE -> drawShape(
                        canvas = canvas,
                        element = element,
                        rect = rect,
                        periodKey = periodKey,
                        tokens = tokens,
                        alpha = anim.alpha,
                        growX = anim.growX,
                        widthOverridePx = cardData.shapeWidthPxOverrides[element.id],
                    )
                    CodiceElement.TYPE_LINE -> drawLine(
                        canvas = canvas,
                        element = element,
                        rect = rect,
                        offsetX = anim.offsetX,
                        offsetY = anim.offsetY,
                        periodKey = periodKey,
                        tokens = tokens,
                        alpha = anim.alpha,
                    )
                    CodiceElement.TYPE_TEXT -> drawText(
                        canvas = canvas,
                        element = element,
                        rect = rect,
                        text = anim.displayText.orEmpty(),
                        periodKey = periodKey,
                        tokens = tokens,
                        alpha = anim.alpha,
                        canvasWidth = portrait.width.toFloat(),
                    )
                }
            } finally {
                canvas.restoreToCount(checkpoint)
            }
        }
    }

    private fun resolveText(
        element: CodiceElement,
        cardData: CodiceCardData,
        tokens: CodiceTokens,
    ): String {
        cardData.textOverrides[element.id]?.let { return it }
        val style = CodiceThemeResolver.resolvePeriodStyle(cardData.periodKey, tokens)
        return when (element.binding) {
            "period.rpm" -> style.rpm
            "period.numeral" -> style.numeral
            "period.head" -> style.head
            else -> element.text.orEmpty()
        }
    }

    private fun drawImage(
        canvas: Canvas,
        element: CodiceElement,
        rect: RectF,
        periodKey: CodicePeriodKey,
        tokens: CodiceTokens,
        alpha: Float,
    ) {
        // TODO(codice): render curved ring_text on vinyl labels and seals when curve-text support is added.
        val baseBitmap = store.layerBitmap(element.layer) ?: return
        val alphaInt = (alpha * 255f).roundToInt().coerceIn(0, 255)

        if (element.fit == "tile") {
            shapePaint.reset()
            shapePaint.isAntiAlias = true
            shapePaint.shader = tileShader(baseBitmap)
            shapePaint.alpha = alphaInt
            canvas.drawRect(rect, shapePaint)
            shapePaint.shader = null
            return
        }

        val destRect = computeImageDestRect(baseBitmap, rect, element.fit)
        val checkpoint = canvas.save()
        if (element.rotationDeg != 0f) {
            canvas.rotate(element.rotationDeg, rect.centerX(), rect.centerY())
        }

        // Sharp silhouette drop shadow (blur: 0 per schema.md)
        element.shadow?.let { shadow ->
            val shadowColor = CodiceThemeResolver.resolveColorArgb(shadow.color, periodKey, tokens)
            val shadowAlpha = (shadow.opacity * alpha * 255f).roundToInt().coerceIn(0, 255)
            bitmapPaint.reset()
            bitmapPaint.isAntiAlias = true
            bitmapPaint.isFilterBitmap = true
            bitmapPaint.colorFilter = PorterDuffColorFilter(shadowColor, PorterDuff.Mode.SRC_IN)
            bitmapPaint.alpha = shadowAlpha
            val shadowRect = RectF(destRect).apply { offset(shadow.dx, shadow.dy) }
            canvas.drawBitmap(baseBitmap, null, shadowRect, bitmapPaint)
        }

        bitmapPaint.reset()
        bitmapPaint.isAntiAlias = true
        bitmapPaint.isFilterBitmap = true
        bitmapPaint.alpha = alphaInt
        if (!element.tint.isNullOrBlank()) {
            val tintColor = CodiceThemeResolver.resolveColorArgb(element.tint, periodKey, tokens)
            bitmapPaint.colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(baseBitmap, null, destRect, bitmapPaint)

        // Optional accent mask layer tinted with period accent
        if (!element.accentLayer.isNullOrBlank()) {
            val accentBitmap = store.layerBitmap(element.accentLayer)
            if (accentBitmap != null) {
                val accentToken = element.accentColor ?: "accent"
                val accentColor = CodiceThemeResolver.resolveColorArgb(accentToken, periodKey, tokens)
                val accentDest = computeImageDestRect(accentBitmap, rect, element.fit)
                bitmapPaint.reset()
                bitmapPaint.isAntiAlias = true
                bitmapPaint.isFilterBitmap = true
                bitmapPaint.alpha = alphaInt
                bitmapPaint.colorFilter = PorterDuffColorFilter(accentColor, PorterDuff.Mode.SRC_IN)
                canvas.drawBitmap(accentBitmap, null, accentDest, bitmapPaint)
            }
        }

        canvas.restoreToCount(checkpoint)
    }

    private fun drawPhotoSlot(
        canvas: Canvas,
        element: CodiceElement,
        rect: RectF,
        periodKey: CodicePeriodKey,
        tokens: CodiceTokens,
        alpha: Float,
        bitmap: Bitmap?,
        fallbackInitial: String,
    ) {
        if (bitmap == null && element.optional) return
        val alphaInt = (alpha * 255f).roundToInt().coerceIn(0, 255)

        // Optional offset shadow behind the slot (e.g. artist_photo medallion)
        element.shadow?.let { shadow ->
            val shadowColor = CodiceThemeResolver.resolveColorArgb(shadow.color, periodKey, tokens)
            val shadowAlpha = (shadow.opacity * alpha * 255f).roundToInt().coerceIn(0, 255)
            shapePaint.reset()
            shapePaint.isAntiAlias = true
            shapePaint.style = Paint.Style.FILL
            shapePaint.color = shadowColor
            shapePaint.alpha = shadowAlpha
            val shadowRect = RectF(rect).apply { offset(shadow.dx, shadow.dy) }
            if (element.shape == "circle") {
                canvas.drawOval(shadowRect, shapePaint)
            } else {
                canvas.drawRoundRect(shadowRect, element.cornerRadiusPx, element.cornerRadiusPx, shapePaint)
            }
        }

        val maskBitmap = store.layerBitmap(element.mask)
        val layerBounds = RectF(rect).apply { inset(-2f, -2f) }
        val layerSave = canvas.saveLayerAlpha(layerBounds, alphaInt)

        if (bitmap != null && !bitmap.isRecycled) {
            val srcRect = centerCropSrcRect(bitmap.width, bitmap.height, rect.width(), rect.height())
            bitmapPaint.reset()
            bitmapPaint.isAntiAlias = true
            bitmapPaint.isFilterBitmap = true
            canvas.drawBitmap(bitmap, srcRect, rect, bitmapPaint)
        } else {
            drawPhotoFallback(canvas, element, rect, periodKey, tokens, fallbackInitial)
        }

        if (maskBitmap != null) {
            canvas.drawBitmap(maskBitmap, null, rect, maskPaint)
        } else {
            // Geometric fallback clip if mask drawable wasn't specified
            val path = Path().apply {
                if (element.shape == "circle") {
                    addOval(rect, Path.Direction.CW)
                } else {
                    addRoundRect(rect, element.cornerRadiusPx, element.cornerRadiusPx, Path.Direction.CW)
                }
            }
            val clipMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            canvas.drawPath(path, clipMask)
        }

        canvas.restoreToCount(layerSave)

        // Border stroke directly on rect
        element.border?.let { border ->
            val borderColor = CodiceThemeResolver.resolveColorArgb(border.color, periodKey, tokens)
            shapePaint.reset()
            shapePaint.isAntiAlias = true
            shapePaint.style = Paint.Style.STROKE
            shapePaint.strokeWidth = border.widthPx
            shapePaint.color = borderColor
            shapePaint.alpha = alphaInt
            val inset = border.widthPx / 2f
            val borderRect = RectF(rect).apply { inset(inset, inset) }
            if (element.shape == "circle") {
                canvas.drawOval(borderRect, shapePaint)
            } else {
                canvas.drawRoundRect(borderRect, element.cornerRadiusPx, element.cornerRadiusPx, shapePaint)
            }
        }

        // Outer ring with gap (e.g. user_profile_photo in card 10)
        element.frameRing?.let { ring ->
            val ringColor = CodiceThemeResolver.resolveColorArgb(ring.color, periodKey, tokens)
            shapePaint.reset()
            shapePaint.isAntiAlias = true
            shapePaint.style = Paint.Style.STROKE
            shapePaint.strokeWidth = ring.widthPx
            shapePaint.color = ringColor
            shapePaint.alpha = alphaInt
            val expand = ring.gapPx + ring.widthPx / 2f
            val ringRect = RectF(rect).apply { inset(-expand, -expand) }
            canvas.drawOval(ringRect, shapePaint)
        }
    }

    private fun drawPhotoFallback(
        canvas: Canvas,
        element: CodiceElement,
        rect: RectF,
        periodKey: CodicePeriodKey,
        tokens: CodiceTokens,
        fallbackInitial: String,
    ) {
        val creamColor = CodiceThemeResolver.resolveColorArgb("cream", periodKey, tokens, CodiceThemeResolver.DEFAULT_CREAM_ARGB)
        val inkColor = CodiceThemeResolver.resolveColorArgb("ink", periodKey, tokens)
        val sepiaColor = CodiceThemeResolver.resolveColorArgb("sepia", periodKey, tokens, CodiceThemeResolver.DEFAULT_SEPIA_ARGB)

        shapePaint.reset()
        shapePaint.isAntiAlias = true
        shapePaint.style = Paint.Style.FILL
        shapePaint.color = creamColor
        canvas.drawRect(rect, shapePaint)

        val isInitialFallback = element.fallback == "inicial_del_nombre" || element.shape == "circle"
        if (isInitialFallback) {
            textPaint.reset()
            textPaint.isAntiAlias = true
            textPaint.typeface = store.initialFallbackTypeface()
            textPaint.color = inkColor
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = min(rect.width(), rect.height()) * 0.50f
            val fm = textPaint.fontMetrics
            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(fallbackInitial, rect.centerX(), baseline, textPaint)
        } else {
            // Cover fallback: parchment-cream inner rule + subtle ink musical note
            shapePaint.reset()
            shapePaint.isAntiAlias = true
            shapePaint.style = Paint.Style.STROKE
            shapePaint.color = sepiaColor
            shapePaint.alpha = 90
            shapePaint.strokeWidth = 2f
            val inner = RectF(rect).apply { inset(rect.width() * 0.1f, rect.height() * 0.1f) }
            canvas.drawRect(inner, shapePaint)

            textPaint.reset()
            textPaint.isAntiAlias = true
            textPaint.typeface = store.placeholderNoteTypeface()
            textPaint.color = sepiaColor
            textPaint.alpha = 180
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = min(rect.width(), rect.height()) * 0.36f
            val fm = textPaint.fontMetrics
            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText("♪", rect.centerX(), baseline, textPaint)
        }
    }

    private fun drawShape(
        canvas: Canvas,
        element: CodiceElement,
        rect: RectF,
        periodKey: CodicePeriodKey,
        tokens: CodiceTokens,
        alpha: Float,
        growX: Float,
        widthOverridePx: Float?,
    ) {
        val color = CodiceThemeResolver.resolveColorArgb(element.color, periodKey, tokens)
        val alphaInt = (alpha * 255f).roundToInt().coerceIn(0, 255)
        val targetWidth = (widthOverridePx ?: rect.width()) * growX
        val drawnRect = RectF(rect.left, rect.top, rect.left + targetWidth, rect.bottom)

        if (element.fill == "hatch") {
            if (drawnRect.width() <= 0.5f) return
            val save = canvas.save()
            canvas.clipRect(drawnRect)
            shapePaint.reset()
            shapePaint.isAntiAlias = true
            shapePaint.style = Paint.Style.FILL
            shapePaint.color = color
            shapePaint.alpha = (alphaInt * 0.18f).roundToInt()
            canvas.drawRect(drawnRect, shapePaint)

            shapePaint.style = Paint.Style.STROKE
            shapePaint.color = color
            shapePaint.alpha = alphaInt
            shapePaint.strokeWidth = 2.2f
            val step = 10f
            val span = drawnRect.height()
            var x = drawnRect.left - span
            while (x <= drawnRect.right + span) {
                canvas.drawLine(x, drawnRect.bottom, x + span, drawnRect.top, shapePaint)
                x += step
            }
            canvas.restoreToCount(save)
            return
        }

        val hasStroke = element.stroke != null || element.strokeWidthPx != null
        val isOutlineOnly = hasStroke && element.fill == null

        shapePaint.reset()
        shapePaint.isAntiAlias = true
        shapePaint.color = color
        shapePaint.alpha = alphaInt

        if (isOutlineOnly) {
            shapePaint.style = Paint.Style.STROKE
            shapePaint.strokeWidth = element.strokeWidthPx ?: 1.5f
            applyStrokeStyle(shapePaint, element.stroke, shapePaint.strokeWidth)
        } else {
            shapePaint.style = Paint.Style.FILL
        }

        when (element.shape) {
            "circle" -> canvas.drawOval(drawnRect, shapePaint)
            else -> canvas.drawRect(drawnRect, shapePaint)
        }
    }

    private fun drawLine(
        canvas: Canvas,
        element: CodiceElement,
        rect: RectF,
        offsetX: Float,
        offsetY: Float,
        periodKey: CodicePeriodKey,
        tokens: CodiceTokens,
        alpha: Float,
    ) {
        val color = CodiceThemeResolver.resolveColorArgb(element.color, periodKey, tokens)
        val alphaInt = (alpha * 255f).roundToInt().coerceIn(0, 255)
        shapePaint.reset()
        shapePaint.isAntiAlias = true
        shapePaint.style = Paint.Style.STROKE
        shapePaint.color = color
        shapePaint.alpha = alphaInt

        val from = element.from
        val to = element.to
        if (from != null && to != null) {
            val width = element.strokeWidthPx ?: 1.5f
            shapePaint.strokeWidth = width
            applyStrokeStyle(shapePaint, element.stroke, width)
            canvas.drawLine(from.x + offsetX, from.y + offsetY, to.x + offsetX, to.y + offsetY, shapePaint)
        } else {
            val horizontal = rect.width() >= rect.height()
            val strokeW = element.strokeWidthPx ?: if (horizontal) rect.height().coerceAtLeast(1f) else rect.width().coerceAtLeast(1f)
            shapePaint.strokeWidth = strokeW
            applyStrokeStyle(shapePaint, element.stroke, strokeW)
            if (horizontal) {
                val y = rect.centerY()
                canvas.drawLine(rect.left, y, rect.right, y, shapePaint)
            } else {
                val x = rect.centerX()
                canvas.drawLine(x, rect.top, x, rect.bottom, shapePaint)
            }
        }
    }

    private fun drawText(
        canvas: Canvas,
        element: CodiceElement,
        rect: RectF,
        text: String,
        periodKey: CodicePeriodKey,
        tokens: CodiceTokens,
        alpha: Float,
        canvasWidth: Float,
    ) {
        if (text.isBlank()) return
        val font = element.font ?: return
        val color = CodiceThemeResolver.resolveColorArgb(element.color, periodKey, tokens)
        val alphaInt = (alpha * 255f).roundToInt().coerceIn(0, 255)

        val formatted = if (font.case == "lowercase_smallcaps") {
            text.lowercase(Locale.getDefault())
        } else {
            text
        }

        val effectiveAlign = resolveTextAlignment(element, font)
        val box = adjustTextBoxForDynamicContent(element, rect, effectiveAlign, canvasWidth)
        val maxBoxWidth = box.width().coerceAtLeast(1f)

        textPaint.reset()
        textPaint.isAntiAlias = true
        textPaint.isSubpixelText = true
        textPaint.typeface = store.typeface(font)
        textPaint.color = color
        textPaint.alpha = alphaInt
        textPaint.textSize = font.sizePx
        textPaint.letterSpacing = font.trackingEm
        textPaint.isUnderlineText = element.underline

        val layoutAlign = when (effectiveAlign) {
            "center" -> Layout.Alignment.ALIGN_CENTER
            "right" -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_NORMAL
        }

        val allowMultiLine = formatted.contains('\n') ||
            element.id in MULTI_LINE_TEXT_IDS ||
            (font.lineHeight != null && box.height() >= font.sizePx * 1.45f)
        val maxLines = when {
            formatted.contains('\n') -> (formatted.count { it == '\n' } + 2).coerceAtMost(8)
            element.id == "colophon" -> 7
            element.id in TWO_LINE_TITLE_IDS -> 2
            allowMultiLine -> (box.height() / (font.sizePx * (font.lineHeight ?: 1.15f))).roundToInt().coerceIn(2, 4)
            else -> 1
        }

        val styledText = applyFractionFallbackSpan(formatted, store.fallbackFractionTypeface())

        // Fit font size down gently if dynamic data would overflow the layout box
        var fittedSize = font.sizePx
        val minSize = (font.sizePx * 0.45f).coerceAtLeast(16f)
        var staticLayout = buildStaticLayout(styledText, maxBoxWidth.roundToInt(), layoutAlign, font.lineHeight, maxLines)
        val maxAllowedHeight = (box.height() * 1.18f).coerceAtLeast(font.sizePx * 1.25f)

        while (fittedSize > minSize) {
            val truncated = isLayoutTruncated(staticLayout, formatted.length)
            val tooTall = staticLayout.height > maxAllowedHeight && maxLines > 1
            if (!truncated && !tooTall) break
            fittedSize = (fittedSize * 0.90f).coerceAtLeast(minSize)
            textPaint.textSize = fittedSize
            staticLayout = buildStaticLayout(styledText, maxBoxWidth.roundToInt(), layoutAlign, font.lineHeight, maxLines)
        }

        val checkpoint = canvas.save()
        if (element.rotationDeg != 0f) {
            canvas.rotate(element.rotationDeg, rect.centerX(), rect.centerY())
        }
        canvas.translate(box.left, box.top)
        staticLayout.draw(canvas)
        canvas.restoreToCount(checkpoint)
    }

    private fun resolveTextAlignment(element: CodiceElement, font: CodiceFontSpec): String {
        if (element.id.startsWith("row_") && element.id.endsWith("_value")) return "right"
        return font.align
    }

    private fun adjustTextBoxForDynamicContent(
        element: CodiceElement,
        rect: RectF,
        effectiveAlign: String,
        canvasWidth: Float,
    ): RectF {
        val marginRight = canvasWidth - 64f
        return when {
            // Right-column table values: anchor to right edge and allow generous width leftward
            element.id.startsWith("row_") && element.id.endsWith("_value") -> {
                val rightEdge = min(rect.right, canvasWidth - 48f)
                val minWidth = 420f
                val leftEdge = (rightEdge - maxOf(rect.width(), minWidth)).coerceAtLeast(320f)
                RectF(leftEdge, rect.top, rightEdge, rect.bottom)
            }
            // Hero titles measured tightly around sample copy in JSON: expand cleanly to page/sheet right edge
            element.id in EXPAND_TO_MARGIN_IDS && effectiveAlign == "left" -> {
                RectF(rect.left, rect.top, maxOf(rect.right, marginRight), rect.bottom)
            }
            element.id == "top_song_title" -> {
                RectF(rect.left, rect.top, maxOf(rect.right, 970f), rect.bottom)
            }
            element.id.startsWith("playlist_") && element.id.endsWith("_name") -> {
                RectF(rect.left, rect.top, maxOf(rect.right, rect.left + 360f), rect.bottom)
            }
            element.id == "slip_date" || element.id == "slip_desc" || element.id == "slip_time" -> {
                RectF(rect.left, rect.top, maxOf(rect.right, 990f), rect.bottom)
            }
            element.id == "thanks" -> {
                RectF(rect.left, rect.top, maxOf(rect.right, 770f), rect.bottom)
            }
            element.id == "stat_total" || element.id == "stat_minutes" -> {
                RectF(rect.left, rect.top, maxOf(rect.right, rect.left + 640f), rect.bottom)
            }
            // Small centered labels like rpm/numeral: add slight horizontal breathing room so glyphs never clip
            effectiveAlign == "center" && rect.width() < 200f -> {
                val pad = 24f
                RectF(rect.left - pad, rect.top, rect.right + pad, rect.bottom)
            }
            else -> rect
        }
    }

    private fun buildStaticLayout(
        text: CharSequence,
        widthPx: Int,
        align: Layout.Alignment,
        lineHeight: Float?,
        maxLines: Int,
    ): StaticLayout {
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, widthPx.coerceAtLeast(1))
            .setAlignment(align)
            .setIncludePad(false)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
        if (lineHeight != null && lineHeight > 0f) {
            builder.setLineSpacing(0f, lineHeight)
        }
        return builder.build()
    }

    private fun isLayoutTruncated(layout: StaticLayout, originalLength: Int): Boolean {
        if (layout.lineCount == 0) return false
        val lastLine = layout.lineCount - 1
        return layout.getEllipsisCount(lastLine) > 0 || layout.getLineEnd(lastLine) < originalLength
    }

    private fun applyFractionFallbackSpan(text: String, fallbackTypeface: Typeface): CharSequence {
        if (!text.contains('⅓')) return text
        val spannable = SpannableString(text)
        var idx = text.indexOf('⅓')
        while (idx >= 0) {
            spannable.setSpan(CustomTypefaceSpan(fallbackTypeface), idx, idx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            idx = text.indexOf('⅓', idx + 1)
        }
        return spannable
    }

    private fun applyInkRevealClip(canvas: Canvas, rect: RectF, direction: String, progress: Float) {
        val p = progress.coerceIn(0f, 1f)
        when (direction) {
            "top_to_bottom" -> canvas.clipRect(rect.left, rect.top, rect.right, rect.top + rect.height() * p)
            "center_out" -> {
                val half = rect.width() * 0.5f * p
                val cx = rect.centerX()
                canvas.clipRect(cx - half, rect.top, cx + half, rect.bottom)
            }
            "radial" -> {
                val radius = hypot(rect.width().toDouble(), rect.height().toDouble()).toFloat() * 0.55f
                val cx = rect.centerX()
                val cy = rect.centerY()
                val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
                val wedge = Path().apply {
                    moveTo(cx, cy)
                    arcTo(oval, -90f, 360f * p, false)
                    close()
                }
                canvas.clipPath(wedge)
            }
            else -> canvas.clipRect(rect.left, rect.top, rect.left + rect.width() * p, rect.bottom)
        }
    }

    private fun applyStrokeStyle(paint: Paint, stroke: String?, strokeWidth: Float) {
        when (stroke) {
            "dotted" -> {
                val dot = (strokeWidth * 1.4f).coerceAtLeast(2f)
                paint.pathEffect = DashPathEffect(floatArrayOf(dot, dot * 2.5f), 0f)
            }
            "dashed" -> {
                val dash = (strokeWidth * 5f).coerceAtLeast(8f)
                paint.pathEffect = DashPathEffect(floatArrayOf(dash, dash * 0.75f), 0f)
            }
            else -> paint.pathEffect = null
        }
    }

    private fun computeImageDestRect(bitmap: Bitmap, rect: RectF, fit: String?): RectF {
        if (fit == "stretch" || bitmap.width <= 0 || bitmap.height <= 0) return rect
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val scale = min(rect.width() / bw, rect.height() / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val left = rect.left + (rect.width() - drawW) / 2f
        val top = rect.top + (rect.height() - drawH) / 2f
        return RectF(left, top, left + drawW, top + drawH)
    }

    private fun centerCropSrcRect(srcW: Int, srcH: Int, dstW: Float, dstH: Float): Rect {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0f || dstH <= 0f) return Rect(0, 0, srcW, srcH)
        val srcRatio = srcW.toFloat() / srcH.toFloat()
        val dstRatio = dstW / dstH
        return if (srcRatio > dstRatio) {
            val cropW = ceil(srcH * dstRatio).toInt().coerceAtMost(srcW)
            val left = (srcW - cropW) / 2
            Rect(left, 0, left + cropW, srcH)
        } else {
            val cropH = ceil(srcW / dstRatio).toInt().coerceAtMost(srcH)
            val top = (srcH - cropH) / 2
            Rect(0, top, srcW, top + cropH)
        }
    }

    private fun tileShader(tile: Bitmap): BitmapShader {
        tileShaderCache?.let { (cachedBitmap, shader) ->
            if (cachedBitmap === tile) return shader
        }
        return BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
            tileShaderCache = tile to it
        }
    }

    private class CustomTypefaceSpan(private val tf: Typeface) : MetricAffectingSpan() {
        override fun updateDrawState(tp: TextPaint) {
            tp.typeface = tf
        }

        override fun updateMeasureState(tp: TextPaint) {
            tp.typeface = tf
        }
    }

    private companion object {
        val TWO_LINE_TITLE_IDS = setOf("song_title", "artist_name", "profile_name")
        val MULTI_LINE_TEXT_IDS = setOf(
            "song_title",
            "artist_name",
            "profile_name",
            "profile_desc",
            "colophon",
            "fig_note",
            "detail_note",
            "streak_note",
            "subtitle",
            "margin_note",
            "footer_note",
            "note_days",
        )
        val EXPAND_TO_MARGIN_IDS = setOf(
            "song_title",
            "song_artist",
            "artist_name",
            "artist_stats",
            "profile_name",
            "profile_desc",
            "intro",
            "title",
        )
    }
}

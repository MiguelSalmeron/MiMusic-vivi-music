/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.vivi.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun CodiceCardView(
    cardData: CodiceCardData,
    isVisible: Boolean,
    reduceMotion: Boolean,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val store = remember(context) { CodiceAssetStore.get(context) }
    val tokens = remember(store) { store.tokens() }
    val animations = remember(store) { store.animations() }
    val layout = remember(store, cardData.slug) { store.layout(cardData.slug) }
    val cardAnimations = remember(animations, cardData.slug) { animations.cards[cardData.slug.slug].orEmpty() }
    val painter = remember(store) { CodiceCanvasPainter(store) }
    val locale = remember(context) { context.resources.configuration.locales[0] ?: Locale.getDefault() }

    var slotBitmaps by remember(cardData.photoUrls) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    LaunchedEffect(cardData.photoUrls) {
        slotBitmaps = loadSlotBitmaps(context, cardData.photoUrls)
    }

    val maxAnimMs = remember(cardAnimations, cardData.periodKey) {
        CodiceAnimationEngine.maxDurationMs(cardAnimations, cardData.periodKey, orientation = "portrait")
    }

    var elapsedMs by remember(cardData.slug, cardData.cardIndex, reduceMotion) {
        mutableLongStateOf(if (reduceMotion) Long.MAX_VALUE else 0L)
    }

    LaunchedEffect(isVisible, reduceMotion, cardData.slug, cardData.cardIndex) {
        if (reduceMotion || maxAnimMs <= 0L) {
            elapsedMs = Long.MAX_VALUE
            return@LaunchedEffect
        }
        if (!isVisible) {
            elapsedMs = 0L
            return@LaunchedEffect
        }
        val startNanos = withFrameNanos { it }
        while (true) {
            val nowNanos = withFrameNanos { it }
            val currentMs = ((nowNanos - startNanos) / 1_000_000L).coerceAtLeast(0L)
            elapsedMs = currentMs
            if (currentMs >= maxAnimMs) {
                elapsedMs = Long.MAX_VALUE
                break
            }
        }
    }

    val shareElement = remember(layout) {
        layout.portrait.elements.firstOrNull { it.id == "footer_share" }
    }
    val shareContentDescription = stringResource(R.string.recap_share_slide)

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val viewportH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val designW = layout.portrait.width.toFloat().coerceAtLeast(1f)
        val designH = layout.portrait.height.toFloat().coerceAtLeast(1f)
        // Uniform scale fitting width while keeping 1080×1920 aspect ratio (and never overflowing height).
        val scale = min(viewportW / designW, viewportH / designH)
        val scaledW = designW * scale
        val scaledH = designH * scale
        val offsetX = (viewportW - scaledW) / 2f
        val offsetY = (viewportH - scaledH) / 2f

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                painter.drawTiledBackground(native, size.width, size.height)

                val checkpoint = native.save()
                native.translate(offsetX, offsetY)
                native.scale(scale, scale)
                native.clipRect(0f, 0f, designW, designH)
                painter.drawCard(
                    canvas = native,
                    layout = layout,
                    cardData = cardData,
                    tokens = tokens,
                    animations = cardAnimations,
                    slotBitmaps = slotBitmaps,
                    elapsedMs = elapsedMs,
                    reduceMotion = reduceMotion,
                    isExport = false,
                    locale = locale,
                )
                native.restoreToCount(checkpoint)
            }
        }

        // Interactive touch target over the card's "compartir ↗" link
        if (shareElement != null) {
            val padPx = with(density) { 12.dp.toPx() }
            val leftPx = (offsetX + shareElement.rect.x * scale - padPx).coerceAtLeast(0f)
            val topPx = (offsetY + shareElement.rect.y * scale - padPx).coerceAtLeast(0f)
            val widthDp = with(density) { (shareElement.rect.w * scale + padPx * 2f).toDp() }
            val heightDp = with(density) { (shareElement.rect.h * scale + padPx * 2f).toDp() }

            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
                    .size(widthDp, heightDp)
                    .semantics { contentDescription = shareContentDescription }
                    .clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onShareClick,
                    ),
            )
        }
    }
}

internal suspend fun loadSlotBitmaps(
    context: Context,
    photoUrls: Map<String, String?>,
): Map<String, Bitmap> = withContext(Dispatchers.IO) {
    val nonBlank = photoUrls.filterValues { !it.isNullOrBlank() }
    if (nonBlank.isEmpty()) return@withContext emptyMap()
    val urlToBitmap = coroutineScope {
        nonBlank.values.filterNotNull().distinct().map { url ->
            async {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(720)
                    .allowHardware(false)
                    .build()
                val bitmap = runCatching {
                    (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
                }.getOrNull()
                url to bitmap
            }
        }.awaitAll().mapNotNull { (u, bmp) -> bmp?.let { u to it } }.toMap()
    }
    buildMap {
        for ((slot, url) in nonBlank) {
            val bmp = url?.let { urlToBitmap[it] }
            if (bmp != null) put(slot, bmp)
        }
    }
}

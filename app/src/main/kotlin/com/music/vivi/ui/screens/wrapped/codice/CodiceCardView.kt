/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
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
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun CodiceCardView(
    cardData: CodiceCardData,
    isVisible: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember(context) { CodiceAssetStore.get(context) }
    val tokens = remember(store) { store.tokens() }
    val animations = remember(store) { store.animations() }
    val layout = remember(store, cardData.slug) { store.layout(cardData.slug) }
    val cardAnimations = remember(animations, cardData.slug, cardData.periodKey) {
        CodiceAnimationEngine.activeEntranceAnimations(
            animations.cards[cardData.slug.slug].orEmpty(),
            cardData.periodKey,
        )
    }
    val painter = remember(store) { CodiceCanvasPainter(store) }
    val locale = remember(context) { context.resources.configuration.locales[0] ?: Locale.getDefault() }

    var slotBitmaps by remember(cardData.photoUrls) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    LaunchedEffect(cardData.photoUrls) {
        slotBitmaps = loadSlotBitmaps(context, cardData.photoUrls)
    }

    val maxAnimMs = remember(cardAnimations, cardData.periodKey) {
        CodiceAnimationEngine.maxDurationMs(cardAnimations, cardData.periodKey, orientation = "portrait")
    }

    val animate = isVisible && !reduceMotion && maxAnimMs > 0L
    var elapsedMs by remember(cardData.slug, cardData.cardIndex, cardData.periodKey, reduceMotion) {
        mutableLongStateOf(if (reduceMotion) Long.MAX_VALUE else 0L)
    }

    LaunchedEffect(animate, cardData.slug, cardData.cardIndex, cardData.periodKey, maxAnimMs) {
        if (!animate) return@LaunchedEffect
        elapsedMs = 0L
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

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val designW = layout.portrait.width.toFloat()
        val designH = layout.portrait.height.toFloat()
        val (scale, offsetX, offsetY) = layout.portrait.fit(
            constraints.maxWidth.toFloat(),
            constraints.maxHeight.toFloat(),
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas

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

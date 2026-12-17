/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Exports any Códice v2 card at native Stories portrait resolution (1080×1920) as an ARGB_8888 PNG
 * Bitmap, applying `export_mode` reinforcement (`footer_brand` ink/+2px, `footer_logo` opacity 1)
 * without app UI controls.
 */
internal object CodiceShareExporter {
    const val EXPORT_WIDTH = 1080
    const val EXPORT_HEIGHT = 1920

    suspend fun render(context: Context, cardData: CodiceCardData): Bitmap {
        val store = CodiceAssetStore.get(context)
        val slotBitmaps = loadSlotBitmaps(context, cardData.photoUrls)
        val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()

        return withContext(Dispatchers.Default) {
            val tokens = store.tokens()
            val layout = store.layout(cardData.slug)
            val width = layout.portrait.width.takeIf { it > 0 } ?: EXPORT_WIDTH
            val height = layout.portrait.height.takeIf { it > 0 } ?: EXPORT_HEIGHT
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val painter = CodiceCanvasPainter(store)
            painter.drawCard(
                canvas = canvas,
                layout = layout,
                cardData = cardData,
                tokens = tokens,
                animations = emptyList(),
                slotBitmaps = slotBitmaps,
                elapsedMs = Long.MAX_VALUE,
                reduceMotion = true,
                isExport = true,
                locale = locale,
            )
            bitmap
        }
    }
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import com.music.vivi.ui.utils.rememberAmbientBlurredBitmap

private val fallback = Brush.verticalGradient(listOf(Color(0xFF51326B), Color(0xFF170D2C), Color(0xFF100C18)))
private val scrim = Brush.verticalGradient(
    listOf(Color.Black.copy(alpha = 0.74f), Color.Black.copy(alpha = 0.59f), Color.Black.copy(alpha = 0.72f)),
)

@Composable
internal fun WrappedBackground(coverUrl: String?, modifier: Modifier = Modifier) {
    val blurred = rememberAmbientBlurredBitmap(coverUrl, size = 96, blurRadius = 7, saturation = 1.15f)
    Box(modifier) {
        Crossfade(
            targetState = blurred,
            animationSpec = if (LocalReduceMotion.current) snap() else tween(420),
            modifier = Modifier.matchParentSize(),
            label = "story artwork",
        ) { bitmap ->
            if (bitmap == null) {
                Box(Modifier.fillMaxSize().background(fallback))
            } else {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Box(Modifier.matchParentSize().background(scrim))
    }
}

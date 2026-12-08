/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.karaoke

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val KaraokeAccentOrange = Color(0xFFFF931F)

/**
 * Draws a crisp TV D-pad focus ring and subtle scale without altering existing click semantics.
 */
fun Modifier.tvFocusHighlightOnly(
    shape: Shape = RoundedCornerShape(12.dp),
    focusColor: Color = KaraokeAccentOrange,
    borderWidth: Dp = 2.5.dp,
    focusScale: Float = 1.05f,
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusScale else 1f,
        animationSpec = tween(durationMillis = 140),
        label = "tvFocusScale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .onFocusChanged { isFocused = it.isFocused }
        .drawWithContent {
            drawContent()
            if (isFocused) {
                val strokePx = borderWidth.toPx()
                val outline = shape.createOutline(size, layoutDirection, this)
                when (outline) {
                    is Outline.Rounded -> {
                        val cr = outline.roundRect.topLeftCornerRadius
                        drawRoundRect(
                            color = focusColor.copy(alpha = 0.25f),
                            topLeft = Offset(-strokePx, -strokePx),
                            size = Size(size.width + strokePx * 2f, size.height + strokePx * 2f),
                            cornerRadius = CornerRadius(cr.x + strokePx, cr.y + strokePx),
                            style = Stroke(width = strokePx * 1.8f),
                        )
                        drawOutline(
                            outline = outline,
                            color = focusColor,
                            style = Stroke(width = strokePx),
                        )
                    }
                    else -> {
                        drawOutline(
                            outline = outline,
                            color = focusColor,
                            style = Stroke(width = strokePx),
                        )
                    }
                }
            }
        }
}

/**
 * Complete D-pad focusable action wrapper: visual focus halo + clipped clickable target.
 */
fun Modifier.tvFocusable(
    onClick: () -> Unit,
    shape: Shape = RoundedCornerShape(12.dp),
    focusColor: Color = KaraokeAccentOrange,
    focusScale: Float = 1.06f,
    enabled: Boolean = true,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    this
        .tvFocusHighlightOnly(
            shape = shape,
            focusColor = focusColor,
            focusScale = focusScale,
        )
        .clip(shape)
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick,
        )
}

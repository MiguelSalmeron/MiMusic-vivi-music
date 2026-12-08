/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** True when the system asks apps to reduce motion. */
val LocalReduceMotion = androidx.compose.runtime.compositionLocalOf { false }

/** BBH Bartle only covers Latin-1; anything else falls back to a heavy sans serif. */
fun fontFamilyFor(text: String, preferred: FontFamily?): FontFamily? {
    val latinOnly = text.all { char ->
        char.code in 0x20..0x7E || char.code in 0xA0..0xFF
    }
    return if (latinOnly) preferred ?: FontFamily.SansSerif else FontFamily.SansSerif
}

fun textStyleFor(text: String, style: TextStyle): TextStyle =
    if (fontFamilyFor(text, style.fontFamily) == style.fontFamily) {
        style
    } else {
        style.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black)
    }

@Composable
fun AutoResizingText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle,
    maxLines: Int = 3,
    minFontSize: TextUnit = 18.sp,
) {
    var scaledTextStyle by remember(text, style) {
        mutableStateOf(textStyleFor(text, style))
    }
    var readyToDraw by remember(text) { mutableStateOf(false) }

    Text(
        text = text,
        style = scaledTextStyle,
        maxLines = maxLines,
        softWrap = true,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.drawWithContent {
            if (readyToDraw) {
                drawContent()
            }
        },
        onTextLayout = { textLayoutResult ->
            val overflowed = textLayoutResult.didOverflowWidth || textLayoutResult.didOverflowHeight
            if (overflowed && scaledTextStyle.fontSize > minFontSize) {
                val next = (scaledTextStyle.fontSize.value * 0.9f).sp
                scaledTextStyle = scaledTextStyle.copy(
                    fontSize = if (next < minFontSize) minFontSize else next,
                )
            } else {
                readyToDraw = true
            }
        },
    )
}

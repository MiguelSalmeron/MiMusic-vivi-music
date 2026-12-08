/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.RecapComparison
import com.music.vivi.ui.screens.wrapped.components.AnimatedBackground
import com.music.vivi.ui.screens.wrapped.components.AutoResizingText
import com.music.vivi.ui.screens.wrapped.components.ShapeType
import com.music.vivi.ui.theme.bbh_bartle
import kotlin.math.abs

@Composable
fun ComparisonPage(comparison: RecapComparison) {
    val delta = abs(comparison.deltaMinutes)
    val deltaText = if (delta >= 60) {
        stringResource(R.string.recap_comparison_hours, delta / 60, delta % 60)
    } else {
        stringResource(R.string.recap_comparison_minutes, delta)
    }
    val message = if (comparison.isUp) {
        stringResource(R.string.recap_comparison_up, deltaText, comparison.percent.toInt())
    } else {
        stringResource(R.string.recap_comparison_down, deltaText, comparison.percent.toInt())
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedBackground(shapeTypes = listOf(ShapeType.Line))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AutoResizingText(
                text = stringResource(R.string.recap_comparison_title),
                style = MaterialTheme.typography.headlineMedium.copy(
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    fontFamily = bbh_bartle,
                ),
                maxLines = 3,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Icon(
                painter = painterResource(
                    if (comparison.isUp) R.drawable.arrow_upward else R.drawable.arrow_downward,
                ),
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = Color.White,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = Color.White.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }
}

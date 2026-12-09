/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.RecapComparison
import kotlin.math.abs

@Composable
fun ComparisonPage(comparison: RecapComparison, isVisible: Boolean) {
    val delta = abs(comparison.deltaMinutes)
    val deltaText = if (delta >= 60) {
        stringResource(R.string.recap_comparison_hours, delta / 60, delta % 60)
    } else {
        stringResource(R.string.recap_comparison_minutes, delta)
    }
    val message = stringResource(
        if (comparison.isUp) R.string.recap_comparison_up else R.string.recap_comparison_down,
        deltaText,
        comparison.percent.toInt(),
    )
    StoryPageColumn {
        Text(
            text = stringResource(R.string.recap_comparison_title),
            modifier = Modifier.storyEntrance(isVisible),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Icon(
            painter = painterResource(if (comparison.isUp) R.drawable.arrow_upward else R.drawable.arrow_downward),
            contentDescription = null,
            modifier = Modifier.storyEntrance(isVisible, 1).size(58.dp),
            tint = Color.White,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = message,
            modifier = Modifier.storyEntrance(isVisible, 2),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

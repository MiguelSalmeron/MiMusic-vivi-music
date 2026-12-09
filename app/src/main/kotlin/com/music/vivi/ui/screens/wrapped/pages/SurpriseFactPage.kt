/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.SurpriseFact

@Composable
fun SurpriseFactPage(fact: SurpriseFact, isVisible: Boolean) {
    val text = when (fact) {
        is SurpriseFact.MostMusicalDay -> stringResource(R.string.recap_surprise_day, fact.dayLabel, fact.minutes)
        is SurpriseFact.MostRepeatedSong -> stringResource(R.string.recap_surprise_song, fact.title, fact.plays)
    }
    StoryPageColumn {
        Text(
            text = stringResource(R.string.recap_surprise_title),
            modifier = Modifier.storyEntrance(isVisible),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.84f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = text,
            modifier = Modifier.storyEntrance(isVisible, 1),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

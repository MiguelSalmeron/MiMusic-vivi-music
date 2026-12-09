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
import com.music.vivi.ui.screens.wrapped.ListenerProfile
import java.text.NumberFormat

@Composable
fun ListenerProfilePage(profile: ListenerProfile, isVisible: Boolean) {
    StoryPageColumn {
        Text(
            text = stringResource(R.string.recap_profile_title),
            modifier = Modifier.storyEntrance(isVisible),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.84f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(profile.titleRes),
            modifier = Modifier.storyEntrance(isVisible, 1),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        if (profile.isPercent) {
            Text(
                text = NumberFormat.getPercentInstance().format(profile.metric / 100.0),
                modifier = Modifier.storyEntrance(isVisible, 2),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
        } else {
            StoryNumber(profile.metric.toString(), Modifier.storyEntrance(isVisible, 2))
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(profile.descriptionRes, profile.metric),
            modifier = Modifier.storyEntrance(isVisible, 3),
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
    }
}

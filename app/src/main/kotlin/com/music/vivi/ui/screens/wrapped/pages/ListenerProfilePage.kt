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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.ListenerProfile
import com.music.vivi.ui.screens.wrapped.components.AnimatedBackground
import com.music.vivi.ui.screens.wrapped.components.AutoResizingText
import com.music.vivi.ui.screens.wrapped.components.ShapeType
import com.music.vivi.ui.theme.bbh_bartle

@Composable
fun ListenerProfilePage(profile: ListenerProfile) {
    val metricText = if (profile.isPercent) {
        "${profile.metric}%"
    } else {
        profile.metric.toString()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedBackground(shapeTypes = listOf(ShapeType.Rect))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.recap_profile_title),
                style = MaterialTheme.typography.titleMedium.copy(
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                ),
            )
            Spacer(modifier = Modifier.height(24.dp))
            AutoResizingText(
                text = stringResource(profile.titleRes),
                style = MaterialTheme.typography.displaySmall.copy(
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    fontFamily = bbh_bartle,
                    fontSize = 56.sp,
                ),
                maxLines = 3,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = metricText,
                style = MaterialTheme.typography.displayMedium.copy(
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    fontFamily = bbh_bartle,
                ),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(profile.descriptionRes, profile.metric),
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = Color.White.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }
}

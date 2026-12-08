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
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.SurpriseFact
import com.music.vivi.ui.screens.wrapped.components.AnimatedBackground
import com.music.vivi.ui.screens.wrapped.components.AutoResizingText
import com.music.vivi.ui.screens.wrapped.components.ShapeType
import com.music.vivi.ui.theme.bbh_bartle

@Composable
fun SurpriseFactPage(fact: SurpriseFact) {
    val text = when (fact) {
        is SurpriseFact.MostMusicalDay -> stringResource(
            R.string.recap_surprise_day,
            fact.dayLabel,
            fact.minutes,
        )

        is SurpriseFact.MostRepeatedSong -> stringResource(
            R.string.recap_surprise_song,
            fact.title,
            fact.plays,
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedBackground(shapeTypes = listOf(ShapeType.Circle))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.recap_surprise_title),
                style = MaterialTheme.typography.titleMedium.copy(
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                ),
            )
            Spacer(modifier = Modifier.height(24.dp))
            AutoResizingText(
                text = text,
                style = MaterialTheme.typography.headlineLarge.copy(
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    fontFamily = bbh_bartle,
                ),
                maxLines = 3,
            )
        }
    }
}

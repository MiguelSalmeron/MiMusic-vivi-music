/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.music.vivi.ui.screens.wrapped.MessagePair

@Composable
fun RecapMinutesPage(
    messagePair: MessagePair?,
    totalMinutes: Long,
    isVisible: Boolean,
    onContinue: () -> Unit,
) {
    StoryPageColumn {
        messagePair?.let {
            Text(
                text = it.tease,
                modifier = Modifier.storyEntrance(isVisible),
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
        }
        StoryNumber(totalMinutes.toString(), Modifier.storyEntrance(isVisible, 1))
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.recap_story_minutes_listened),
            modifier = Modifier.storyEntrance(isVisible, 2),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        Button(
            onClick = onContinue,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            modifier = Modifier.storyEntrance(isVisible, 3).heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.recap_continue), fontWeight = FontWeight.Bold)
        }
    }
}

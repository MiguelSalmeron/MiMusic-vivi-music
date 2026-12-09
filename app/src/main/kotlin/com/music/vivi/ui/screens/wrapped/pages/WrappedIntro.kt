/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.components.AutoResizingText
import com.music.vivi.ui.theme.bbhBartle

@Composable
fun WrappedIntro(periodLabel: String, isVisible: Boolean, onNext: () -> Unit) {
    StoryPageColumn {
        Image(
            painter = painterResource(R.drawable.icon),
            contentDescription = null,
            modifier = Modifier.storyEntrance(isVisible).size(92.dp).clip(CircleShape),
        )
        Spacer(Modifier.height(22.dp))
        AutoResizingText(
            text = stringResource(R.string.wrapped_intro_title),
            modifier = Modifier.storyEntrance(isVisible, 1),
            style = MaterialTheme.typography.displayLarge.copy(
                fontFamily = bbhBartle,
                textAlign = TextAlign.Center,
                color = Color.White,
            ),
            maxLines = 1,
        )
        if (periodLabel.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = periodLabel,
                modifier = Modifier.storyEntrance(isVisible, 2),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.wrapped_intro_subtitle),
            modifier = Modifier.storyEntrance(isVisible, 3),
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.83f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(30.dp))
        Button(
            onClick = onNext,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            modifier = Modifier.storyEntrance(isVisible, 4).heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.wrapped_intro_button), fontWeight = FontWeight.Bold)
        }
    }
}

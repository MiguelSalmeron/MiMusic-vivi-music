/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.LocalWrappedManager
import com.music.vivi.ui.screens.wrapped.PlaylistCreationState
import com.music.vivi.ui.screens.wrapped.WrappedState
import com.music.vivi.ui.screens.wrapped.components.RecapCoverPreview
import kotlinx.coroutines.launch

@Composable
fun PlaylistPage(state: WrappedState, isVisible: Boolean) {
    val manager = LocalWrappedManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val period = state.period ?: return
    val creation = state.playlistCreationState
    val isBusy = creation == PlaylistCreationState.Creating

    StoryPageColumn {
        Text(
            text = stringResource(R.string.recap_playlist_header, period.label(context)),
            modifier = Modifier.storyEntrance(isVisible),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        RecapCoverPreview(
            period = period,
            topSongs = state.topSongs,
            modifier = Modifier.storyEntrance(isVisible, 1),
        )
        Spacer(Modifier.height(20.dp))

        when (creation) {
            PlaylistCreationState.Success -> Text(
                text = stringResource(R.string.recap_playlist_updated),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.86f),
                textAlign = TextAlign.Center,
            )
            PlaylistCreationState.Error -> Text(
                text = stringResource(R.string.recap_playlist_error),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            else -> Unit
        }
        if (creation == PlaylistCreationState.Success || creation == PlaylistCreationState.Error) {
            Spacer(Modifier.height(10.dp))
        }
        Button(
            onClick = { scope.launch { manager.createOrUpdatePlaylist(period) } },
            enabled = !isBusy,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            modifier = Modifier.storyEntrance(isVisible, 2).heightIn(min = 48.dp),
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
            } else {
                Text(
                    text = stringResource(
                        when {
                            creation == PlaylistCreationState.Error -> R.string.recap_retry
                            state.hasPlaylist -> R.string.recap_playlist_update
                            else -> R.string.recap_playlist_create
                        },
                    ),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.LocalWrappedManager
import com.music.vivi.ui.screens.wrapped.PlaylistCreationState
import com.music.vivi.ui.screens.wrapped.components.AnimatedBackground
import com.music.vivi.ui.screens.wrapped.components.AutoResizingText
import com.music.vivi.ui.screens.wrapped.components.ShapeType
import com.music.vivi.ui.screens.wrapped.components.RecapCoverPreview
import com.music.vivi.ui.theme.bbh_bartle
import kotlinx.coroutines.launch

@Composable
fun PlaylistPage() {
    val manager = LocalWrappedManager.current
    val state by manager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val period = state.period

    val creationState = state.playlistCreationState
    val isBusy = creationState == PlaylistCreationState.Creating

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedBackground(shapeTypes = listOf(ShapeType.Circle))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AutoResizingText(
                text = stringResource(R.string.wrapped_playlist_ready),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = bbh_bartle,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 3,
            )
            Spacer(modifier = Modifier.height(24.dp))
            RecapCoverPreview(
                period = period,
                topSongs = state.topSongs,
                size = 220.dp,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(
                    R.string.recap_playlist_header,
                    period?.label(context).orEmpty(),
                ),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                ),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = period?.playlistName(context).orEmpty(),
                style = MaterialTheme.typography.titleMedium.copy(
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
            )

            if (creationState == PlaylistCreationState.Error) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.recap_playlist_error),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = {
                    val target = period ?: return@Button
                    if (!isBusy) {
                        scope.launch {
                            manager.createOrUpdatePlaylist(target)
                        }
                    }
                },
                enabled = !isBusy && period != null,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                modifier = Modifier.height(50.dp),
            ) {
                when {
                    creationState == PlaylistCreationState.Creating -> CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = Color.Black,
                        strokeWidth = 2.dp,
                    )

                    creationState == PlaylistCreationState.Success -> Text(
                        text = stringResource(R.string.recap_playlist_updated),
                        style = androidx.compose.ui.text.TextStyle(
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                        ),
                    )

                    creationState == PlaylistCreationState.Error -> Text(
                        text = stringResource(R.string.recap_retry),
                        style = androidx.compose.ui.text.TextStyle(
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                        ),
                    )

                    state.hasPlaylist -> Text(
                        text = stringResource(R.string.recap_playlist_update),
                        style = androidx.compose.ui.text.TextStyle(
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                        ),
                    )

                    else -> Text(
                        text = stringResource(R.string.recap_playlist_create),
                        style = androidx.compose.ui.text.TextStyle(
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
            }
        }
    }
}

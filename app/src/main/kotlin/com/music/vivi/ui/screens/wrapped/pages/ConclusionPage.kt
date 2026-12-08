/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.vivi.LocalDatabase
import com.music.vivi.LocalPlayerConnection
import com.music.vivi.R
import com.music.vivi.models.toMediaMetadata
import com.music.vivi.playback.queues.YouTubeQueue
import com.music.vivi.ui.screens.wrapped.LocalWrappedManager
import com.music.vivi.ui.screens.wrapped.PlaylistCreationState
import com.music.vivi.ui.screens.wrapped.WrappedState
import com.music.vivi.ui.screens.wrapped.components.AutoResizingText
import com.music.vivi.ui.theme.bbh_bartle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ConclusionPage(
    state: WrappedState,
    onClose: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val manager = LocalWrappedManager.current
    val scope = rememberCoroutineScope()
    val periodLabel = state.period?.label(context).orEmpty()
    val isBusy = state.playlistCreationState == PlaylistCreationState.Creating

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AutoResizingText(
                text = stringResource(R.string.recap_summary_title, periodLabel),
                style = MaterialTheme.typography.headlineMedium.copy(
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    fontFamily = bbh_bartle,
                ),
                maxLines = 3,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.recap_summary_minutes, state.totalMinutes),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = stringResource(R.string.recap_summary_songs, state.uniqueSongCount),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 15.sp,
                )
                Text(
                    text = "·",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 15.sp,
                )
                Text(
                    text = stringResource(R.string.recap_summary_artists, state.uniqueArtistCount),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 15.sp,
                )
            }

            val topSongs = state.topSongs.take(3)
            if (topSongs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = stringResource(R.string.recap_summary_top_songs),
                    color = Color.White.copy(alpha = 0.85f),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                topSongs.forEachIndexed { idx, song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                scope.launch(Dispatchers.IO) {
                                    val fullSong = database.song(song.id).first() ?: return@launch
                                    withContext(Dispatchers.Main) {
                                        playerConnection?.playQueue(
                                            YouTubeQueue.radio(fullSong.toMediaMetadata()),
                                        )
                                    }
                                }
                            }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${idx + 1}",
                            fontFamily = bbh_bartle,
                            fontSize = 20.sp,
                            color = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.width(28.dp),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.width(8.dp))
                        AsyncImage(
                            model = song.thumbnailUrl,
                            placeholder = painterResource(R.drawable.music_note),
                            error = painterResource(R.drawable.music_note),
                            contentDescription = null,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(6.dp)),
                            contentScale = ContentScale.Crop,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = song.artistName.orEmpty(),
                                color = Color.White.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }

            state.topArtists.firstOrNull()?.let { artist ->
                Spacer(modifier = Modifier.height(16.dp))
                ClickableSummaryItem(
                    label = stringResource(R.string.recap_summary_top_artist),
                    value = artist.artist.name,
                    onClick = { onOpenArtist(artist.id) },
                )
            }

            state.topAlbum?.let { album ->
                Spacer(modifier = Modifier.height(8.dp))
                ClickableSummaryItem(
                    label = stringResource(R.string.recap_summary_top_album),
                    value = album.title,
                    onClick = { onOpenAlbum(album.id) },
                )
            }

            state.topPlaylist?.let { playlist ->
                Spacer(modifier = Modifier.height(8.dp))
                ClickableSummaryItem(
                    label = if (playlist.isEstimated) {
                        "${stringResource(R.string.recap_top_playlist_estimated_title)} (${stringResource(R.string.stats_badge_estimated)})"
                    } else {
                        stringResource(R.string.recap_top_playlist_title)
                    },
                    value = playlist.name,
                    onClick = {},
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Action: Save or Update Playlist
            state.period?.let { period ->
                if (state.topSongs.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            if (!isBusy) {
                                scope.launch {
                                    manager.createOrUpdatePlaylist(period)
                                }
                            }
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth(0.8f).height(48.dp),
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.White,
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(
                                text = if (state.hasPlaylist) {
                                    stringResource(R.string.recap_playlist_update)
                                } else {
                                    stringResource(R.string.recap_playlist_create)
                                },
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (state.playlistCreationState == PlaylistCreationState.Error) {
                        Text(stringResource(R.string.recap_playlist_error), color = Color.White)
                    } else if (state.playlistCreationState == PlaylistCreationState.Success) {
                        Text(stringResource(R.string.recap_playlist_updated), color = Color.White)
                    }
                    if (state.hasPlaylist) {
                        TextButton(
                            onClick = { scope.launch { manager.createOrUpdatePlaylist(period, regenerateCover = true) } },
                            enabled = !isBusy,
                        ) {
                            Text(stringResource(R.string.recap_regenerate_cover), color = Color.White)
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            Button(
                onClick = onClose,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth(0.8f).height(48.dp),
            ) {
                Text(
                    text = stringResource(R.string.recap_close),
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
            }
        }
    }
}

@Composable
private fun ClickableSummaryItem(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
        )
    }
}

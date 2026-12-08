/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.TopPlaylist
import com.music.vivi.ui.screens.wrapped.components.LocalReduceMotion
import com.music.vivi.utils.makeTimeString

@Composable
fun TopPlaylistPage(
    topPlaylist: TopPlaylist?,
    isVisible: Boolean,
) {
    val reduceMotion = LocalReduceMotion.current
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            visible = true
        }
    }

    val enterFadeSpec = if (reduceMotion) tween<Float>(0) else tween(260)
    val enterSlideSpec = if (reduceMotion) tween<IntOffset>(0) else tween(260)
    val dataFadeSpec = if (reduceMotion) tween<Float>(0) else tween(200, delayMillis = 60)
    val dataSlideSpec = if (reduceMotion) tween<IntOffset>(0) else tween(200, delayMillis = 60)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(enterFadeSpec) + slideInVertically(enterSlideSpec) { 20 },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (topPlaylist?.isEstimated == true) {
                            stringResource(R.string.recap_top_playlist_estimated_title)
                        } else {
                            stringResource(R.string.recap_top_playlist_title)
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    if (topPlaylist?.isEstimated == true) {
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White.copy(alpha = 0.2f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.stats_badge_estimated),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(32.dp))

            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(enterFadeSpec) + slideInVertically(enterSlideSpec) { 30 },
            ) {
                if (!topPlaylist?.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(topPlaylist!!.thumbnailUrl)
                            .build(),
                        contentDescription = topPlaylist.name,
                        modifier = Modifier
                            .size(200.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(200.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.queue_music),
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = Color.White.copy(alpha = 0.7f),
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(dataFadeSpec) + slideInVertically(dataSlideSpec) { 20 },
            ) {
                Text(
                    text = topPlaylist?.name ?: stringResource(R.string.stats_playlist_unavailable),
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(8.dp))

            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(dataFadeSpec) + slideInVertically(dataSlideSpec) { 20 },
            ) {
                val timeString = makeTimeString(topPlaylist?.playTimeMs ?: 0L)
                Text(
                    text = if (topPlaylist?.isEstimated == true) {
                        stringResource(
                            R.string.recap_top_playlist_estimated_subtitle,
                            timeString,
                            topPlaylist.matchedSongsCount,
                        )
                    } else {
                        stringResource(R.string.recap_top_playlist_listened, timeString)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.music.vivi.R
import com.music.vivi.db.entities.Artist
import com.music.vivi.ui.screens.wrapped.components.LocalReduceMotion
import com.music.vivi.ui.theme.bbh_bartle

private const val PROTAGONIST_DURATION = 480
private const val STATS_STEP = 100

@Composable
fun WrappedTopArtistScreen(topArtist: Artist?, isVisible: Boolean) {
    val reduceMotion = LocalReduceMotion.current
    var visible by remember { mutableStateOf(reduceMotion) }

    LaunchedEffect(isVisible, reduceMotion) {
        if (isVisible) {
            visible = true
        }
    }

    val artworkScale by animateFloatAsState(
        targetValue = if (visible || reduceMotion) 1f else 0.88f,
        animationSpec = if (reduceMotion) tween(0) else tween(PROTAGONIST_DURATION, easing = FastOutSlowInEasing),
        label = "artist_scale",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = if (reduceMotion) fadeIn(tween(0)) else fadeIn(tween(300, easing = FastOutSlowInEasing)) +
                    slideInVertically(tween(300, easing = FastOutSlowInEasing)) { 20 },
            ) {
                Text(
                    text = stringResource(id = R.string.wrapped_top_artist_title),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = bbh_bartle,
                        color = Color.White.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            AnimatedVisibility(
                visible = visible,
                enter = if (reduceMotion) fadeIn(tween(0)) else fadeIn(tween(PROTAGONIST_DURATION, easing = FastOutSlowInEasing)),
            ) {
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .graphicsLayer {
                            scaleX = artworkScale
                            scaleY = artworkScale
                        }
                        .clip(CircleShape)
                        .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(topArtist?.artist?.thumbnailUrl)
                            .build(),
                        placeholder = painterResource(R.drawable.artist),
                        error = painterResource(R.drawable.artist),
                        contentDescription = stringResource(id = R.string.wrapped_top_artist_image_content_description),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            AnimatedVisibility(
                visible = visible,
                enter = if (reduceMotion) fadeIn(tween(0)) else fadeIn(tween(300, delayMillis = STATS_STEP, easing = FastOutSlowInEasing)) +
                    slideInVertically(tween(300, delayMillis = STATS_STEP, easing = FastOutSlowInEasing)) { 20 },
            ) {
                Text(
                    text = topArtist?.artist?.name ?: stringResource(id = R.string.wrapped_no_data),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    ),
                )
            }

            topArtist?.let { artist ->
                val minutes = (artist.timeListened ?: 0) / 60000
                if (minutes > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    AnimatedVisibility(
                        visible = visible,
                        enter = if (reduceMotion) fadeIn(tween(0)) else fadeIn(tween(300, delayMillis = STATS_STEP * 2, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(300, delayMillis = STATS_STEP * 2, easing = FastOutSlowInEasing)) { 20 },
                    ) {
                        Text(
                            text = stringResource(id = R.string.wrapped_top_artist_listening_time, minutes),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                color = Color.White.copy(alpha = 0.75f),
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }
                }
            }
        }
    }
}

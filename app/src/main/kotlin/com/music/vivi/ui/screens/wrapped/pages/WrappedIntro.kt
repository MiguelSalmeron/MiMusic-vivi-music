/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.LocalWrappedManager
import com.music.vivi.ui.screens.wrapped.components.AutoResizingText
import com.music.vivi.ui.screens.wrapped.components.LocalReduceMotion
import com.music.vivi.ui.screens.wrapped.components.WrappedBackground
import com.music.vivi.ui.theme.bbhBartle
import kotlinx.coroutines.delay

private const val INTRO_DURATION = 360
private const val STAGGER_STEP = 60
private val BOTTOM_PADDING = 64.dp

@Composable
fun WrappedIntro(onNext: () -> Unit) {
    val reduceMotion = LocalReduceMotion.current
    val manager = LocalWrappedManager.current
    val state by manager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val periodLabel = state.period?.label(context).orEmpty()

    var visible by remember { mutableStateOf(reduceMotion) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            visible = true
        } else {
            delay(40)
            visible = true
        }
    }

    val easeSpec = tween<Float>(durationMillis = INTRO_DURATION, easing = FastOutSlowInEasing)
    val slideSpec = tween<androidx.compose.ui.unit.IntOffset>(
        durationMillis = INTRO_DURATION,
        easing = FastOutSlowInEasing,
    )

    WrappedBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(animationSpec = easeSpec) +
                    slideInVertically(animationSpec = slideSpec) { 40 },
            ) {
                Image(
                    painter = painterResource(id = R.drawable.icon),
                    contentDescription = stringResource(id = R.string.wrapped_logo_content_description),
                    modifier = Modifier
                        .size(92.dp)
                        .clip(CircleShape),
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(animationSpec = tween(INTRO_DURATION, delayMillis = STAGGER_STEP, easing = FastOutSlowInEasing)) +
                    slideInVertically(animationSpec = tween(INTRO_DURATION, delayMillis = STAGGER_STEP, easing = FastOutSlowInEasing)) { 40 },
            ) {
                AutoResizingText(
                    text = stringResource(id = R.string.wrapped_intro_title),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontFamily = bbhBartle,
                        textAlign = TextAlign.Center,
                        letterSpacing = 2.sp,
                        color = Color.White,
                    ),
                    maxLines = 1,
                )
            }

            if (periodLabel.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(animationSpec = tween(INTRO_DURATION, delayMillis = STAGGER_STEP * 2, easing = FastOutSlowInEasing)),
                ) {
                    Text(
                        text = periodLabel,
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = Color.White.copy(alpha = 0.9f),
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(animationSpec = tween(INTRO_DURATION, delayMillis = STAGGER_STEP * 3, easing = FastOutSlowInEasing)) +
                    slideInVertically(animationSpec = tween(INTRO_DURATION, delayMillis = STAGGER_STEP * 3, easing = FastOutSlowInEasing)) { 30 },
            ) {
                Text(
                    text = stringResource(id = R.string.wrapped_intro_subtitle),
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Action button is accessible and visible from the start
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = BOTTOM_PADDING),
        ) {
            Button(
                onClick = onNext,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White),
            ) {
                Text(
                    text = stringResource(id = R.string.wrapped_intro_button),
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 6.dp),
                )
            }
        }
    }
}

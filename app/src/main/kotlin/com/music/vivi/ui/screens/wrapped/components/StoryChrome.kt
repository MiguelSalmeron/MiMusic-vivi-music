package com.music.vivi.ui.screens.wrapped.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.vivi.R
import java.util.Locale
import kotlin.math.roundToInt

internal val LocalReduceMotion = compositionLocalOf { false }

@Composable
internal fun StoryProgressBar(
    page: Int,
    pageCount: Int,
    durationMillis: Int?,
    isPaused: Boolean,
    onAdvance: () -> Unit,
    modifier: Modifier = Modifier,
    trackColor: Color = Color.White.copy(alpha = 0.26f),
    fillColor: Color = Color.White,
) {
    val reduceMotion = LocalReduceMotion.current
    val progress = remember(page) { Animatable(0f) }
    val advance by rememberUpdatedState(onAdvance)
    val timed = !reduceMotion && durationMillis != null
    val description = stringResource(R.string.recap_story_progress, page + 1, pageCount)

    LaunchedEffect(progress, isPaused, reduceMotion, durationMillis) {
        if (isPaused || reduceMotion || durationMillis == null) return@LaunchedEffect
        val remaining = ((1f - progress.value) * durationMillis).roundToInt()
        if (remaining > 0) progress.animateTo(1f, tween(remaining, easing = LinearEasing))
        advance()
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(3.dp)
            .semantics { contentDescription = description },
    ) {
        val gap = 4.dp.toPx()
        val segmentWidth = (size.width - gap * (pageCount - 1)) / pageCount
        val radius = CornerRadius(size.height / 2)
        repeat(pageCount) { index ->
            val position = Offset(index * (segmentWidth + gap), 0f)
            val fill = when {
                index < page -> 1f
                index > page -> 0f
                timed -> progress.value
                else -> 1f
            }
            drawRoundRect(trackColor, position, Size(segmentWidth, size.height), radius)
            if (fill > 0f) {
                val width = segmentWidth * fill
                drawRoundRect(
                    fillColor,
                    position,
                    Size(width, size.height),
                    CornerRadius(minOf(width, size.height) / 2),
                )
            }
        }
    }
}

@Composable
internal fun StoryTopHeader(
    periodLabel: String,
    isWrapped: Boolean,
    isHolding: Boolean,
    isMuted: Boolean,
    canShare: Boolean,
    isSharing: Boolean,
    onShare: () -> Unit,
    onToggleAudio: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = Color.White,
    badgeBackground: Color = Color.White.copy(alpha = 0.14f),
    badgeTextColor: Color = Color.White.copy(alpha = 0.82f),
    showPeriodLabel: Boolean = true,
    notice: String? = null,
) {
    val chromeAlpha by animateFloatAsState(
        targetValue = if (isHolding) 0f else 1f,
        animationSpec = if (LocalReduceMotion.current) snap() else tween(160),
        label = "story chrome",
    )
    Row(
        modifier = modifier.fillMaxWidth().graphicsLayer { alpha = chromeAlpha },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (showPeriodLabel && periodLabel.isNotEmpty()) {
                Text(
                    text = stringResource(
                        if (isWrapped) R.string.recap_hub_wrapped else R.string.recap_story_recap,
                    ).uppercase(Locale.getDefault()),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(badgeBackground)
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                    color = badgeTextColor,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = periodLabel,
                    color = contentColor,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (notice != null) {
                Text(
                    text = notice,
                    color = contentColor,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (canShare || isSharing) {
            IconButton(
                onClick = onShare,
                enabled = !isSharing && !isHolding,
                modifier = Modifier.size(48.dp),
            ) {
                if (isSharing) {
                    val description = stringResource(R.string.recap_share_preparing)
                    CircularProgressIndicator(
                        color = contentColor,
                        modifier = Modifier.size(20.dp).semantics { contentDescription = description },
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.IosShare,
                        contentDescription = stringResource(R.string.recap_share_slide),
                        tint = contentColor,
                    )
                }
            }
        }
        if (onToggleAudio != null) {
            IconButton(
                onClick = onToggleAudio,
                enabled = !isHolding && !isSharing,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(if (isMuted) R.drawable.volume_off else R.drawable.volume_up),
                    contentDescription = stringResource(if (isMuted) R.string.recap_unmute else R.string.recap_mute),
                    tint = contentColor,
                )
            }
        }
        IconButton(onClick = onClose, enabled = !isHolding, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.close),
                contentDescription = stringResource(R.string.recap_close),
                tint = contentColor,
            )
        }
    }
}

@Composable
internal fun StoryTapOverlay(
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onHoldChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    tapAnywhereToAdvance: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val goPrevious by rememberUpdatedState(onPrevious)
    val goNext by rememberUpdatedState(onNext)
    val holdChanged by rememberUpdatedState(onHoldChanged)
    val previousLabel = stringResource(R.string.recap_story_previous)
    val nextLabel = stringResource(R.string.recap_story_next)
    Box(
        modifier = modifier
            .semantics {
                customActions = buildList {
                    onPrevious?.let { action ->
                        add(CustomAccessibilityAction(previousLabel) {
                            action()
                            true
                        })
                    }
                    onNext?.let { action ->
                        add(CustomAccessibilityAction(nextLabel) {
                            action()
                            true
                        })
                    }
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                    if (down.isConsumed) return@awaitEachGesture

                    val up = try {
                        withTimeout(140) { awaitStoryRelease(down) }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        holdChanged(true)
                        try {
                            awaitStoryRelease(down)
                        } finally {
                            holdChanged(false)
                        }
                        return@awaitEachGesture
                    } ?: return@awaitEachGesture

                    when {
                        down.position.x < size.width * 0.28f -> goPrevious?.let { action ->
                            up.consume()
                            action()
                        }
                        tapAnywhereToAdvance || down.position.x > size.width * 0.72f -> goNext?.let { action ->
                            up.consume()
                            action()
                        }
                    }
                }
            },
        content = content,
    )
}

private suspend fun AwaitPointerEventScope.awaitStoryRelease(down: PointerInputChange): PointerInputChange? {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        val change = event.changes.firstOrNull { it.id == down.id } ?: return null
        if (change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
            return null
        }
        if (event.changes.any { it.id != down.id && it.pressed }) return null
        if (!change.pressed) return change
        awaitPointerEvent(PointerEventPass.Final)
        if (change.isConsumed) return null
    }
}

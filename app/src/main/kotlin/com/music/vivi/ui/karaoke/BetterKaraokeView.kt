/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.karaoke

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.vivi.lyrics.LyricsEntry
import com.music.vivi.lyrics.WordTimestamp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val RICHSYNC_OFFSET_MS = 150L
private const val LINE_OFFSET_MS = 115L
private const val ENDING_THRESHOLD_MS = 500L
private const val SWIPE_LEAD = 0.10f
private const val SWIPE_DURATION_RATIO = 1.60f
private const val LONG_WORD_MS = 1500f
private const val USER_SCROLL_RESUME_MS = 25_000L

private val DECO_EASE = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)
private val LINE_EASE = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

/**
 * High-performance Compose karaoke renderer modeled on `ytm-rs` / Better Lyrics.
 * Uses `derivedStateOf` for line/scroll index transitions and reads the 60fps clock
 * strictly inside `graphicsLayer` / `drawWithContent` / `Canvas` so playing frames
 * incur ZERO Compose tree recompositions.
 */
@Composable
fun BetterKaraokeView(
    entries: List<LyricsEntry>,
    hasWordTimings: Boolean,
    isSynced: Boolean,
    isPlaying: Boolean,
    mediaId: String,
    lyricsOffsetMs: Long,
    positionProvider: () -> Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var viewportHeightPx by remember { mutableStateOf(0) }
    var userFocusedLineTime by remember { mutableLongStateOf(-1L) }

    val leadMs = if (hasWordTimings) RICHSYNC_OFFSET_MS else LINE_OFFSET_MS

    // Stored in MutableLongState and ONLY read inside derivedStateOf / draw phases (zero tree recompositions!)
    val smoothPosState = remember(mediaId) { mutableLongStateOf(positionProvider()) }
    LaunchedEffect(mediaId, isPlaying, lyricsOffsetMs) {
        var basePos = positionProvider()
        var baseFrameNs = System.nanoTime()
        smoothPosState.longValue = basePos
        while (true) {
            if (!isPlaying) {
                smoothPosState.longValue = positionProvider()
                delay(120L)
                basePos = positionProvider()
                baseFrameNs = System.nanoTime()
            } else {
                withFrameNanos { frameNs ->
                    val rawPos = positionProvider()
                    if (abs(rawPos - basePos) > 120L) {
                        basePos = rawPos
                        baseFrameNs = frameNs
                        smoothPosState.longValue = rawPos
                    } else {
                        val elapsedMs = ((frameNs - baseFrameNs) / 1_000_000L).coerceIn(0L, 400L)
                        smoothPosState.longValue = basePos + elapsedMs
                        if (elapsedMs > 250L) {
                            basePos = rawPos
                            baseFrameNs = frameNs
                        }
                    }
                }
            }
        }
    }

    val effectivePosProvider = remember(lyricsOffsetMs, leadMs) {
        { (smoothPosState.longValue + lyricsOffsetMs + leadMs).coerceAtLeast(0L) }
    }

    val activeIndex by remember(entries, isSynced, lyricsOffsetMs, leadMs) {
        derivedStateOf {
            if (!isSynced || entries.isEmpty()) -1
            else findLineIndexAt(entries, (smoothPosState.longValue + lyricsOffsetMs + leadMs).coerceAtLeast(0L))
        }
    }

    val scrollTargetIndex by remember(entries, isSynced, lyricsOffsetMs, leadMs) {
        derivedStateOf {
            if (!isSynced || entries.isEmpty()) -1
            else findLineIndexAt(entries, (smoothPosState.longValue + lyricsOffsetMs + leadMs + ENDING_THRESHOLD_MS).coerceAtLeast(0L))
        }
    }

    LaunchedEffect(userFocusedLineTime) {
        if (userFocusedLineTime > 0L) {
            delay(USER_SCROLL_RESUME_MS)
            userFocusedLineTime = -1L
        }
    }

    LaunchedEffect(scrollTargetIndex, viewportHeightPx, userFocusedLineTime) {
        if (userFocusedLineTime > 0L) return@LaunchedEffect
        if (scrollTargetIndex in entries.indices && viewportHeightPx > 0) {
            val anchorOffset = -(viewportHeightPx * 0.34f).toInt()
            listState.animateScrollToItem(
                index = scrollTargetIndex,
                scrollOffset = anchorOffset,
            )
        }
    }

    val topBottomPadding = with(LocalDensity.current) {
        ((viewportHeightPx * 0.30f).coerceAtLeast(60f)).toDp()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewportHeightPx = it.height }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.10f to Color.Black,
                        0.84f to Color.Black,
                        1.0f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 36.dp, bottom = topBottomPadding),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(
                items = entries,
                key = { index, item -> "${index}_${item.time}_${item.isInstrumental}" },
            ) { index, entry ->
                if (entry.isInstrumental) {
                    val isActive = index == activeIndex
                    InstrumentalNoteRow(
                        entry = entry,
                        isActive = isActive,
                        effectivePosProvider = effectivePosProvider,
                        onSeek = {
                            userFocusedLineTime = -1L
                            onSeek(entry.time)
                        },
                    )
                } else {
                    val distance = if (activeIndex >= 0) abs(index - activeIndex) else 0
                    val isActive = isSynced && index == activeIndex
                    val isPast = isSynced && activeIndex >= 0 && index < activeIndex
                    val isJustFinished = isSynced && activeIndex >= 0 && index == activeIndex - 1
                    KaraokeLyricRow(
                        entry = entry,
                        isSynced = isSynced,
                        isActive = isActive,
                        isJustFinished = isJustFinished,
                        isPast = isPast,
                        distance = distance,
                        effectivePosProvider = effectivePosProvider,
                        nextLineStartMs = entries.getOrNull(index + 1)?.time ?: entry.endTime,
                        onFocusLine = { focused ->
                            if (focused) {
                                userFocusedLineTime = System.currentTimeMillis()
                            }
                        },
                        onClickLine = {
                            userFocusedLineTime = -1L
                            if (isSynced) onSeek(entry.time)
                        },
                    )
                }
            }
        }
    }
}

private fun findLineIndexAt(entries: List<LyricsEntry>, posMs: Long): Int {
    if (entries.isEmpty()) return -1
    var lo = 0
    var hi = entries.lastIndex
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (entries[mid].time <= posMs) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KaraokeLyricRow(
    entry: LyricsEntry,
    isSynced: Boolean,
    isActive: Boolean,
    isJustFinished: Boolean,
    isPast: Boolean,
    distance: Int,
    effectivePosProvider: () -> Long,
    nextLineStartMs: Long,
    onFocusLine: (Boolean) -> Unit,
    onClickLine: () -> Unit,
) {
    val translation by entry.translatedTextFlow.collectAsStateWithLifecycle()
    val romanization by entry.romanizedTextFlow.collectAsStateWithLifecycle()

    var isFocused by remember { mutableStateOf(false) }

    val targetScale = when {
        !isSynced -> 1f
        isActive -> 1.0f
        isFocused -> 1.0f
        else -> 0.95f
    }
    val lineScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(durationMillis = 166, easing = LINE_EASE),
        label = "lineScale",
    )

    val targetLineAlpha = when {
        !isSynced -> 0.92f
        isFocused -> 0.98f
        isActive -> 1.0f
        distance == 1 -> if (isPast) 0.42f else 0.55f
        distance == 2 -> if (isPast) 0.28f else 0.38f
        else -> 0.24f
    }
    val lineAlpha by animateFloatAsState(
        targetValue = targetLineAlpha,
        animationSpec = tween(durationMillis = if (isActive) 180 else 420, easing = LINE_EASE),
        label = "lineAlpha",
    )

    val lineEndMs = when {
        entry.endTime > entry.time -> entry.endTime
        nextLineStartMs > entry.time -> nextLineStartMs
        else -> entry.time + 4_000L
    }

    val isRightAligned = entry.agent == "v2" || entry.agent == "v3"
    val horizontalAlignment = if (isRightAligned) Alignment.End else Alignment.Start
    val fontSizeSp = if (entry.isBackground) 22.sp else 30.sp

    val rowBg = if (isFocused) Color.White.copy(alpha = 0.09f) else Color.Transparent
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .onFocusChanged {
                isFocused = it.isFocused
                onFocusLine(it.isFocused)
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClickLine,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .graphicsLayer {
                scaleX = lineScale
                scaleY = lineScale
                transformOrigin = if (isRightAligned) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isFocused) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(KaraokeAccentOrange),
            )
            Spacer(Modifier.width(10.dp))
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = horizontalAlignment,
        ) {
            val words = entry.words
            if (isSynced && !words.isNullOrEmpty() && (isActive || isJustFinished)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    words.forEach { w ->
                        SweepWordToken(
                            word = w,
                            effectivePosProvider = effectivePosProvider,
                            isLineActive = isActive,
                            lineEndMs = lineEndMs,
                            baseAlpha = lineAlpha,
                            fontSize = fontSizeSp,
                        )
                    }
                }
            } else {
                val glowShadow = if (isActive) {
                    Shadow(
                        color = Color.White.copy(alpha = 0.45f),
                        offset = Offset.Zero,
                        blurRadius = 18f,
                    )
                } else {
                    Shadow.None
                }
                Text(
                    text = entry.text,
                    color = Color.White.copy(alpha = lineAlpha),
                    style = TextStyle(
                        fontSize = fontSizeSp,
                        lineHeight = fontSizeSp * 1.22f,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.sp,
                        shadow = glowShadow,
                    ),
                )
            }

            AnimatedVisibility(
                visible = !romanization.isNullOrBlank(),
                enter = fadeIn(tween(durationMillis = 350, easing = DECO_EASE)),
                exit = fadeOut(tween(durationMillis = 200)),
            ) {
                Text(
                    text = romanization.orEmpty(),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = if (isActive) 0.78f else 0.48f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            AnimatedVisibility(
                visible = !translation.isNullOrBlank(),
                enter = fadeIn(tween(durationMillis = 350, easing = DECO_EASE)),
                exit = fadeOut(tween(durationMillis = 200)),
            ) {
                Text(
                    text = translation.orEmpty(),
                    fontSize = 20.sp,
                    lineHeight = 25.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = if (isActive) 0.90f else 0.56f),
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun SweepWordToken(
    word: WordTimestamp,
    effectivePosProvider: () -> Long,
    isLineActive: Boolean,
    lineEndMs: Long,
    baseAlpha: Float,
    fontSize: TextUnit,
) {
    val startMs = word.startTime * 1000.0
    val endMs = (word.endTime * 1000.0).coerceAtLeast(startMs + 80.0)
    val durMs = (endMs - startMs).coerceAtLeast(80.0)
    val swipeDuration = durMs * SWIPE_DURATION_RATIO
    val isSustained = durMs > LONG_WORD_MS
    val dimAlpha = (baseAlpha * 0.42f).coerceAtLeast(0.28f)
    val baseStyle = TextStyle(
        fontSize = fontSize,
        lineHeight = fontSize * 1.22f,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp,
    )

    Box(
        modifier = Modifier.graphicsLayer {
            val pos = effectivePosProvider().toDouble()
            val elapsedMs = pos - startMs
            val sweepProgress = ((elapsedMs + durMs * SWIPE_LEAD) / swipeDuration)
                .toFloat()
                .coerceIn(0f, 1f)
            val isCurrentWord = isLineActive && elapsedMs >= 0.0 && elapsedMs <= durMs * 1.15
            translationY = if (isCurrentWord) {
                -4.5f * sin(sweepProgress * PI).toFloat()
            } else {
                0f
            }
            val swell = if (isSustained && isCurrentWord) 1.045f else if (isCurrentWord) 1.02f else 1f
            scaleX = swell
            scaleY = swell
        },
    ) {
        Text(
            text = word.text,
            color = Color.White.copy(alpha = dimAlpha),
            style = baseStyle,
        )

        val litShadow = Shadow(
            color = Color.White.copy(alpha = if (isLineActive) 0.42f else 0.16f),
            offset = Offset.Zero,
            blurRadius = 14f,
        )
        Text(
            text = word.text,
            color = Color.White,
            style = baseStyle.copy(shadow = litShadow),
            modifier = Modifier
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    val pos = effectivePosProvider()
                    val elapsedMs = pos.toDouble() - startMs
                    val sweepProgress = ((elapsedMs + durMs * SWIPE_LEAD) / swipeDuration)
                        .toFloat()
                        .coerceIn(0f, 1f)
                    val fadeOutFactor = if (!isLineActive && pos > lineEndMs) {
                        (1f - ((pos - lineEndMs) / 500f)).coerceIn(0f, 1f)
                    } else if (isLineActive) {
                        1f
                    } else {
                        0f
                    }
                    alpha = if (sweepProgress > 0.005f) fadeOutFactor else 0f
                }
                .drawWithContent {
                    val pos = effectivePosProvider().toDouble()
                    val elapsedMs = pos - startMs
                    val sweepProgress = ((elapsedMs + durMs * SWIPE_LEAD) / swipeDuration)
                        .toFloat()
                        .coerceIn(0f, 1f)
                    if (sweepProgress <= 0.005f) return@drawWithContent
                    drawContent()
                    if (sweepProgress < 0.999f) {
                        val gradStartFrac = (-0.20f) + (1.50f * sweepProgress)
                        val gradEndFrac = gradStartFrac + 0.14f
                        val w = size.width.coerceAtLeast(1f)
                        val x0 = gradStartFrac * w
                        val x1 = gradEndFrac * w
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Black, Color.Transparent),
                                startX = x0,
                                endX = x1.coerceAtLeast(x0 + 1f),
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
        )
    }
}

@Composable
private fun InstrumentalNoteRow(
    entry: LyricsEntry,
    isActive: Boolean,
    effectivePosProvider: () -> Long,
    onSeek: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    val durMs = (entry.endTime - entry.time).coerceAtLeast(1L).toFloat()
    val notePath = remember { Path() }
    val wavePath = remember { Path() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isFocused) Color.White.copy(alpha = 0.09f) else Color.Transparent)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onSeek,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Canvas(modifier = Modifier.size(34.dp)) {
            val pos = effectivePosProvider()
            val elapsedMs = (pos - entry.time).coerceAtLeast(0L).toFloat()
            val progress = (elapsedMs / durMs).coerceIn(0f, 1f)

            val s = size.minDimension / 24f
            notePath.reset()
            notePath.moveTo(12f * s, 3f * s)
            notePath.lineTo(12f * s, 14.55f * s)
            notePath.cubicTo(11.1f * s, 14.2f * s, 10.05f * s, 14.0f * s, 9f * s, 14.0f * s)
            notePath.cubicTo(6.24f * s, 14.0f * s, 4f * s, 15.79f * s, 4f * s, 18.0f * s)
            notePath.cubicTo(4f * s, 20.21f * s, 6.24f * s, 22.0f * s, 9f * s, 22.0f * s)
            notePath.cubicTo(11.76f * s, 22.0f * s, 14f * s, 20.21f * s, 14f * s, 18.0f * s)
            notePath.lineTo(14f * s, 7.0f * s)
            notePath.lineTo(19.5f * s, 7.0f * s)
            notePath.lineTo(19.5f * s, 3.0f * s)
            notePath.close()

            if (isActive) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.24f * progress.coerceAtLeast(0.25f)), Color.Transparent),
                        center = center,
                        radius = size.maxDimension * 0.8f,
                    ),
                )
            }

            drawPath(
                path = notePath,
                color = Color.White.copy(alpha = if (isFocused) 0.55f else 0.30f),
            )

            if (isActive && progress > 0f) {
                val baseY = (0.78f - 0.82f * progress) * size.height
                val flatten = (1f - progress * progress).coerceIn(0f, 1f)
                val phase = ((elapsedMs % 1250f) / 1250f) * (2f * PI.toFloat())
                val amp = 2.6f * s * flatten

                wavePath.reset()
                wavePath.moveTo(0f, size.height)
                wavePath.lineTo(0f, baseY)
                val steps = 16
                for (i in 0..steps) {
                    val fx = i.toFloat() / steps
                    val x = fx * size.width
                    val y = baseY + sin(phase + fx * 2f * PI.toFloat()) * amp * cos(fx * 1.2f)
                    wavePath.lineTo(x, y)
                }
                wavePath.lineTo(size.width, size.height)
                wavePath.close()

                clipPath(wavePath) {
                    drawPath(
                        path = notePath,
                        color = Color.White.copy(alpha = 0.96f),
                    )
                }
            }
        }
    }
}

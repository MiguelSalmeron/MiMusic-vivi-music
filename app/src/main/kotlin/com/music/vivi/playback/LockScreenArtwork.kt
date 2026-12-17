/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.playback

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.vivi.ui.utils.createAmbientBlurredBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val BACKDROP_SIZE = 72
private const val BACKDROP_BLUR_RADIUS = 5
private const val BACKDROP_RECYCLE_MARGIN_MS = 150L

internal class LockScreenBackdropState {
    var current by mutableStateOf<Bitmap?>(null)
    var previous by mutableStateOf<Bitmap?>(null)
    internal val owned = mutableSetOf<Bitmap>()
}

@Composable
internal fun LockScreenCrossfadedBackdrop(
    imageUrl: String?,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val state = rememberLockScreenBackdrop(
        imageUrl = imageUrl,
        animationsEnabled = animationsEnabled,
    )
    val durationMs = lockScreenCrossfadeDurationMs(animationsEnabled)
    if (animationsEnabled) {
        Crossfade(
            targetState = state.current,
            animationSpec = tween(durationMs),
            label = "iosLockBackdrop",
            modifier = modifier,
        ) { bitmap ->
            BackdropLayer(bitmap)
        }
    } else {
        Box(modifier = modifier) {
            BackdropLayer(state.current)
        }
    }
}

@Composable
private fun BackdropLayer(bitmap: Bitmap?) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Medium,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0A0D)),
        )
    }
}

@Composable
private fun rememberLockScreenBackdrop(
    imageUrl: String?,
    animationsEnabled: Boolean,
): LockScreenBackdropState {
    val context = LocalContext.current
    val state = remember { LockScreenBackdropState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(imageUrl) {
        if (imageUrl.isNullOrBlank()) {
            swapBackdrop(state, newBitmap = null, scope = scope, animationsEnabled = animationsEnabled)
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.Default) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(imageUrl)
                    .size(BACKDROP_SIZE, BACKDROP_SIZE)
                    .allowHardware(false)
                    .build()
                val source = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)
                    ?.image?.toBitmap() ?: return@runCatching null
                createAmbientBlurredBitmap(
                    source = source,
                    size = BACKDROP_SIZE,
                    blurRadius = BACKDROP_BLUR_RADIUS,
                )
            }.getOrNull()
        }
        if (loaded == null) return@LaunchedEffect
        if (!currentCoroutineContext().isActive) {
            loaded.recycle()
            return@LaunchedEffect
        }
        swapBackdrop(state, loaded, scope, animationsEnabled)
    }

    DisposableEffect(Unit) {
        onDispose {
            state.owned.toList().forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            state.owned.clear()
            state.current = null
            state.previous = null
        }
    }
    return state
}

private fun swapBackdrop(
    state: LockScreenBackdropState,
    newBitmap: Bitmap?,
    scope: CoroutineScope,
    animationsEnabled: Boolean,
) {
    val oldCurrent = state.current
    val oldPrevious = state.previous
    if (newBitmap != null) state.owned += newBitmap

    if (animationsEnabled && oldCurrent != null) {
        state.previous = oldCurrent
        state.current = newBitmap
        oldPrevious?.let { bitmap ->
            scheduleRecycle(state, scope, bitmap, lockScreenCrossfadeDurationMs(true) + BACKDROP_RECYCLE_MARGIN_MS)
        }
        scope.launch {
            delay(lockScreenCrossfadeDurationMs(true) + BACKDROP_RECYCLE_MARGIN_MS)
            if (state.previous === oldCurrent) {
                state.previous = null
                recycleIfUnused(state, oldCurrent)
            }
        }
    } else {
        state.current = newBitmap
        state.previous = null
        val stale = listOfNotNull(oldCurrent, oldPrevious).distinct()
        stale.forEach { bitmap ->
            scheduleRecycle(
                state,
                scope,
                bitmap = bitmap,
                delayMs = if (animationsEnabled) lockScreenCrossfadeDurationMs(true) + BACKDROP_RECYCLE_MARGIN_MS else 50L,
            )
        }
    }
}

private fun scheduleRecycle(
    state: LockScreenBackdropState,
    scope: CoroutineScope,
    bitmap: Bitmap,
    delayMs: Long,
) {
    scope.launch {
        delay(delayMs)
        recycleIfUnused(state, bitmap)
    }
}

private fun recycleIfUnused(state: LockScreenBackdropState, bitmap: Bitmap) {
    if (bitmap === state.current || bitmap === state.previous) return
    if (state.owned.remove(bitmap) && !bitmap.isRecycled) bitmap.recycle()
}

@Composable
internal fun LockScreenCrossfadedCover(
    artwork: String?,
    animationsEnabled: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val painter = rememberLockScreenCoverPainter(artwork)
    if (animationsEnabled) {
        Crossfade(
            targetState = painter,
            animationSpec = tween(lockScreenCrossfadeDurationMs(true)),
            label = "iosLockCover",
            modifier = modifier,
        ) { currentPainter ->
            CoverLayer(currentPainter, contentDescription)
        }
    } else {
        Box(modifier = modifier) {
            CoverLayer(painter, contentDescription)
        }
    }
}

@Composable
private fun CoverLayer(painter: Painter?, contentDescription: String) {
    if (painter != null) {
        Image(
            painter = painter,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun rememberLockScreenCoverPainter(artwork: String?): Painter? {
    val context = LocalContext.current
    val request = remember(artwork) {
        if (artwork.isNullOrBlank()) null else ImageRequest.Builder(context)
            .data(artwork)
            .size(800, 800)
            .crossfade(false)
            .build()
    }
    val painter = rememberAsyncImagePainter(request)
    val painterState by painter.state.collectAsState()
    // Keep the last decoded painter while the next track artwork loads, then crossfade to it.
    var displayed by remember { mutableStateOf<Painter?>(null) }
    LaunchedEffect(artwork) {
        if (artwork.isNullOrBlank()) displayed = null
    }
    LaunchedEffect(painterState) {
        val state = painterState
        if (state is AsyncImagePainter.State.Success) displayed = state.painter
    }
    return displayed
}

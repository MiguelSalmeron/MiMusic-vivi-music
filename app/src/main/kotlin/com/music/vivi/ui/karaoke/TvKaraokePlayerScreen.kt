/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.karaoke

import android.app.Activity
import android.view.KeyEvent as AndroidKeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.vivi.LocalDatabase
import com.music.vivi.LocalPlayerConnection
import com.music.vivi.constants.AutoTranslateLyricsKey
import com.music.vivi.constants.AutoTranslateTargetLangKey
import com.music.vivi.db.entities.LyricsEntity
import com.music.vivi.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import com.music.vivi.di.LyricsHelperEntryPoint
import com.music.vivi.extensions.metadata
import com.music.vivi.extensions.toggleRepeatMode
import com.music.vivi.lyrics.AutoLyricsTranslator
import com.music.vivi.lyrics.LyricsEntry
import com.music.vivi.lyrics.LyricsProviderRegistry
import com.music.vivi.lyrics.LyricsSyncTier
import com.music.vivi.lyrics.LyricsUtils
import com.music.vivi.lyrics.SongLyricsSource
import com.music.vivi.utils.makeTimeString
import com.music.vivi.utils.rememberPreference
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class RightPanelMode {
    LYRICS,
    QUEUE,
    HIDDEN,
}

@Composable
fun TvKaraokePlayerScreen(
    isExpanded: Boolean,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val coroutineScope = rememberCoroutineScope()

    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val currentSong by playerConnection.currentSong.collectAsStateWithLifecycle(initialValue = null)
    val currentLyrics by playerConnection.currentLyrics.collectAsStateWithLifecycle(initialValue = null)
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val shuffleEnabled by playerConnection.shuffleModeEnabled.collectAsStateWithLifecycle()
    val repeatMode by playerConnection.repeatMode.collectAsStateWithLifecycle()
    val queueWindows by playerConnection.queueWindows.collectAsStateWithLifecycle()
    val currentWindowIndex by playerConnection.currentWindowIndex.collectAsStateWithLifecycle()

    val (autoTranslate, onAutoTranslateChange) = rememberPreference(AutoTranslateLyricsKey, defaultValue = true)
    val (targetLang, onTargetLangChange) = rememberPreference(AutoTranslateTargetLangKey, defaultValue = "es")

    var rightPanel by remember { mutableStateOf(RightPanelMode.LYRICS) }
    var showOptionsOverlay by remember { mutableStateOf(false) }
    var kawarpAnimated by remember { mutableStateOf(true) }
    var isFetchingLyrics by remember { mutableStateOf(false) }
    var availableSources by remember { mutableStateOf<List<SongLyricsSource>>(emptyList()) }

    val lyricsHelper = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            LyricsHelperEntryPoint::class.java,
        ).lyricsHelper()
    }

    // Track current playback position for bottom slider and time display
    var positionMs by remember { mutableLongStateOf(playerConnection.player.currentPosition.coerceAtLeast(0L)) }
    var durationMs by remember { mutableLongStateOf(playerConnection.player.duration.takeIf { it > 0L } ?: 0L) }
    LaunchedEffect(mediaMetadata?.id, isPlaying, isExpanded) {
        while (isActive) {
            positionMs = playerConnection.player.currentPosition.coerceAtLeast(0L)
            val playerDur = playerConnection.player.duration.takeIf { it > 0L }
            val metaDur = mediaMetadata?.duration?.takeIf { it > 0 }?.toLong()?.times(1000L)
            durationMs = playerDur ?: metaDur ?: 0L
            delay(250L)
        }
    }

    // Keep screen awake during active TV karaoke playback
    DisposableEffect(isExpanded, isPlaying) {
        val window = (context as? Activity)?.window
        if (window != null && isExpanded && isPlaying) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Initial D-pad focus on Play/Pause button when player expands
    val playPauseFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isExpanded) {
        if (isExpanded && !showOptionsOverlay) {
            delay(180L)
            runCatching { playPauseFocusRequester.requestFocus() }
        }
    }

    // Kawarp album art palette + 64x64 tinted & blurred texture
    var processedArt by remember { mutableStateOf(CoverArtProcessor.createIdleArt()) }
    LaunchedEffect(mediaMetadata?.thumbnailUrl) {
        val thumbUrl = mediaMetadata?.thumbnailUrl
        if (thumbUrl.isNullOrBlank()) {
            processedArt = CoverArtProcessor.createIdleArt()
            return@LaunchedEffect
        }
        val computed = withContext(Dispatchers.IO) {
            val req = ImageRequest.Builder(context)
                .data(thumbUrl)
                .size(256)
                .allowHardware(false)
                .build()
            val bmp = runCatching {
                context.imageLoader.execute(req).image?.toBitmap()
            }.getOrNull()
            if (bmp != null) {
                withContext(Dispatchers.Default) {
                    CoverArtProcessor.processCoverBitmap(bmp)
                }
            } else {
                CoverArtProcessor.createIdleArt()
            }
        }
        processedArt = computed
    }

    // Auto-fetch lyrics when missing or invalidated, and update available sources for `...` menu
    LaunchedEffect(mediaMetadata?.id, currentLyrics?.lyrics) {
        val meta = mediaMetadata ?: return@LaunchedEffect
        val existing = currentLyrics
        val needsFetch = existing == null || (
            existing.lyrics == LYRICS_NOT_FOUND &&
                !lyricsHelper.isRecentlyConfirmedNone(meta.id)
            )
        if (needsFetch) {
            isFetchingLyrics = true
            withContext(Dispatchers.IO) {
                val fetched = lyricsHelper.getLyrics(meta)
                if (fetched.lyrics != LYRICS_NOT_FOUND || fetched.allProvidersAnswered) {
                    database.query {
                        upsert(
                            LyricsEntity(
                                id = meta.id,
                                lyrics = fetched.lyrics,
                                provider = fetched.provider,
                            ),
                        )
                    }
                }
            }
            isFetchingLyrics = false
        }
        availableSources = lyricsHelper.getAvailableSources(meta.id)
    }

    val rawLyrics = currentLyrics?.lyrics?.trim()
    val effectiveDurationMs = durationMs.takeIf { it > 0L }
        ?: (mediaMetadata?.duration?.takeIf { it > 0 }?.toLong()?.times(1000L))
        ?: 0L

    val parsedBundle = remember(rawLyrics, effectiveDurationMs) {
        if (rawLyrics.isNullOrEmpty() || rawLyrics == LYRICS_NOT_FOUND) {
            ParsedLyricsBundle(emptyList(), isSynced = false, hasWordTimings = false)
        } else {
            val syncedEntries = if (rawLyrics.startsWith("[")) {
                LyricsUtils.parseLyrics(rawLyrics)
            } else {
                emptyList()
            }
            if (syncedEntries.isNotEmpty()) {
                val withInstrumentals = LyricsUtils.insertInstrumentals(syncedEntries, effectiveDurationMs)
                val hasWords = withInstrumentals.any { !it.words.isNullOrEmpty() }
                ParsedLyricsBundle(withInstrumentals, isSynced = true, hasWordTimings = hasWords)
            } else {
                val plainEntries = rawLyrics.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !(it.startsWith("<") && it.endsWith(">")) }
                    .map { LyricsEntry(time = 0L, text = it) }
                ParsedLyricsBundle(plainEntries, isSynced = false, hasWordTimings = false)
            }
        }
    }

    // Restore Room translations or perform keyless AutoLyricsTranslator pass (Unison -> Google fallback)
    LaunchedEffect(
        mediaMetadata?.id,
        rawLyrics,
        autoTranslate,
        targetLang,
        currentLyrics?.translatedLyrics,
        currentLyrics?.translationLanguage,
    ) {
        val entries = parsedBundle.entries
        val meta = mediaMetadata ?: return@LaunchedEffect
        val entity = currentLyrics ?: return@LaunchedEffect
        if (entries.isEmpty() || rawLyrics == LYRICS_NOT_FOUND) return@LaunchedEffect

        if (!autoTranslate) {
            entries.forEach { entry ->
                if (entity.translationMode == "Auto" || !AutoLyricsTranslator.matchesTargetLanguage(entry, targetLang)) {
                    entry.translatedTextFlow.value = null
                }
            }
            return@LaunchedEffect
        }

        // Prevent non-target embedded subtitles (e.g. NetEase zh-Hans) from flashing before target translation loads
        entries.forEach { entry ->
            if (!AutoLyricsTranslator.matchesTargetLanguage(entry, targetLang)) {
                entry.translatedTextFlow.value = null
            }
        }

        val restored = AutoLyricsTranslator.applySavedTranslations(entries, entity, targetLang)
        if (!restored) {
            val translatedLines = AutoLyricsTranslator.translateEntries(entries, targetLang)
            if (translatedLines.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    database.query {
                        upsert(
                            entity.copy(
                                translatedLyrics = translatedLines.joinToString("\n"),
                                translationLanguage = targetLang,
                                translationMode = "Auto",
                            ),
                        )
                    }
                }
            }
        }
    }

    BackHandler(enabled = showOptionsOverlay) {
        showOptionsOverlay = false
    }

    val mediaId = mediaMetadata?.id.orEmpty()
    val lyricsOffsetMs = (currentSong?.song?.lyricsOffset ?: 0).toLong()
    val isLiked = currentSong?.song?.liked == true
    val isSplitOpen = rightPanel != RightPanelMode.HIDDEN

    val leftColumnWeight by animateFloatAsState(
        targetValue = if (isSplitOpen) 0.42f else 0.99f,
        animationSpec = tween(durationMillis = 320),
        label = "leftSplitWeight",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A080A))
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        playerConnection.togglePlayPause()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> {
                        playerConnection.play()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        playerConnection.pause()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> {
                        playerConnection.seekToNext()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        playerConnection.seekToPrevious()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        val dur = durationMs.coerceAtLeast(0L)
                        val target = (playerConnection.player.currentPosition + 10_000L).let {
                            if (dur > 0L) it.coerceAtMost(dur) else it
                        }
                        playerConnection.seekTo(target)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                        playerConnection.seekTo((playerConnection.player.currentPosition - 10_000L).coerceAtLeast(0L))
                        true
                    }
                    AndroidKeyEvent.KEYCODE_BACK -> {
                        if (showOptionsOverlay) {
                            showOptionsOverlay = false
                            true
                        } else {
                            onCollapse()
                            true
                        }
                    }
                    else -> false
                }
            },
    ) {
        // 1. Animated Kawarp GLES 3.2 backdrop + contrast scrim
        KawarpBackgroundView(
            processedArt = processedArt,
            isPlaying = isPlaying,
            animated = kawarpAnimated,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.14f),
                        0.75f to Color.Black.copy(alpha = 0.22f),
                        1.0f to Color.Black.copy(alpha = 0.40f),
                    )
                ),
        )

        // 2. Top corner floating controls (Collapse left, Options `...` right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleGlassIconButton(
                icon = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Minimizar reproductor",
                onClick = onCollapse,
            )
            CircleGlassIconButton(
                icon = Icons.Rounded.MoreHoriz,
                contentDescription = "Opciones de letras",
                onClick = {
                    availableSources = lyricsHelper.getAvailableSources(mediaId)
                    showOptionsOverlay = true
                },
            )
        }

        // 3. Split Body (42% Cover + Track Info / 58% Synced Karaoke or Up Next Queue)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 36.dp, end = 36.dp, top = 54.dp, bottom = 84.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(leftColumnWeight)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = if (isSplitOpen) Alignment.Start else Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isSplitOpen) 278.dp else 310.dp)
                        .aspectRatio(1f)
                        .shadow(elevation = 24.dp, shape = RoundedCornerShape(16.dp), clip = false)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF1A1618)),
                ) {
                    AsyncImage(
                        model = mediaMetadata?.thumbnailUrl,
                        contentDescription = mediaMetadata?.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    text = mediaMetadata?.title.orEmpty(),
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 320.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = mediaMetadata?.artists?.joinToString { it.name }.orEmpty(),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 320.dp),
                )
            }

            if (isSplitOpen) {
                Box(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = rightPanel,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
                        label = "rightPanelSwitch",
                    ) { panel ->
                        when (panel) {
                            RightPanelMode.LYRICS -> {
                                when {
                                    isFetchingLyrics && parsedBundle.entries.isEmpty() -> {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            CircularProgressIndicator(
                                                color = KaraokeAccentOrange,
                                                strokeWidth = 3.dp,
                                                modifier = Modifier.size(36.dp),
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            Text(
                                                text = "Buscando letras...",
                                                color = Color.White.copy(alpha = 0.78f),
                                                fontSize = 16.sp,
                                            )
                                        }
                                    }
                                    parsedBundle.entries.isEmpty() -> {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Text(
                                                text = "No se encontraron letras para esta canción",
                                                color = Color.White.copy(alpha = 0.78f),
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Surface(
                                                color = Color.White.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(24.dp),
                                                modifier = Modifier.tvFocusable(
                                                    shape = RoundedCornerShape(24.dp),
                                                    onClick = {
                                                        val meta = mediaMetadata ?: return@tvFocusable
                                                        coroutineScope.launch(Dispatchers.IO) {
                                                            isFetchingLyrics = true
                                                            lyricsHelper.clearSongCache(meta.id)
                                                            val fetched = lyricsHelper.getLyrics(meta)
                                                            if (fetched.lyrics != LYRICS_NOT_FOUND || fetched.allProvidersAnswered) {
                                                                database.query {
                                                                    upsert(LyricsEntity(meta.id, fetched.lyrics, fetched.provider))
                                                                }
                                                            }
                                                            availableSources = lyricsHelper.getAvailableSources(meta.id)
                                                            isFetchingLyrics = false
                                                        }
                                                    },
                                                ),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Refresh,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                    Text(
                                                        text = "Reintentar",
                                                        color = Color.White,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 15.sp,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    else -> {
                                        BetterKaraokeView(
                                            entries = parsedBundle.entries,
                                            hasWordTimings = parsedBundle.hasWordTimings,
                                            isSynced = parsedBundle.isSynced,
                                            isPlaying = isPlaying,
                                            mediaId = mediaId,
                                            lyricsOffsetMs = lyricsOffsetMs,
                                            positionProvider = { playerConnection.player.currentPosition.coerceAtLeast(0L) },
                                            onSeek = { targetMs ->
                                                val adjusted = (targetMs - lyricsOffsetMs).coerceAtLeast(0L)
                                                playerConnection.seekTo(adjusted)
                                            },
                                        )
                                    }
                                }
                            }
                            RightPanelMode.QUEUE -> {
                                val queueListState = rememberLazyListState()
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Text(
                                        text = "A continuación",
                                        color = Color.White,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(bottom = 12.dp, start = 8.dp),
                                    )
                                    LazyColumn(
                                        state = queueListState,
                                        contentPadding = PaddingValues(bottom = 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        itemsIndexed(queueWindows) { idx, window ->
                                            val itemMeta = window.mediaItem.metadata
                                            val isCurrent = idx == currentWindowIndex
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .tvFocusable(
                                                        shape = RoundedCornerShape(12.dp),
                                                        onClick = {
                                                            playerConnection.player.seekToDefaultPosition(window.firstPeriodIndex)
                                                            playerConnection.player.playWhenReady = true
                                                        },
                                                    )
                                                    .background(
                                                        if (isCurrent) KaraokeAccentOrange.copy(alpha = 0.20f)
                                                        else Color.White.copy(alpha = 0.06f),
                                                        RoundedCornerShape(12.dp),
                                                    )
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                AsyncImage(
                                                    model = itemMeta?.thumbnailUrl,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .clip(RoundedCornerShape(8.dp)),
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = itemMeta?.title.orEmpty(),
                                                        color = if (isCurrent) KaraokeAccentOrange else Color.White,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 15.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = itemMeta?.artists?.joinToString { it.name }.orEmpty(),
                                                        color = Color.White.copy(alpha = 0.68f),
                                                        fontSize = 13.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                if (isCurrent) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.GraphicEq,
                                                        contentDescription = null,
                                                        tint = KaraokeAccentOrange,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            RightPanelMode.HIDDEN -> Unit
                        }
                    }
                }
            }
        }

        // 4. Bottom Translucent Control Bar matching ytm-rs proportions
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(74.dp)
                .background(Color(0xCC0D0A0C)),
        ) {
            HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.12f))
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // Left mini track block + Like
                Row(
                    modifier = Modifier.weight(0.32f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AsyncImage(
                        model = mediaMetadata?.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1F1A1C)),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mediaMetadata?.title.orEmpty(),
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.basicMarquee(),
                        )
                        val subtitle = buildString {
                            append(mediaMetadata?.artists?.joinToString { it.name }.orEmpty())
                            val album = mediaMetadata?.album?.title
                            if (!album.isNullOrBlank()) {
                                append(" • ")
                                append(album)
                            }
                        }
                        Text(
                            text = subtitle,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BarIconButton(
                        icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        tint = if (isLiked) KaraokeAccentOrange else Color.White.copy(alpha = 0.85f),
                        contentDescription = "Me gusta",
                        onClick = { playerConnection.toggleLike() },
                    )
                }

                // Center transport controls with #FF931F Play/Pause circle
                Row(
                    modifier = Modifier.weight(0.30f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BarIconButton(
                        icon = Icons.Rounded.Shuffle,
                        tint = if (shuffleEnabled) KaraokeAccentOrange else Color.White.copy(alpha = 0.72f),
                        activeDot = shuffleEnabled,
                        contentDescription = "Aleatorio",
                        onClick = {
                            playerConnection.player.shuffleModeEnabled = !shuffleEnabled
                        },
                    )
                    Spacer(Modifier.width(6.dp))
                    BarIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        tint = Color.White,
                        contentDescription = "Anterior",
                        onClick = { playerConnection.seekToPrevious() },
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .focusRequester(playPauseFocusRequester)
                            .tvFocusable(
                                shape = CircleShape,
                                focusColor = Color.White,
                                focusScale = 1.09f,
                                onClick = { playerConnection.togglePlayPause() },
                            )
                            .background(KaraokeAccentOrange, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                            tint = Color(0xFF140D04),
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    BarIconButton(
                        icon = Icons.Rounded.SkipNext,
                        tint = Color.White,
                        contentDescription = "Siguiente",
                        onClick = { playerConnection.seekToNext() },
                    )
                    Spacer(Modifier.width(6.dp))
                    BarIconButton(
                        icon = if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        tint = if (repeatMode != Player.REPEAT_MODE_OFF) KaraokeAccentOrange else Color.White.copy(alpha = 0.72f),
                        activeDot = repeatMode != Player.REPEAT_MODE_OFF,
                        contentDescription = "Repetir",
                        onClick = { playerConnection.player.toggleRepeatMode() },
                    )
                }

                // Right time, D-pad seek bar, Lyrics, Translation, Queue & Collapse buttons
                Row(
                    modifier = Modifier.weight(0.38f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${makeTimeString(positionMs)} / ${makeTimeString(durationMs)}",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(10.dp))
                    DpadSeekProgressBar(
                        positionMs = positionMs,
                        durationMs = durationMs,
                        onSeekBy = { deltaMs ->
                            val target = (playerConnection.player.currentPosition + deltaMs).coerceIn(
                                0L,
                                durationMs.coerceAtLeast(deltaMs.coerceAtLeast(0L)),
                            )
                            playerConnection.seekTo(target)
                        },
                        onTogglePlay = { playerConnection.togglePlayPause() },
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(min = 72.dp, max = 140.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    BarIconButton(
                        icon = Icons.Rounded.Lyrics,
                        tint = if (rightPanel == RightPanelMode.LYRICS) KaraokeAccentOrange else Color.White.copy(alpha = 0.80f),
                        activeDot = rightPanel == RightPanelMode.LYRICS,
                        contentDescription = "Letras",
                        onClick = {
                            rightPanel = if (rightPanel == RightPanelMode.LYRICS) RightPanelMode.HIDDEN else RightPanelMode.LYRICS
                        },
                    )
                    BarIconButton(
                        icon = Icons.Rounded.Translate,
                        tint = if (autoTranslate) KaraokeAccentOrange else Color.White.copy(alpha = 0.78f),
                        activeDot = autoTranslate,
                        contentDescription = "Traducción automática",
                        onClick = { onAutoTranslateChange(!autoTranslate) },
                    )
                    BarIconButton(
                        icon = Icons.Rounded.QueueMusic,
                        tint = if (rightPanel == RightPanelMode.QUEUE) KaraokeAccentOrange else Color.White.copy(alpha = 0.80f),
                        activeDot = rightPanel == RightPanelMode.QUEUE,
                        contentDescription = "Cola",
                        onClick = {
                            rightPanel = if (rightPanel == RightPanelMode.QUEUE) RightPanelMode.LYRICS else RightPanelMode.QUEUE
                        },
                    )
                }
            }
        }

        // 5. Options Overlay (`...` button): provider switcher, sync offset, translation language, Kawarp toggle
        AnimatedVisibility(
            visible = showOptionsOverlay,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
        ) {
            KaraokeOptionsOverlay(
                currentProvider = currentLyrics?.provider.orEmpty(),
                availableSources = availableSources,
                lyricsOffsetMs = lyricsOffsetMs.toInt(),
                autoTranslate = autoTranslate,
                targetLang = targetLang,
                kawarpAnimated = kawarpAnimated,
                onSelectSource = { source ->
                    val meta = mediaMetadata ?: return@KaraokeOptionsOverlay
                    coroutineScope.launch(Dispatchers.IO) {
                        database.query {
                            upsert(
                                LyricsEntity(
                                    id = meta.id,
                                    lyrics = source.lyrics,
                                    provider = source.providerName,
                                ),
                            )
                        }
                    }
                    showOptionsOverlay = false
                },
                onRefreshLyrics = {
                    val meta = mediaMetadata ?: return@KaraokeOptionsOverlay
                    showOptionsOverlay = false
                    coroutineScope.launch(Dispatchers.IO) {
                        isFetchingLyrics = true
                        lyricsHelper.clearSongCache(meta.id)
                        val fetched = lyricsHelper.getLyrics(meta)
                        if (fetched.lyrics != LYRICS_NOT_FOUND || fetched.allProvidersAnswered) {
                            database.query {
                                upsert(LyricsEntity(meta.id, fetched.lyrics, fetched.provider))
                            }
                        }
                        availableSources = lyricsHelper.getAvailableSources(meta.id)
                        isFetchingLyrics = false
                    }
                },
                onAdjustOffset = { deltaMs ->
                    val songEntity = currentSong?.song ?: return@KaraokeOptionsOverlay
                    val newOffset = if (deltaMs == 0) 0 else (songEntity.lyricsOffset + deltaMs).coerceIn(-5000, 5000)
                    coroutineScope.launch(Dispatchers.IO) {
                        database.query {
                            upsert(songEntity.copy(lyricsOffset = newOffset))
                        }
                    }
                },
                onToggleTranslate = { onAutoTranslateChange(!autoTranslate) },
                onSelectLang = { lang -> onTargetLangChange(lang) },
                onToggleKawarp = { kawarpAnimated = !kawarpAnimated },
                onDismiss = { showOptionsOverlay = false },
            )
        }
    }
}

private data class ParsedLyricsBundle(
    val entries: List<LyricsEntry>,
    val isSynced: Boolean,
    val hasWordTimings: Boolean,
)

@Composable
private fun CircleGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .tvFocusable(
                shape = CircleShape,
                focusScale = 1.08f,
                onClick = onClick,
            )
            .background(Color.White.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun BarIconButton(
    icon: ImageVector,
    tint: Color,
    contentDescription: String,
    activeDot: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .tvFocusable(
                    shape = CircleShape,
                    focusScale = 1.10f,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (activeDot) KaraokeAccentOrange else Color.Transparent),
        )
    }
}

@Composable
private fun DpadSeekProgressBar(
    positionMs: Long,
    durationMs: Long,
    onSeekBy: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    Box(
        modifier = modifier
            .height(22.dp)
            .tvFocusable(
                shape = RoundedCornerShape(10.dp),
                focusScale = 1.04f,
                onClick = onTogglePlay,
            )
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                        onSeekBy(-10_000L)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                        onSeekBy(10_000L)
                        true
                    }
                    else -> false
                }
            }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.24f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(KaraokeAccentOrange),
            )
        }
    }
}

@Composable
private fun KaraokeOptionsOverlay(
    currentProvider: String,
    availableSources: List<SongLyricsSource>,
    lyricsOffsetMs: Int,
    autoTranslate: Boolean,
    targetLang: String,
    kawarpAnimated: Boolean,
    onSelectSource: (SongLyricsSource) -> Unit,
    onRefreshLyrics: () -> Unit,
    onAdjustOffset: (Int) -> Unit,
    onToggleTranslate: () -> Unit,
    onSelectLang: (String) -> Unit,
    onToggleKawarp: () -> Unit,
    onDismiss: () -> Unit,
) {
    val closeFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { closeFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = Color(0xEE181418),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .widthIn(min = 420.dp, max = 560.dp)
                .heightIn(max = 460.dp)
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)),
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Opciones de Karaoke",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .focusRequester(closeFocusRequester)
                            .tvFocusable(shape = CircleShape, onClick = onDismiss)
                            .background(Color.White.copy(alpha = 0.12f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cerrar",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Offset adjustment
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Ajuste de sincronización",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 15.sp,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OptionChip(label = "-250ms", onClick = { onAdjustOffset(-250) })
                        OptionChip(
                            label = "${if (lyricsOffsetMs >= 0) "+" else ""}${lyricsOffsetMs}ms",
                            selected = lyricsOffsetMs == 0,
                            onClick = { onAdjustOffset(0) },
                        )
                        OptionChip(label = "+250ms", onClick = { onAdjustOffset(250) })
                    }
                }

                // Translation toggle + target language chips
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Traducción automática",
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 15.sp,
                        )
                        OptionChip(
                            label = if (autoTranslate) "Activada" else "Desactivada",
                            selected = autoTranslate,
                            onClick = onToggleTranslate,
                        )
                    }
                    if (autoTranslate) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("es" to "ES", "en" to "EN", "pt" to "PT", "fr" to "FR", "ja" to "JA").forEach { (code, label) ->
                                OptionChip(
                                    label = label,
                                    selected = targetLang.equals(code, ignoreCase = true),
                                    onClick = { onSelectLang(code) },
                                )
                            }
                        }
                    }
                }

                // Kawarp background animation toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Fondo animado Kawarp",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 15.sp,
                    )
                    OptionChip(
                        label = if (kawarpAnimated) "GPU Activa" else "Estático",
                        selected = kawarpAnimated,
                        onClick = onToggleKawarp,
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Fuentes de letras (${availableSources.size})",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OptionChip(
                        label = "Buscar de nuevo",
                        onClick = onRefreshLyrics,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    availableSources.forEach { src ->
                        val isSelected = src.providerName == currentProvider
                        val tierTag = when (src.tier) {
                            LyricsSyncTier.WORD_SYNCED -> "Palabra"
                            LyricsSyncTier.LINE_SYNCED -> "Línea"
                            LyricsSyncTier.ORIGINAL_RETIMED -> "Re-sincronizada"
                            LyricsSyncTier.PLAIN -> "Texto"
                            LyricsSyncTier.NONE -> ""
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusable(
                                    shape = RoundedCornerShape(10.dp),
                                    onClick = { onSelectSource(src) },
                                )
                                .background(
                                    if (isSelected) KaraokeAccentOrange.copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.08f),
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = LyricsProviderRegistry.getDisplayName(src.providerName),
                                color = if (isSelected) KaraokeAccentOrange else Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = tierTag,
                                color = Color.White.copy(alpha = 0.70f),
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .tvFocusable(
                shape = RoundedCornerShape(16.dp),
                onClick = onClick,
            )
            .background(
                if (selected) KaraokeAccentOrange else Color.White.copy(alpha = 0.14f),
                RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = if (selected) Color(0xFF140D04) else Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
        )
    }
}

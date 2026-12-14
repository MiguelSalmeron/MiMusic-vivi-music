/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.animation.ValueAnimator
import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.music.vivi.LocalPlayerConnection
import com.music.vivi.R
import com.music.vivi.ui.screens.wrapped.components.LocalReduceMotion
import com.music.vivi.ui.screens.wrapped.components.StoryProgressBar
import com.music.vivi.ui.screens.wrapped.components.StoryTapOverlay
import com.music.vivi.ui.screens.wrapped.components.StoryTopHeader
import com.music.vivi.ui.screens.wrapped.components.WrappedBackground
import com.music.vivi.ui.screens.wrapped.pages.ComparisonPage
import com.music.vivi.ui.screens.wrapped.pages.ConclusionPage
import com.music.vivi.ui.screens.wrapped.pages.ListenerProfilePage
import com.music.vivi.ui.screens.wrapped.pages.PlaylistPage
import com.music.vivi.ui.screens.wrapped.pages.RecapMinutesPage
import com.music.vivi.ui.screens.wrapped.pages.SurpriseFactPage
import com.music.vivi.ui.screens.wrapped.pages.TopPlaylistPage
import com.music.vivi.ui.screens.wrapped.pages.WrappedIntro
import com.music.vivi.ui.screens.wrapped.pages.WrappedTop5AlbumsScreen
import com.music.vivi.ui.screens.wrapped.pages.WrappedTop5ArtistsScreen
import com.music.vivi.ui.screens.wrapped.pages.WrappedTop5SongsScreen
import com.music.vivi.ui.screens.wrapped.pages.WrappedTopAlbumScreen
import com.music.vivi.ui.screens.wrapped.pages.WrappedTopArtistScreen
import com.music.vivi.ui.screens.wrapped.pages.WrappedTopSongScreen
import com.music.vivi.ui.screens.wrapped.pages.WrappedTotalAlbumsScreen
import com.music.vivi.ui.screens.wrapped.pages.WrappedTotalArtistsScreen
import com.music.vivi.ui.screens.wrapped.pages.WrappedTotalSongsScreen
import com.music.vivi.ui.theme.OutfitFontFamily
import com.music.vivi.ui.theme.getTypography
import com.music.vivi.ui.utils.shareBitmapAsPng
import com.music.vivi.utils.isTv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.math.absoluteValue

private val storyTypography = getTypography(brandFont = OutfitFontFamily, plainFont = OutfitFontFamily)

@Composable
fun WrappedScreen(periodKey: String, navController: NavController) {
    val viewModel: WrappedViewModel = hiltViewModel(key = periodKey)
    val period = viewModel.period
    val openYear = (period as? RecapPeriod.Year)?.takeUnless { it.isClosed }
    val membershipRevision by viewModel.manager.membershipRevision.collectAsStateWithLifecycle()
    val playlistRevision = when (period) {
        is RecapPeriod.Week, is RecapPeriod.Month -> 0L
        else -> membershipRevision
    }
    LaunchedEffect(periodKey, playlistRevision) {
        if (openYear == null) viewModel.prepareRecap()
    }

    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val playerConnection = LocalPlayerConnection.current
    val restrictPortrait = LocalConfiguration.current.screenWidthDp < 600
    val windowInfo = LocalWindowInfo.current
    val activity = view.context as? Activity
    val audioService = remember(periodKey, context) { WrappedAudioService(context) }
    var lifecycleResumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var mainPlayerWasPlaying by remember { mutableStateOf(false) }
    val reduceMotion = remember(lifecycleResumed) { !ValueAnimator.areAnimatorsEnabled() }

    fun pauseMainPlayer() {
        if (playerConnection?.isPlaying?.value == true) {
            mainPlayerWasPlaying = true
            playerConnection.pause()
        }
    }

    fun restoreMainPlayer() {
        if (mainPlayerWasPlaying) {
            playerConnection?.play()
            mainPlayerWasPlaying = false
        }
    }

    DisposableEffect(activity, lifecycle, audioService) {
        val window = activity?.window
        val wasKeepingScreenOn = window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        val systemBars = WindowInsetsCompat.Type.systemBars()
        insetsController?.hide(systemBars)

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    lifecycleResumed = false
                    audioService.pause()
                }
                Lifecycle.Event.ON_RESUME -> lifecycleResumed = true
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)

        onDispose {
            if (!wasKeepingScreenOn) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController?.show(systemBars)
            lifecycle.removeObserver(observer)
            audioService.release()
            restoreMainPlayer()
        }
    }

    DisposableEffect(activity, restrictPortrait) {
        val originalOrientation = activity?.requestedOrientation
        if (restrictPortrait && !context.isTv()) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        onDispose {
            if (originalOrientation != null) activity?.requestedOrientation = originalOrientation
        }
    }

    CompositionLocalProvider(
        LocalWrappedManager provides viewModel.manager,
        LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(typography = storyTypography) {
            WrappedScreenContent(
                viewModel = viewModel,
                openYear = openYear,
                audioService = audioService,
                navController = navController,
                isForeground = lifecycleResumed && windowInfo.isWindowFocused,
                onUnmute = ::pauseMainPlayer,
                onMute = ::restoreMainPlayer,
            )
        }
    }
}

@Composable
private fun WrappedScreenContent(
    viewModel: WrappedViewModel,
    openYear: RecapPeriod.Year?,
    audioService: WrappedAudioService,
    navController: NavController,
    isForeground: Boolean,
    onUnmute: () -> Unit,
    onMute: () -> Unit,
) {
    val context = LocalContext.current
    val windowInfo = LocalWindowInfo.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val reduceMotion = LocalReduceMotion.current
    val period = viewModel.period
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resumePage by viewModel.resumePage.collectAsStateWithLifecycle()
    val isMuted by audioService.isMuted.collectAsStateWithLifecycle()

    val ready = openYear == null && state.isDataReady && state.period?.key == period?.key
    val slides = if (ready) state.slides else emptyList()
    val pagerState = rememberPagerState(pageCount = { slides.size.coerceAtLeast(1) })
    var resumeApplied by rememberSaveable { mutableStateOf(false) }
    var isHolding by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    var isClosing by remember { mutableStateOf(false) }
    val page = pagerState.settledPage.coerceIn(0, slides.lastIndex.coerceAtLeast(0))
    val activeSlide = slides.getOrNull(page)?.takeIf { resumeApplied }
    val audioPaused = !isForeground || isHolding || isSharing || isClosing ||
        pagerState.isScrollInProgress || activeSlide == null
    val track = activeSlide?.let { state.trackMap[it] }
    val coverUrl = activeSlide?.let { slideCoverUrl(it, state) }
    val periodLabel = period?.label(context).orEmpty()
    val shareError = stringResource(R.string.recap_share_failed)

    LaunchedEffect(resumePage, slides.size) {
        val target = resumePage ?: return@LaunchedEffect
        if (!resumeApplied && slides.isNotEmpty()) {
            val resumablePage = target.takeIf { it in 0 until slides.lastIndex } ?: 0
            pagerState.scrollToPage(resumablePage)
            resumeApplied = true
        }
    }
    LaunchedEffect(activeSlide, page, slides.size) {
        if (activeSlide != null) viewModel.onPageChanged(page, slides.size)
    }
    LaunchedEffect(isMuted, activeSlide != null) {
        if (!isMuted && activeSlide != null) onUnmute()
    }
    LaunchedEffect(audioPaused) {
        if (audioPaused) audioService.pause() else audioService.resume()
    }
    LaunchedEffect(activeSlide, track) {
        if (activeSlide != null) audioService.playTrack(track)
    }

    fun moveToPage(target: Int) {
        if (!resumeApplied || target !in slides.indices || pagerState.isScrollInProgress || isSharing || isClosing) return
        scope.launch {
            if (reduceMotion) pagerState.scrollToPage(target) else pagerState.animateScrollToPage(target)
        }
    }

    fun closeRecap() {
        if (isClosing) return
        isClosing = true
        scope.launch {
            if (activeSlide != null) viewModel.onClose(page, slides.size)
            navController.popBackStack()
        }
    }

    fun shareSlide() {
        val slide = activeSlide ?: return
        if (isSharing || isClosing || pagerState.isScrollInProgress) return
        val sharedState = state
        isSharing = true
        audioService.pause()
        scope.launch {
            try {
                val bitmap = RecapShareRenderer.render(context, sharedState, slide)
                try {
                    shareBitmapAsPng(context, bitmap, "recap-${slide.name.lowercase()}")
                } finally {
                    bitmap.recycle()
                }
                withTimeoutOrNull(1_500) {
                    snapshotFlow { windowInfo.isWindowFocused }.first { !it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("WrappedScreen").e(e, "Could not share recap slide")
                launch { snackbar.showSnackbar(shareError) }
            } finally {
                isSharing = false
            }
        }
    }

    BackHandler(onBack = ::closeRecap)

    Box(Modifier.fillMaxSize()) {
        WrappedBackground(coverUrl, Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().displayCutoutPadding()) {
            if (slides.isNotEmpty()) {
                StoryProgressBar(
                    page = page,
                    pageCount = slides.size,
                    durationMillis = when (activeSlide) {
                        null, RecapSlideType.SUMMARY, RecapSlideType.PLAYLIST -> null
                        else -> if (period?.isWrapped == true) 7_000 else 5_500
                    },
                    isPaused = audioPaused,
                    onAdvance = { moveToPage(page + 1) },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
            }
            StoryTopHeader(
                periodLabel = periodLabel,
                isWrapped = period?.isWrapped == true,
                isHolding = isHolding,
                isMuted = isMuted,
                canShare = activeSlide != null,
                isSharing = isSharing,
                onShare = ::shareSlide,
                onToggleAudio = if (activeSlide == null) null else {
                    {
                        val wasMuted = isMuted
                        if (wasMuted) onUnmute()
                        audioService.toggleMute()
                        if (!wasMuted) onMute()
                    }
                },
                onClose = ::closeRecap,
                modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp),
            )

            if (ready && (state.needsBackfill || state.localOnly)) {
                Text(
                    text = stringResource(
                        if (state.needsBackfill) R.string.mimusic_needs_backfill_banner
                        else R.string.mimusic_local_only_banner,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            val belowThreshold = state.belowThreshold
            when {
                openYear != null -> StoryUnavailable(
                    title = stringResource(R.string.recap_story_year_open_title),
                    description = stringResource(R.string.recap_story_year_open_body, openYear.year + 1),
                    onClose = ::closeRecap,
                )

                period == null -> StoryUnavailable(
                    title = stringResource(R.string.recap_story_unavailable),
                    onClose = ::closeRecap,
                )

                !ready -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }

                belowThreshold != null -> StoryUnavailable(
                    title = stringResource(R.string.recap_below_threshold_title),
                    description = stringResource(
                        R.string.recap_below_threshold_body,
                        belowThreshold.missingMinutes,
                        belowThreshold.missingSongs,
                    ),
                    onClose = ::closeRecap,
                )

                slides.isEmpty() -> StoryUnavailable(
                    title = stringResource(R.string.recap_story_unavailable),
                    onClose = ::closeRecap,
                )

                else -> StoryTapOverlay(
                    onPrevious = if (page > 0 && !isSharing) ({ moveToPage(page - 1) }) else null,
                    onNext = if (page < slides.lastIndex && !isSharing) ({ moveToPage(page + 1) }) else null,
                    onHoldChanged = { isHolding = it },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = resumeApplied && !isSharing && !isClosing,
                        key = { slides[it] },
                    ) { index ->
                        Box(
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                if (!resumeApplied) {
                                    alpha = 0f
                                } else if (!reduceMotion) {
                                    val offset = pagerState.getOffsetDistanceInPages(index).coerceIn(-1f, 1f)
                                    val distance = offset.absoluteValue
                                    scaleX = 1f - 0.05f * distance
                                    scaleY = scaleX
                                    translationX = 14.dp.toPx() * offset
                                    alpha = 1f - 0.15f * distance
                                }
                            },
                        ) {
                            StoryPage(
                                slide = slides[index],
                                state = state,
                                periodLabel = periodLabel,
                                isVisible = resumeApplied && index == page,
                                onContinue = { moveToPage(index + 1) },
                                onClose = ::closeRecap,
                                onOpenArtist = { navController.navigate("artist/$it") },
                                onOpenAlbum = { navController.navigate("album/$it") },
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        )
    }
}

@Composable
private fun StoryPage(
    slide: RecapSlideType,
    state: WrappedState,
    periodLabel: String,
    isVisible: Boolean,
    onContinue: () -> Unit,
    onClose: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
) {
    when (slide) {
        RecapSlideType.WELCOME -> WrappedIntro(periodLabel, isVisible, onContinue)
        RecapSlideType.MINUTES -> {
            val message = remember(state.totalMinutes) { WrappedRepository.getMessage(state.totalMinutes) }
            RecapMinutesPage(message, state.totalMinutes, isVisible, onContinue)
        }
        RecapSlideType.TOTAL_SONGS -> WrappedTotalSongsScreen(state.uniqueSongCount, isVisible)
        RecapSlideType.TOP_SONG -> WrappedTopSongScreen(state.topSongs.firstOrNull(), isVisible)
        RecapSlideType.TOP5_SONGS -> WrappedTop5SongsScreen(state.topSongs, isVisible)
        RecapSlideType.TOTAL_ALBUMS -> WrappedTotalAlbumsScreen(state.totalAlbums, isVisible)
        RecapSlideType.TOP_ALBUM -> WrappedTopAlbumScreen(state.topAlbum, isVisible)
        RecapSlideType.TOP5_ALBUMS -> WrappedTop5AlbumsScreen(state.top5Albums, isVisible)
        RecapSlideType.TOTAL_ARTISTS -> WrappedTotalArtistsScreen(state.uniqueArtistCount, isVisible)
        RecapSlideType.TOP_ARTIST -> WrappedTopArtistScreen(state.topArtists.firstOrNull(), isVisible)
        RecapSlideType.TOP5_ARTISTS -> WrappedTop5ArtistsScreen(state.topArtists, isVisible)
        RecapSlideType.COMPARISON -> state.comparison?.let { ComparisonPage(it, isVisible) }
        RecapSlideType.PROFILE -> state.listenerProfile?.let { ListenerProfilePage(it, isVisible) }
        RecapSlideType.SURPRISE -> state.surpriseFact?.let { SurpriseFactPage(it, isVisible) }
        RecapSlideType.TOP_PLAYLIST -> TopPlaylistPage(state.topPlaylist, isVisible)
        RecapSlideType.PLAYLIST -> PlaylistPage(state, isVisible)
        RecapSlideType.SUMMARY -> ConclusionPage(state, isVisible, onClose, onOpenArtist, onOpenAlbum)
    }
}

@Composable
private fun StoryUnavailable(
    title: String,
    description: String? = null,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
        }
        TextButton(onClick = onClose) {
            Text(stringResource(R.string.recap_back), color = Color.White)
        }
    }
}

internal fun slideCoverUrl(slide: RecapSlideType, state: WrappedState): String? {
    val song = state.topSongs.firstNotNullOfOrNull { it.thumbnailUrl.takeIf(String::isNotBlank) }
    val artist = state.topArtists.firstNotNullOfOrNull { it.thumbnailUrl?.takeIf(String::isNotBlank) }
    val album = state.topAlbum?.thumbnailUrl ?: state.top5Albums.firstNotNullOfOrNull { it.thumbnailUrl }
    val cover = when (slide) {
        RecapSlideType.TOP_ARTIST, RecapSlideType.TOP5_ARTISTS, RecapSlideType.TOTAL_ARTISTS -> artist
        RecapSlideType.TOP_ALBUM, RecapSlideType.TOP5_ALBUMS, RecapSlideType.TOTAL_ALBUMS -> album
        RecapSlideType.TOP_PLAYLIST -> state.topPlaylist?.thumbnailUrl
        RecapSlideType.PROFILE -> when (state.listenerProfile?.kind) {
            ListenerProfileKind.ALBUMS -> album
            ListenerProfileKind.DEVOTED -> artist
            else -> song
        }
        else -> song
    }
    return cover?.takeIf(String::isNotBlank) ?: song ?: artist ?: album?.takeIf(String::isNotBlank)
}

@Preview(widthDp = 360, heightDp = 780, locale = "es")
@Composable
private fun StoryPlayerPreview() {
    CompositionLocalProvider(LocalReduceMotion provides true) {
        MaterialTheme(typography = storyTypography) {
            Box(Modifier.fillMaxSize()) {
                WrappedBackground(null, Modifier.matchParentSize())
                Column {
                    StoryProgressBar(
                        page = 1,
                        pageCount = 5,
                        durationMillis = 5_500,
                        isPaused = true,
                        onAdvance = {},
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    )
                    StoryTopHeader(
                        periodLabel = "Noviembre 2026",
                        isWrapped = false,
                        isHolding = false,
                        isMuted = true,
                        canShare = true,
                        isSharing = false,
                        onShare = {},
                        onToggleAudio = {},
                        onClose = {},
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    RecapMinutesPage(null, 2_456, true, {})
                }
            }
        }
    }
}

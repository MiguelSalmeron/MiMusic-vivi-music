/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.navigation.NavController
import com.music.vivi.LocalPlayerConnection
import com.music.vivi.R
import com.music.vivi.constants.AccountNameKey
import com.music.vivi.ui.screens.wrapped.codice.CodiceAnimationEngine
import com.music.vivi.ui.screens.wrapped.codice.CodiceAssetStore
import com.music.vivi.ui.screens.wrapped.codice.CodiceCanvasPainter
import com.music.vivi.ui.screens.wrapped.codice.CodiceCardBinder
import com.music.vivi.ui.screens.wrapped.codice.CodiceCardSlug
import com.music.vivi.ui.screens.wrapped.codice.CodiceCardView
import com.music.vivi.ui.screens.wrapped.codice.CodiceShareExporter
import com.music.vivi.ui.screens.wrapped.codice.CodiceThemeResolver
import com.music.vivi.ui.screens.wrapped.components.LocalReduceMotion
import com.music.vivi.ui.screens.wrapped.components.StoryProgressBar
import com.music.vivi.ui.screens.wrapped.components.StoryTapOverlay
import com.music.vivi.ui.screens.wrapped.components.StoryTopHeader
import com.music.vivi.ui.theme.OutfitFontFamily
import com.music.vivi.ui.theme.getTypography
import com.music.vivi.ui.utils.shareBitmapAsPng
import com.music.vivi.utils.isTv
import com.music.vivi.utils.rememberPreference
import com.music.vivi.viewmodels.HomeViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.math.absoluteValue

private val storyTypography = getTypography(brandFont = OutfitFontFamily, plainFont = OutfitFontFamily)

private fun isSystemReduceMotionEnabled(context: Context): Boolean {
    if (!ValueAnimator.areAnimatorsEnabled()) return true
    val scale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    return scale == 0f
}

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
    val audioService = remember(periodKey, context) { WrappedAudioService(context.applicationContext) }
    var lifecycleResumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    val reduceMotion = remember(lifecycleResumed, context) { isSystemReduceMotionEnabled(context) }

    val (accountNamePref, _) = rememberPreference(AccountNameKey, "")
    val activityHomeViewModel: HomeViewModel? = (activity as? ComponentActivity)?.let { hiltViewModel(it) }
    val accountImageUrl by (activityHomeViewModel?.accountImageUrl ?: remember {
        kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    }).collectAsStateWithLifecycle()
    val homeAccountName by (activityHomeViewModel?.accountName ?: remember {
        kotlinx.coroutines.flow.MutableStateFlow("")
    }).collectAsStateWithLifecycle()
    val resolvedUserName = homeAccountName.takeIf { it.isNotBlank() } ?: accountNamePref.takeIf { it.isNotBlank() }

    DisposableEffect(playerConnection, periodKey) {
        val pausedConnection = playerConnection?.takeIf { connection ->
            val cast = connection.service.castConnectionHandler
            if (cast?.isCasting?.value == true) {
                cast.castIsPlaying.value
            } else {
                connection.service.isPlayerReady.value && connection.player.playWhenReady &&
                    connection.player.playbackState != Player.STATE_ENDED
            }
        }
        pausedConnection?.pause()
        onDispose { pausedConnection?.play() }
    }

    DisposableEffect(activity, lifecycle, audioService) {
        val window = activity?.window
        val wasKeepingScreenOn = window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = insetsController?.isAppearanceLightStatusBars
        val prevLightNav = insetsController?.isAppearanceLightNavigationBars
        insetsController?.isAppearanceLightStatusBars = true
        insetsController?.isAppearanceLightNavigationBars = true

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    lifecycleResumed = false
                    audioService.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    lifecycleResumed = true
                    audioService.resume()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            audioService.resume()
        }

        onDispose {
            if (!wasKeepingScreenOn) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (prevLightStatus != null) insetsController.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) insetsController.isAppearanceLightNavigationBars = prevLightNav
            lifecycle.removeObserver(observer)
            audioService.release()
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
                userName = resolvedUserName,
                userAvatarUrl = accountImageUrl,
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
    userName: String?,
    userAvatarUrl: String?,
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

    val store = remember(context) { CodiceAssetStore.get(context) }
    val tokens = remember(store) { store.tokens() }
    val codicePeriodKey = remember(period) { CodiceThemeResolver.resolvePeriodKey(period) }
    val inkColor = remember(tokens, codicePeriodKey) {
        Color(CodiceThemeResolver.resolveColorArgb("ink", codicePeriodKey, tokens))
    }
    val sepiaColor = remember(tokens, codicePeriodKey) {
        Color(CodiceThemeResolver.resolveColorArgb("sepia", codicePeriodKey, tokens))
    }
    val accentColor = remember(tokens, codicePeriodKey) {
        Color(CodiceThemeResolver.resolveAccentArgb(codicePeriodKey, tokens))
    }

    val ready = openYear == null && state.isDataReady && state.period?.key == period?.key
    val cards = remember(ready, state, tokens, userName, userAvatarUrl) {
        if (ready && state.belowThreshold == null) {
            CodiceCardBinder.buildDeck(context, state, tokens, userName, userAvatarUrl)
        } else {
            emptyList()
        }
    }
    val pagerState = rememberPagerState(pageCount = { cards.size.coerceAtLeast(1) })
    var resumeApplied by rememberSaveable { mutableStateOf(false) }
    var isHolding by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    var isClosing by remember { mutableStateOf(false) }
    val page = pagerState.settledPage.coerceIn(0, cards.lastIndex.coerceAtLeast(0))
    val activeCard = cards.getOrNull(page)?.takeIf { resumeApplied }
    val canPlayAudio = ready && state.belowThreshold == null && cards.isNotEmpty()
    val progressPaused = !isForeground || isHolding || isSharing || isClosing ||
        pagerState.isScrollInProgress || activeCard == null
    val audioPaused = !isForeground || isHolding || isSharing || isClosing || !canPlayAudio
    val mainSongId = state.topSongs.firstOrNull()?.id?.takeIf { it.isNotBlank() }
    val track = activeCard?.let { state.soundtrackFor(it.representativeSlide) } ?: mainSongId
    val periodLabel = period?.label(context).orEmpty()
    val shareError = stringResource(R.string.recap_share_failed)

    LaunchedEffect(resumePage, cards.size) {
        val target = resumePage ?: return@LaunchedEffect
        if (!resumeApplied && cards.isNotEmpty()) {
            val resumablePage = target.takeIf { it in 0 until cards.lastIndex } ?: 0
            pagerState.scrollToPage(resumablePage)
            resumeApplied = true
        }
    }
    LaunchedEffect(activeCard, page, cards.size) {
        if (activeCard != null) viewModel.onPageChanged(page, cards.size)
    }
    LaunchedEffect(audioService, canPlayAudio, track) {
        if (canPlayAudio) audioService.playTrack(track)
    }
    LaunchedEffect(audioService, audioPaused) {
        if (audioPaused) audioService.pause() else audioService.resume()
    }

    fun moveToPage(target: Int) {
        if (!resumeApplied || target !in cards.indices || pagerState.isScrollInProgress || isSharing || isClosing) return
        scope.launch {
            if (reduceMotion) {
                pagerState.scrollToPage(target)
            } else {
                val entries = store.animations().cards[cards[page].slug.slug].orEmpty()
                pagerState.animateScrollToPage(target, animationSpec = tween(CodiceAnimationEngine.pageTurnMs(entries)))
            }
        }
    }

    fun closeRecap() {
        if (isClosing) return
        isClosing = true
        scope.launch {
            if (activeCard != null) viewModel.onClose(page, cards.size)
            navController.popBackStack()
        }
    }

    fun shareCard() {
        val card = activeCard ?: return
        if (isSharing || isClosing || pagerState.isScrollInProgress) return
        isSharing = true
        audioService.pause()
        scope.launch {
            try {
                val bitmap = CodiceShareExporter.render(context, card)
                try {
                    shareBitmapAsPng(context, bitmap, "codice-${card.slug.slug}")
                } finally {
                    bitmap.recycle()
                }
                withTimeoutOrNull(1_500) {
                    snapshotFlow { windowInfo.isWindowFocused }.first { !it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("WrappedScreen").e(e, "Could not share Códice card")
                launch { snackbar.showSnackbar(shareError) }
            } finally {
                isSharing = false
            }
        }
    }

    BackHandler(onBack = ::closeRecap)

    Box(Modifier.fillMaxSize()) {
        CodicePaperBackdrop(store, Modifier.matchParentSize())

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().displayCutoutPadding()) {
            if (cards.isNotEmpty()) {
                StoryProgressBar(
                    page = page,
                    pageCount = cards.size,
                    durationMillis = when (activeCard?.slug) {
                        null, CodiceCardSlug.CIERRE -> null
                        else -> if (period?.isWrapped == true) 7_500 else 6_000
                    },
                    isPaused = progressPaused,
                    onAdvance = { moveToPage(page + 1) },
                    trackColor = inkColor.copy(alpha = 0.22f),
                    fillColor = accentColor,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
            }
            StoryTopHeader(
                periodLabel = periodLabel,
                isWrapped = period?.isWrapped == true,
                isHolding = isHolding,
                isMuted = isMuted,
                canShare = activeCard != null,
                isSharing = isSharing,
                onShare = ::shareCard,
                onToggleAudio = if (activeCard == null) null else audioService::toggleMute,
                onClose = ::closeRecap,
                contentColor = inkColor,
                badgeBackground = accentColor.copy(alpha = 0.14f),
                badgeTextColor = accentColor,
                showPeriodLabel = cards.isEmpty(),
                notice = when {
                    !ready -> null
                    state.needsBackfill -> stringResource(R.string.mimusic_needs_backfill_banner)
                    state.localOnly -> stringResource(R.string.mimusic_local_only_banner)
                    else -> null
                },
                modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp),
            )

            val belowThreshold = state.belowThreshold
            when {
                openYear != null -> StoryUnavailable(
                    title = stringResource(R.string.recap_story_year_open_title),
                    description = stringResource(R.string.recap_story_year_open_body, openYear.year + 1),
                    titleColor = inkColor,
                    bodyColor = sepiaColor,
                    actionColor = accentColor,
                    onClose = ::closeRecap,
                )

                period == null -> StoryUnavailable(
                    title = stringResource(R.string.recap_story_unavailable),
                    titleColor = inkColor,
                    bodyColor = sepiaColor,
                    actionColor = accentColor,
                    onClose = ::closeRecap,
                )

                !ready -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accentColor)
                }

                belowThreshold != null -> StoryUnavailable(
                    title = stringResource(R.string.recap_below_threshold_title),
                    description = stringResource(
                        R.string.recap_below_threshold_body,
                        belowThreshold.missingMinutes,
                        belowThreshold.missingSongs,
                    ),
                    titleColor = inkColor,
                    bodyColor = sepiaColor,
                    actionColor = accentColor,
                    onClose = ::closeRecap,
                )

                cards.isEmpty() -> StoryUnavailable(
                    title = stringResource(R.string.recap_story_unavailable),
                    titleColor = inkColor,
                    bodyColor = sepiaColor,
                    actionColor = accentColor,
                    onClose = ::closeRecap,
                )

                else -> StoryTapOverlay(
                    onPrevious = if (page > 0 && !isSharing) ({ moveToPage(page - 1) }) else null,
                    onNext = if (page < cards.lastIndex && !isSharing) ({ moveToPage(page + 1) }) else null,
                    onHoldChanged = { isHolding = it },
                    tapAnywhereToAdvance = true,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = resumeApplied && !isSharing && !isClosing,
                        key = { "${cards[it].slug.slug}-${cards[it].cardIndex}" },
                    ) { index ->
                        Box(
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                if (!resumeApplied) {
                                    alpha = 0f
                                } else if (!reduceMotion) {
                                    val offset = (index - pagerState.currentPage - pagerState.currentPageOffsetFraction)
                                        .coerceIn(-1f, 1f)
                                    val distance = offset.absoluteValue
                                    translationX = -offset * size.width * 0.92f
                                    scaleX = 1f - distance * 0.045f
                                    scaleY = scaleX
                                    alpha = if (index == pagerState.currentPage || index == pagerState.settledPage) {
                                        1f - distance
                                    } else {
                                        0f
                                    }
                                }
                            },
                        ) {
                            CodiceCardView(
                                cardData = cards[index],
                                isVisible = resumeApplied && index == pagerState.currentPage,
                                reduceMotion = reduceMotion,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
        )
    }
}

@Composable
private fun CodicePaperBackdrop(store: CodiceAssetStore, modifier: Modifier = Modifier) {
    val painter = remember(store) { CodiceCanvasPainter(store) }
    Canvas(modifier = modifier) {
        drawIntoCanvas { canvas ->
            painter.drawTiledBackground(canvas.nativeCanvas, size.width, size.height)
        }
    }
}

@Composable
private fun StoryUnavailable(
    title: String,
    description: String? = null,
    titleColor: Color,
    bodyColor: Color,
    actionColor: Color,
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
            color = titleColor,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyLarge,
                color = bodyColor,
                textAlign = TextAlign.Center,
            )
        }
        TextButton(onClick = onClose) {
            Text(stringResource(R.string.recap_back), color = actionColor)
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

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowManager
import com.music.vivi.utils.isTv
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.music.vivi.ui.screens.wrapped.components.LocalStaticBackground
import com.music.vivi.ui.screens.wrapped.components.WrappedBackground
import com.music.vivi.ui.screens.wrapped.pages.ComparisonPage
import com.music.vivi.ui.screens.wrapped.pages.ConclusionPage
import com.music.vivi.ui.screens.wrapped.pages.ListenerProfilePage
import com.music.vivi.ui.screens.wrapped.pages.PlaylistPage
import com.music.vivi.ui.screens.wrapped.pages.TopPlaylistPage
import com.music.vivi.ui.screens.wrapped.pages.RecapMinutesPage
import com.music.vivi.ui.screens.wrapped.pages.SurpriseFactPage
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
import kotlinx.coroutines.launch

@Composable
fun WrappedScreen(periodKey: String, navController: NavController) {
    val viewModel: WrappedViewModel = hiltViewModel(key = periodKey)
    val membershipRevision by viewModel.manager.membershipRevision.collectAsStateWithLifecycle()
    LaunchedEffect(periodKey, membershipRevision) { viewModel.prepareRecap() }
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerConnection = LocalPlayerConnection.current
    val configuration = LocalConfiguration.current
    val reduceMotion = remember { !android.animation.ValueAnimator.areAnimatorsEnabled() }

    val audioService = remember { WrappedAudioService(context) }
    var mainPlayerWasPlaying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val activity = view.context as? Activity
    val restrictPortrait = configuration.screenWidthDp < 600

    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        insetsController?.hide(WindowInsetsCompat.Type.systemBars())

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> audioService.pause()
                Lifecycle.Event.ON_RESUME -> audioService.resume()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            lifecycleOwner.lifecycle.removeObserver(observer)
            audioService.release()
            if (mainPlayerWasPlaying) {
                playerConnection?.play()
                mainPlayerWasPlaying = false
            }
        }
    }

    DisposableEffect(restrictPortrait) {
        val isTv = context.isTv()
        val originalOrientation = activity?.requestedOrientation
        if (restrictPortrait && !isTv) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        onDispose {
            if (!isTv) {
                activity?.requestedOrientation =
                    originalOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    CompositionLocalProvider(
        LocalWrappedManager provides viewModel.manager,
        LocalReduceMotion provides reduceMotion,
    ) {
        WrappedScreenContent(
            viewModel = viewModel,
            audioService = audioService,
            navController = navController,
            reduceMotion = reduceMotion,
            onUnmute = {
                mainPlayerWasPlaying = playerConnection?.isPlaying?.value == true
                if (mainPlayerWasPlaying) playerConnection?.pause()
            },
            onMute = {
                if (mainPlayerWasPlaying) {
                    playerConnection?.play()
                    mainPlayerWasPlaying = false
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun WrappedScreenContent(
    viewModel: WrappedViewModel,
    audioService: WrappedAudioService,
    navController: NavController,
    reduceMotion: Boolean,
    onUnmute: () -> Unit,
    onMute: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resumePage by viewModel.resumePage.collectAsStateWithLifecycle()
    val isMuted by audioService.isMuted.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val slideCount = state.slides.size.coerceAtLeast(1)
    val pagerState = rememberPagerState(pageCount = { slideCount })

    val messagePair = remember(state.totalMinutes) {
        WrappedRepository.getMessage(state.totalMinutes)
    }

    var resumeApplied by remember { mutableStateOf(false) }
    LaunchedEffect(resumePage, state.slides.size) {
        val target = resumePage
        if (!resumeApplied && target != null && state.slides.isNotEmpty()) {
            resumeApplied = true
            val page = target.coerceIn(0, state.slides.lastIndex)
            if (page > 0) {
                if (reduceMotion) pagerState.scrollToPage(page) else pagerState.animateScrollToPage(page)
            }
        }
    }

    // Only persist progress once the resume target is settled, otherwise the initial page 0
    // would overwrite the saved position before the pager scrolls back to it.
    LaunchedEffect(pagerState.currentPage, state.slides.size, resumeApplied, state.isDataReady) {
        if (!resumeApplied || !state.isDataReady || state.slides.isEmpty()) return@LaunchedEffect
        viewModel.onPageChanged(pagerState.currentPage, state.slides.size)
    }

    LaunchedEffect(pagerState.currentPage, state.trackMap) {
        val slide = state.slides.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        audioService.playTrack(state.trackMap[slide])
    }

    val scrollTo: (Int) -> Unit = { page ->
        val clamped = page.coerceIn(0, slideCount - 1)
        scope.launch {
            if (reduceMotion) pagerState.scrollToPage(clamped)
            else pagerState.animateScrollToPage(clamped)
        }
    }

    val closeRecap: () -> Unit = {
        viewModel.onClose(pagerState.currentPage, state.slides.size)
        navController.popBackStack()
    }

    BackHandler {
        if (pagerState.currentPage > 0) {
            scrollTo(pagerState.currentPage - 1)
        } else {
            closeRecap()
        }
    }

    val isWeeklyOrMonthly = state.period is RecapPeriod.Week || state.period is RecapPeriod.Month

    CompositionLocalProvider(LocalStaticBackground provides isWeeklyOrMonthly) {
        Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = closeRecap) {
                        Icon(
                            painter = painterResource(R.drawable.close),
                            contentDescription = stringResource(R.string.recap_close),
                            tint = Color.White,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (isMuted) onUnmute() else onMute()
                            audioService.toggleMute()
                        },
                    ) {
                        Icon(
                            painter = painterResource(
                                if (isMuted) R.drawable.volume_off else R.drawable.volume_up,
                            ),
                            contentDescription = stringResource(
                                if (isMuted) R.string.recap_unmute else R.string.recap_mute,
                            ),
                            tint = Color.White,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        containerColor = Color.Transparent,
    ) { paddingValues ->
        WrappedBackground {
            when {
                !state.isDataReady -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White)
                    }
                }

                state.belowThreshold != null -> {
                    val missing = state.belowThreshold!!
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.recap_below_threshold_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(
                                    R.string.recap_below_threshold_body,
                                    missing.missingMinutes,
                                    missing.missingSongs,
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                            Spacer(Modifier.height(24.dp))
                            TextButton(onClick = closeRecap) {
                                Text(stringResource(R.string.recap_back), color = Color.White)
                            }
                        }
                    }
                }

                else -> {
                    Box(Modifier.fillMaxSize()) {
                        VerticalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(paddingValues)
                                .padding(bottom = 116.dp),
                        ) { page ->
                            val isVisible = pagerState.currentPage == page
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .semantics(mergeDescendants = true) {},
                            ) {
                                when (state.slides.getOrNull(page)) {
                                    RecapSlideType.WELCOME -> WrappedIntro { scrollTo(1) }
                                    RecapSlideType.MINUTES -> RecapMinutesPage(
                                        messagePair = messagePair,
                                        totalMinutes = state.totalMinutes,
                                        isDataReady = state.isDataReady,
                                        onContinue = { scrollTo(page + 1) },
                                    )

                                    RecapSlideType.TOTAL_SONGS -> WrappedTotalSongsScreen(
                                        uniqueSongCount = state.uniqueSongCount,
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.TOP_SONG -> WrappedTopSongScreen(
                                        topSong = state.topSongs.firstOrNull(),
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.TOP5_SONGS -> WrappedTop5SongsScreen(
                                        topSongs = state.topSongs.take(5),
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.TOTAL_ALBUMS -> WrappedTotalAlbumsScreen(
                                        uniqueAlbumCount = state.totalAlbums,
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.TOP_ALBUM -> WrappedTopAlbumScreen(
                                        topAlbum = state.topAlbum,
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.TOP5_ALBUMS -> WrappedTop5AlbumsScreen(
                                        topAlbums = state.top5Albums,
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.TOTAL_ARTISTS -> WrappedTotalArtistsScreen(
                                        uniqueArtistCount = state.uniqueArtistCount,
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.TOP_ARTIST -> WrappedTopArtistScreen(
                                        topArtist = state.topArtists.firstOrNull(),
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.TOP5_ARTISTS -> WrappedTop5ArtistsScreen(
                                        topArtists = state.topArtists,
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.COMPARISON -> state.comparison?.let {
                                        ComparisonPage(comparison = it)
                                    }

                                    RecapSlideType.PROFILE -> state.listenerProfile?.let {
                                        ListenerProfilePage(profile = it)
                                    }

                                    RecapSlideType.SURPRISE -> state.surpriseFact?.let {
                                        SurpriseFactPage(fact = it)
                                    }

                                    RecapSlideType.TOP_PLAYLIST -> TopPlaylistPage(
                                        topPlaylist = state.topPlaylist,
                                        isVisible = isVisible,
                                    )

                                    RecapSlideType.PLAYLIST -> PlaylistPage()

                                    RecapSlideType.SUMMARY -> ConclusionPage(
                                        state = state,
                                        onClose = closeRecap,
                                        onOpenArtist = { id -> navController.navigate("artist/$id") },
                                        onOpenAlbum = { id -> navController.navigate("album/$id") },
                                    )

                                    null -> Unit
                                }
                            }
                        }

                        val progressDescription = stringResource(
                            R.string.recap_page_of,
                            pagerState.currentPage + 1,
                            slideCount,
                        )
                        LinearProgressIndicator(
                            progress = { (pagerState.currentPage + 1f) / slideCount },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 12.dp)
                                .width(96.dp)
                                .rotate(270f)
                                .semantics { contentDescription = progressDescription },
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.2f),
                        )

                        Column(
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                TextButton(
                                    onClick = { scrollTo(pagerState.currentPage - 1) },
                                    enabled = pagerState.currentPage > 0,
                                ) { Text(stringResource(R.string.previous), color = Color.White.copy(alpha = if (pagerState.currentPage > 0) 1f else 0.4f)) }
                                TextButton(
                                    onClick = { scrollTo(pagerState.currentPage + 1) },
                                    enabled = pagerState.currentPage < slideCount - 1,
                                ) { Text(stringResource(R.string.next), color = Color.White.copy(alpha = if (pagerState.currentPage < slideCount - 1) 1f else 0.4f)) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                if (pagerState.currentPage == 0) {
                                    TextButton(onClick = { scrollTo(1) }) {
                                        Text(
                                            text = stringResource(R.string.recap_skip_intro),
                                            color = Color.White,
                                        )
                                    }
                                }
                                if (pagerState.currentPage < slideCount - 1) {
                                    TextButton(onClick = { scrollTo(slideCount - 1) }) {
                                        Text(
                                            text = stringResource(R.string.recap_go_to_summary),
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

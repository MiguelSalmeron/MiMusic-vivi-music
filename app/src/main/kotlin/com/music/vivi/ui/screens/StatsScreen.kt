/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.music.innertube.models.WatchEndpoint
import com.music.vivi.LocalPlayerAwareWindowInsets
import com.music.vivi.LocalPlayerConnection
import com.music.vivi.R
import com.music.vivi.constants.StatPeriod
import com.music.vivi.extensions.toMediaItem
import com.music.vivi.models.toMediaMetadata
import com.music.vivi.playback.queues.ListQueue
import com.music.vivi.playback.queues.YouTubeQueue
import com.music.vivi.ui.component.ChoiceChipsRow
import com.music.vivi.ui.component.HideOnScrollFAB
import com.music.vivi.ui.component.IconButton
import com.music.vivi.ui.component.LocalAlbumsGrid
import com.music.vivi.ui.component.LocalArtistsGrid
import com.music.vivi.ui.component.LocalMenuState
import com.music.vivi.ui.component.LocalSongsGrid
import com.music.vivi.ui.component.NavigationTitle
import com.music.vivi.ui.menu.AlbumMenu
import com.music.vivi.ui.menu.ArtistMenu
import com.music.vivi.ui.menu.SongMenu
import com.music.vivi.ui.screens.wrapped.RecapReadState
import com.music.vivi.ui.screens.wrapped.TopPlaylist
import com.music.vivi.viewmodels.PlaylistStatsMode
import com.music.vivi.ui.utils.backToMain
import com.music.vivi.utils.joinByBullet
import com.music.vivi.utils.makeTimeString
import com.music.vivi.viewmodels.RecapCardUiState
import com.music.vivi.viewmodels.StatsViewModel
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StatsScreen(
    navController: NavController,
    viewModel: StatsViewModel = hiltViewModel(),
) {
    val menuState = LocalMenuState.current
    val haptic = LocalHapticFeedback.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isEffectivelyPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val indexChips by viewModel.indexChips.collectAsStateWithLifecycle()
    val mostPlayedSongs by viewModel.mostPlayedSongs.collectAsStateWithLifecycle()
    val mostPlayedSongsStats by viewModel.mostPlayedSongsStats.collectAsStateWithLifecycle()
    val mostPlayedArtists by viewModel.mostPlayedArtists.collectAsStateWithLifecycle()
    val mostPlayedAlbums by viewModel.mostPlayedAlbums.collectAsStateWithLifecycle()
    val playlistRankingState by viewModel.playlistRankingState.collectAsStateWithLifecycle()
    val mostPlayedPlaylists = playlistRankingState.items
    val effectivePlaylistMode by viewModel.effectivePlaylistMode.collectAsStateWithLifecycle()
    val pendingRemotePlaylists by viewModel.pendingRemotePlaylists.collectAsStateWithLifecycle()
    val syncingBrowseIds by viewModel.syncingBrowseIds.collectAsStateWithLifecycle()
    val failedSyncBrowseIds by viewModel.failedSyncBrowseIds.collectAsStateWithLifecycle()
    val partialBrowseIds by viewModel.partialBrowseIds.collectAsStateWithLifecycle()
    val isBeforePlaylistCoverage by viewModel.isBeforePlaylistCoverage.collectAsStateWithLifecycle()
    val playlistTrackingStartDate by viewModel.playlistTrackingStartDate.collectAsStateWithLifecycle()
    val weeklyRecapCard by viewModel.weeklyRecapCard.collectAsStateWithLifecycle()
    val monthlyRecapCard by viewModel.monthlyRecapCard.collectAsStateWithLifecycle()
    val contextualRecapCard by viewModel.contextualRecapCard.collectAsStateWithLifecycle()
    val firstEvent by viewModel.firstEvent.collectAsStateWithLifecycle()
    val currentDate = remember { LocalDateTime.now() }

    val totalPlayTime by viewModel.totalPlayTime.collectAsStateWithLifecycle()
    val allTimePlayTime by viewModel.allTimePlayTime.collectAsStateWithLifecycle()
    val uniqueSongsCount by viewModel.uniqueSongsCount.collectAsStateWithLifecycle()
    val uniqueArtistsCount by viewModel.uniqueArtistsCount.collectAsStateWithLifecycle()
    val uniqueAlbumsCount by viewModel.uniqueAlbumsCount.collectAsStateWithLifecycle()

    var showHistorySheet by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val lazyListState = rememberLazyListState()
    val selectedOption by viewModel.selectedOption.collectAsStateWithLifecycle()

    val firstDay = remember { WeekFields.of(Locale.getDefault()).firstDayOfWeek }
    val currentWeekStart = remember(currentDate, firstDay) {
        currentDate.toLocalDate().with(TemporalAdjusters.previousOrSame(firstDay))
    }

    val weeklyDates =
        if (firstEvent != null) {
            generateSequence(currentWeekStart) { it.minusWeeks(1) }
                .takeWhile { !it.plusWeeks(1).atStartOfDay().isBefore(firstEvent?.event?.timestamp) }
                .mapIndexed { index, date ->
                    val endDate = date.plusWeeks(1).minusDays(1)
                    val formatter = DateTimeFormatter.ofPattern("d MMM")
                    val formatterWithYear = DateTimeFormatter.ofPattern("d MMM yyyy")

                    val text = when {
                        date.year != endDate.year ->
                            "${formatterWithYear.format(date)} - ${formatterWithYear.format(endDate)}"
                        date.month != endDate.month ->
                            "${formatter.format(date)} - ${formatter.format(endDate)}"
                        else ->
                            "${date.dayOfMonth} - ${formatter.format(endDate)}"
                    }
                    Pair(index, text)
                }.toList()
        } else {
            emptyList()
        }

    val monthlyDates =
        if (firstEvent != null) {
            generateSequence(currentDate.toLocalDate().withDayOfMonth(1)) { it.minusMonths(1) }
                .takeWhile { !it.plusMonths(1).atStartOfDay().isBefore(firstEvent?.event?.timestamp) }
                .mapIndexed { index, date ->
                    val name = date.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
                    val capitalized = name.replaceFirstChar { it.titlecase(Locale.getDefault()) }
                    val text = if (date.year != currentDate.year) {
                        "$capitalized ${date.year}"
                    } else {
                        capitalized
                    }
                    Pair(index, text)
                }.toList()
        } else {
            emptyList()
        }

    val yearlyDates =
        if (firstEvent != null) {
            generateSequence(currentDate.toLocalDate().withDayOfYear(1)) { it.minusYears(1) }
                .takeWhile { !it.plusYears(1).atStartOfDay().isBefore(firstEvent?.event?.timestamp) }
                .mapIndexed { index, date ->
                    Pair(index, "${date.year}")
                }.toList()
        } else {
            emptyList()
        }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = lazyListState,
            contentPadding = LocalPlayerAwareWindowInsets.current
                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                .asPaddingValues(),
            modifier = Modifier.windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top)
            )
        ) {
            item(key = "choice_chips") {
                ChoiceChipsRow(
                    chips =
                    when (selectedOption) {
                        OptionStats.WEEKS -> weeklyDates
                        OptionStats.MONTHS -> monthlyDates
                        OptionStats.YEARS -> yearlyDates
                        OptionStats.CONTINUOUS -> {
                            listOf(
                                StatPeriod.WEEK_1.ordinal to pluralStringResource(
                                    R.plurals.n_week,
                                    1,
                                    1
                                ),
                                StatPeriod.MONTH_1.ordinal to pluralStringResource(
                                    R.plurals.n_month,
                                    1,
                                    1
                                ),
                                StatPeriod.MONTH_3.ordinal to pluralStringResource(
                                    R.plurals.n_month,
                                    3,
                                    3
                                ),
                                StatPeriod.MONTH_6.ordinal to pluralStringResource(
                                    R.plurals.n_month,
                                    6,
                                    6
                                ),
                                StatPeriod.YEAR_1.ordinal to pluralStringResource(
                                    R.plurals.n_year,
                                    1,
                                    1
                                ),
                                StatPeriod.ALL.ordinal to stringResource(R.string.filter_all),
                            )
                        }
                    },
                    options =
                    listOf(
                        OptionStats.CONTINUOUS to stringResource(id = R.string.continuous),
                        OptionStats.WEEKS to stringResource(R.string.weeks),
                        OptionStats.MONTHS to stringResource(R.string.months),
                        OptionStats.YEARS to stringResource(R.string.years),
                    ),
                    selectedOption = selectedOption,
                    onSelectionChange = {
                        viewModel.selectedOption.value = it
                        viewModel.indexChips.value = 0
                    },
                    currentValue = indexChips,
                    onValueUpdate = { viewModel.indexChips.value = it },
                )
            }

            item(key = "stats_summary") {
                StatsSummaryCard(
                    totalPlayTimeMs = totalPlayTime,
                    uniqueSongs = uniqueSongsCount,
                    uniqueArtists = uniqueArtistsCount,
                    uniqueAlbums = uniqueAlbumsCount,
                    modifier = Modifier.animateItem(),
                )
            }

            contextualRecapCard?.let { card ->
                item(key = "contextual_recap_${card.periodKey}") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .animateItem(),
                    ) {
                        StatsRecapCard(
                            card = card,
                            onCardClick = { navController.navigate("wrapped/${card.periodKey}") },
                            onSecondaryClick = null,
                        )
                    }
                }
            } ?: run {
                if (selectedOption == OptionStats.CONTINUOUS) {
                    item(key = "continuous_guidance") {
                        ContinuousRecapGuidanceCard(
                            onSelectWeek = {
                                viewModel.selectedOption.value = OptionStats.WEEKS
                                viewModel.indexChips.value = 0
                            },
                            onSelectMonth = {
                                viewModel.selectedOption.value = OptionStats.MONTHS
                                viewModel.indexChips.value = 0
                            },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }

            item(key = "mostPlayedSongs") {
                NavigationTitle(
                    title = "${mostPlayedSongsStats.size} ${stringResource(id = R.string.songs)}",
                    modifier = Modifier.animateItem(),
                )

                LazyRow(
                    modifier = Modifier.animateItem(),
                ) {
                    itemsIndexed(
                        items = mostPlayedSongsStats,
                        key = { _, song -> song.id },
                    ) { index, song ->
                        LocalSongsGrid(
                            title = "${index + 1}. ${song.title}",
                            subtitle =
                            joinByBullet(
                                pluralStringResource(
                                    R.plurals.n_time,
                                    song.songCountListened,
                                    song.songCountListened,
                                ),
                                makeTimeString(song.timeListened),
                            ),
                            thumbnailUrl = song.thumbnailUrl,
                            isActive = song.id == mediaMetadata?.id,
                            isPlaying = isPlaying,
                            modifier =
                            Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (song.id == mediaMetadata?.id) {
                                            playerConnection.togglePlayPause()
                                        } else {
                                            playerConnection.playQueue(
                                                YouTubeQueue(
                                                    endpoint = WatchEndpoint(song.id),
                                                    preloadItem = mostPlayedSongs[index].toMediaMetadata(),
                                                ),
                                            )
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        menuState.show {
                                            SongMenu(
                                                originalSong = mostPlayedSongs[index],
                                                navController = navController,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }
                                    },
                                )
                                .animateItem(),
                        )
                    }
                }
            }

            item(key = "mostPlayedArtists") {
                NavigationTitle(
                    title = "${mostPlayedArtists.size} ${stringResource(id = R.string.artists)}",
                    modifier = Modifier.animateItem(),
                )

                LazyRow(
                    modifier = Modifier.animateItem(),
                ) {
                    itemsIndexed(
                        items = mostPlayedArtists,
                        key = { _, artist -> artist.id },
                    ) { index, artist ->
                        LocalArtistsGrid(
                            title = "${index + 1}. ${artist.artist.name}",
                            subtitle =
                            joinByBullet(
                                pluralStringResource(
                                    R.plurals.n_time,
                                    artist.songCount,
                                    artist.songCount
                                ),
                                makeTimeString(artist.timeListened?.toLong()),
                            ),
                            thumbnailUrl = artist.artist.thumbnailUrl,
                            modifier =
                            Modifier
                                .combinedClickable(
                                    onClick = {
                                        navController.navigate("artist/${artist.id}")
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        menuState.show {
                                            ArtistMenu(
                                                originalArtist = artist,
                                                coroutineScope = coroutineScope,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }
                                    },
                                )
                                .animateItem(),
                        )
                    }
                }
            }

            item(key = "mostPlayedAlbums") {
                NavigationTitle(
                    title = "${mostPlayedAlbums.size} ${stringResource(id = R.string.albums)}",
                    modifier = Modifier.animateItem(),
                )

                if (mostPlayedAlbums.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.animateItem(),
                    ) {
                        itemsIndexed(
                            items = mostPlayedAlbums,
                            key = { _, album -> album.id },
                        ) { index, album ->
                            LocalAlbumsGrid(
                                title = "${index + 1}. ${album.album.title}",
                                subtitle =
                                joinByBullet(
                                    pluralStringResource(
                                        R.plurals.n_time,
                                        album.songCountListened!!,
                                        album.songCountListened
                                    ),
                                    makeTimeString(album.timeListened),
                                ),
                                thumbnailUrl = album.album.thumbnailUrl,
                                isActive = album.id == mediaMetadata?.album?.id,
                                isPlaying = isPlaying,
                                modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            navController.navigate("album/${album.id}")
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            menuState.show {
                                                AlbumMenu(
                                                    originalAlbum = album,
                                                    navController = navController,
                                                    onDismiss = menuState::dismiss,
                                                )
                                            }
                                        },
                                    )
                                    .animateItem(),
                            )
                        }
                    }
                }
            }

            item(key = "mostPlayedPlaylists") {
                NavigationTitle(
                    title = stringResource(R.string.stats_top_playlists),
                    modifier = Modifier.animateItem(),
                )

                // Mode switch pills (Real vs Estimated)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .animateItem(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = effectivePlaylistMode == PlaylistStatsMode.REAL,
                        onClick = { viewModel.selectPlaylistMode(PlaylistStatsMode.REAL) },
                        label = {
                            Text(
                                text = stringResource(R.string.stats_mode_real),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.playlist_play),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )

                    FilterChip(
                        selected = effectivePlaylistMode == PlaylistStatsMode.ESTIMATED,
                        onClick = { viewModel.selectPlaylistMode(PlaylistStatsMode.ESTIMATED) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.stats_mode_estimated),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.stats_badge_estimated),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (effectivePlaylistMode == PlaylistStatsMode.ESTIMATED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.queue_music),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }

                if (effectivePlaylistMode == PlaylistStatsMode.ESTIMATED) {
                    Text(
                        text = stringResource(R.string.stats_estimated_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .animateItem(),
                    )
                } else if (isBeforePlaylistCoverage && playlistTrackingStartDate > 0L) {
                    val trackingDate = remember(playlistTrackingStartDate) {
                        val ldt = LocalDateTime.ofInstant(
                            Instant.ofEpochMilli(playlistTrackingStartDate),
                            ZoneOffset.UTC
                        )
                        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()).format(ldt)
                    }
                    Text(
                        text = stringResource(R.string.stats_playlists_tracked_since, trackingDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .animateItem(),
                    )
                }

                if (playlistRankingState.loading) {
                    Text(
                        stringResource(R.string.stats_loading_rankings),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else if (playlistRankingState.failed) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(stringResource(R.string.stats_rankings_error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = viewModel::retryPlaylistRankings) {
                            Text(stringResource(R.string.stats_retry))
                        }
                    }
                } else if (mostPlayedPlaylists.isEmpty()) {
                    Text(
                        text = if (effectivePlaylistMode == PlaylistStatsMode.REAL) {
                            stringResource(R.string.stats_top_playlists_real_empty)
                        } else {
                            stringResource(R.string.stats_top_playlists_estimated_empty)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .animateItem(),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .animateItem(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        mostPlayedPlaylists.forEachIndexed { index, playlist ->
                            TopPlaylistRow(
                                position = index + 1,
                                playlist = playlist,
                                onClick = {
                                    if (playlist.localId != null) {
                                        if (playlist.isAvailable) {
                                            navController.navigate("local/playlist/${playlist.localId}")
                                        }
                                    } else if (playlist.browseId != null) {
                                        navController.navigate("online_playlist/${playlist.browseId}")
                                    }
                                },
                            )
                        }
                    }
                }

                if (effectivePlaylistMode == PlaylistStatsMode.ESTIMATED && pendingRemotePlaylists.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .animateItem(),
                    ) {
                        Text(
                            text = stringResource(R.string.stats_pending_content),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.stats_pending_content_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        pendingRemotePlaylists.forEach { origin ->
                            val browseId = origin.browseId ?: return@forEach
                            val isSyncing = browseId in syncingBrowseIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = origin.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                )
                                TextButton(
                                    onClick = { viewModel.syncPlaylistContent(browseId, origin.name, origin.thumbnailUrl) },
                                    enabled = !isSyncing,
                                ) {
                                    Text(
                                        text = when {
                                            isSyncing -> stringResource(R.string.stats_loading_content)
                                            browseId in failedSyncBrowseIds -> stringResource(R.string.stats_retry)
                                            browseId in partialBrowseIds -> stringResource(R.string.stats_continue_content)
                                            else -> stringResource(R.string.stats_load_content)
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        // FAB to shuffle most played songs
        if (mostPlayedSongs.isNotEmpty()) {
            HideOnScrollFAB(
                visible = true,
                lazyListState = lazyListState,
                icon = R.drawable.shuffle,
                onClick = {
                    playerConnection.playQueue(
                        ListQueue(
                            title = context.getString(R.string.most_played_songs),
                            items = mostPlayedSongs.map { it.toMediaMetadata().toMediaItem() }.shuffled()
                        )
                    )
                }
            )
        }

        TopAppBar(
            title = { Text(stringResource(R.string.stats)) },
            navigationIcon = {
                IconButton(
                    onClick = navController::navigateUp,
                    onLongClick = navController::backToMain,
                ) {
                    Icon(
                        painterResource(R.drawable.arrow_back),
                        contentDescription = null,
                    )
                }
            },
            actions = {
                TextButton(
                    onClick = { navController.navigate("wrapped") }
                ) {
                    Icon(
                        painter = painterResource(R.drawable.sparks),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.recap_hub_title),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        )

        if (showHistorySheet) {
            val currentPeriodLabel = when (selectedOption) {
                OptionStats.WEEKS -> weeklyDates.getOrNull(indexChips)?.second.orEmpty()
                OptionStats.MONTHS -> monthlyDates.getOrNull(indexChips)?.second.orEmpty()
                OptionStats.YEARS -> yearlyDates.getOrNull(indexChips)?.second.orEmpty()
                OptionStats.CONTINUOUS -> {
                    when (indexChips) {
                        StatPeriod.WEEK_1.ordinal -> pluralStringResource(R.plurals.n_week, 1, 1)
                        StatPeriod.MONTH_1.ordinal -> pluralStringResource(R.plurals.n_month, 1, 1)
                        StatPeriod.MONTH_3.ordinal -> pluralStringResource(R.plurals.n_month, 3, 3)
                        StatPeriod.MONTH_6.ordinal -> pluralStringResource(R.plurals.n_month, 6, 6)
                        StatPeriod.YEAR_1.ordinal -> pluralStringResource(R.plurals.n_year, 1, 1)
                        StatPeriod.ALL.ordinal -> stringResource(R.string.filter_all)
                        else -> ""
                    }
                }
            }

            ActivityHistoryBottomSheet(
                onDismiss = { showHistorySheet = false },
                totalPlayTimeMs = totalPlayTime,
                allTimePlayTimeMs = allTimePlayTime,
                uniqueSongs = uniqueSongsCount,
                uniqueArtists = uniqueArtistsCount,
                uniqueAlbums = uniqueAlbumsCount,
                periodLabel = currentPeriodLabel
            )
        }
    }
}

@Composable
private fun StatsSummaryCard(
    totalPlayTimeMs: Long,
    uniqueSongs: Int,
    uniqueArtists: Int,
    uniqueAlbums: Int,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.total_listening_time),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = makeTimeString(totalPlayTimeMs),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SummaryMetricItem(
                    count = uniqueSongs,
                    label = stringResource(R.string.songs),
                    modifier = Modifier.weight(1f),
                )
                SummaryMetricItem(
                    count = uniqueArtists,
                    label = stringResource(R.string.artists),
                    modifier = Modifier.weight(1f),
                )
                SummaryMetricItem(
                    count = uniqueAlbums,
                    label = stringResource(R.string.albums),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SummaryMetricItem(
    count: Int,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ContinuousRecapGuidanceCard(
    onSelectWeek: () -> Unit,
    onSelectMonth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        ),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.sparks),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.recap_continuous_guidance),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onSelectWeek) {
                    Text(stringResource(R.string.recap_this_week))
                }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onSelectMonth) {
                    Text(stringResource(R.string.recap_this_month))
                }
            }
        }
    }
}

@Composable
private fun StatsRecapCard(
    card: RecapCardUiState,
    onCardClick: () -> Unit,
    onSecondaryClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onCardClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Cover Thumbnail
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!card.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = card.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.sparks),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(card.titleRes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )

                        // Status Badge
                        val badgeText = when {
                            !card.isClosed && card.readStatus == RecapReadState.UNFINISHED ->
                                stringResource(R.string.recap_status_in_progress_unfinished)

                            !card.isClosed && card.readStatus == RecapReadState.SEEN ->
                                stringResource(R.string.recap_status_in_progress_seen)

                            !card.isClosed -> stringResource(R.string.recap_status_in_progress)
                            card.readStatus == RecapReadState.NEW -> stringResource(R.string.recap_status_new)
                            card.readStatus == RecapReadState.UNFINISHED -> stringResource(R.string.recap_status_unfinished)
                            else -> stringResource(R.string.recap_status_seen)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                !card.isClosed -> MaterialTheme.colorScheme.secondaryContainer
                                card.readStatus == RecapReadState.NEW -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    !card.isClosed -> MaterialTheme.colorScheme.onSecondaryContainer
                                    card.readStatus == RecapReadState.NEW -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    Text(
                        text = card.periodLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )

                    Spacer(Modifier.height(4.dp))

                    val statusDetail = if (card.isReady) {
                        pluralStringResource(
                            R.plurals.minute,
                            card.minutes.toInt(),
                            card.minutes.toInt(),
                        )
                    } else {
                        val missingMin = (card.targetMinutes - card.minutes).coerceAtLeast(0)
                        val missingSongs = (card.targetSongs - card.songsCount).coerceAtLeast(0)
                        stringResource(R.string.recap_missing, missingMin, missingSongs)
                    }

                    Text(
                        text = statusDetail,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (card.isReady) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (card.isReady) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )

                    Spacer(Modifier.height(6.dp))

                    // CTA
                    val ctaText = when {
                        card.isReady && card.isClosed && card.readStatus == RecapReadState.SEEN ->
                            stringResource(R.string.stats_recap_cta_relive)

                        card.isReady -> stringResource(R.string.stats_recap_cta_explore)
                        else -> stringResource(R.string.stats_recap_cta_in_progress)
                    }

                    Text(
                        text = "$ctaText →",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (onSecondaryClick != null && card.secondaryLabelRes != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onSecondaryClick)
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(card.secondaryLabelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "→",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopPlaylistRow(
    position: Int,
    playlist: TopPlaylist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$position",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(28.dp),
                textAlign = TextAlign.Center,
            )

            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (!playlist.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = playlist.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.queue_music),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(2.dp))

                val duration = makeTimeString(playlist.playTimeMs)
                val subtitle = if (playlist.isEstimated) {
                    stringResource(R.string.stats_estimated_subtitle, duration, playlist.matchedSongsCount)
                } else {
                    val plays = stringResource(R.string.stats_plays_count, playlist.playCount)
                    "$duration · $plays"
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (playlist.isEstimated) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.stats_badge_estimated),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!playlist.isAvailable) {
                        Text(
                            text = " · ${stringResource(R.string.stats_playlist_unavailable)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

enum class OptionStats { WEEKS, MONTHS, YEARS, CONTINUOUS }

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens

import com.music.vivi.ui.screens.wrapped.RecapTopKind
import com.music.vivi.ui.screens.stats.DeviceRanking

import android.text.format.DateFormat
import com.music.vivi.ui.screens.stats.percent
import com.music.vivi.ui.screens.stats.DeviceStatsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import com.music.vivi.ui.component.LocalMenuState
import com.music.vivi.ui.menu.AlbumMenu
import com.music.vivi.ui.menu.ArtistMenu
import com.music.vivi.ui.menu.SongMenu
import com.music.vivi.ui.screens.stats.ListeningUnit
import com.music.vivi.ui.screens.stats.StatsProfileCard
import com.music.vivi.ui.screens.stats.StatsRecapTile
import com.music.vivi.ui.screens.stats.StatsShareDesign
import com.music.vivi.ui.screens.stats.StatsShareLine
import com.music.vivi.ui.screens.stats.StatsShareModel
import com.music.vivi.ui.screens.stats.StatsShareSheet
import com.music.vivi.ui.screens.stats.StatsWrappedHero
import com.music.vivi.ui.screens.stats.formatPeakWindow
import com.music.vivi.ui.screens.stats.listeningFigure
import com.music.vivi.ui.screens.stats.shareDesigns
import com.music.vivi.ui.utils.backToMain
import com.music.vivi.utils.makeTimeString
import com.music.vivi.viewmodels.PlaylistStatsMode
import com.music.vivi.viewmodels.StatsViewModel
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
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
    val contextualRecapCard by viewModel.contextualRecapCard.collectAsStateWithLifecycle()
    val firstEvent by viewModel.firstEvent.collectAsStateWithLifecycle()
    val currentDate = remember { LocalDateTime.now() }

    val localTotalPlayTime by viewModel.totalPlayTime.collectAsStateWithLifecycle()
    val localUniqueSongsCount by viewModel.uniqueSongsCount.collectAsStateWithLifecycle()
    val localUniqueArtistsCount by viewModel.uniqueArtistsCount.collectAsStateWithLifecycle()
    val localUniqueAlbumsCount by viewModel.uniqueAlbumsCount.collectAsStateWithLifecycle()
    val listenerProfileState by viewModel.listenerProfileState.collectAsStateWithLifecycle()

    var showHistorySheet by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var initialShareDesign by remember { mutableStateOf(StatsShareDesign.TIME) }
    var rank by remember { mutableStateOf(StatsRank.SONGS) }
    var rankExpanded by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val lazyListState = rememberLazyListState()
    val selectedOption by viewModel.selectedOption.collectAsStateWithLifecycle()
    val selectedRecapKey = remember(selectedOption, indexChips, currentDate) {
        viewModel.closedRecapPeriod(selectedOption, indexChips, currentDate)?.key
    }

    // Weeks always start Monday (same as RecapPeriods / statToPeriod), not locale WeekFields.
    val firstDay = DayOfWeek.MONDAY
    val currentWeekStart = remember(currentDate) {
        currentDate.toLocalDate().with(TemporalAdjusters.previousOrSame(firstDay))
    }

    val weeklyDates =
        if (firstEvent != null) {
            generateSequence(currentWeekStart) { it.minusWeeks(1) }
                .takeWhile { !it.plusWeeks(1).atStartOfDay().isBefore(firstEvent) }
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
                .takeWhile { !it.plusMonths(1).atStartOfDay().isBefore(firstEvent) }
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
                .takeWhile { !it.plusYears(1).atStartOfDay().isBefore(firstEvent) }
                .mapIndexed { index, date ->
                    Pair(index, "${date.year}")
                }.toList()
        } else {
            emptyList()
        }

    LaunchedEffect(selectedOption, indexChips, rank) {
        rankExpanded = false
    }

    val periodLabel = when (selectedOption) {
        OptionStats.WEEKS -> weeklyDates.getOrNull(indexChips)?.second.orEmpty()
        OptionStats.MONTHS -> monthlyDates.getOrNull(indexChips)?.second.orEmpty()
        OptionStats.YEARS -> yearlyDates.getOrNull(indexChips)?.second.orEmpty()
        OptionStats.CONTINUOUS -> when (indexChips) {
            StatPeriod.WEEK_1.ordinal -> pluralStringResource(R.plurals.n_week, 1, 1)
            StatPeriod.MONTH_1.ordinal -> pluralStringResource(R.plurals.n_month, 1, 1)
            StatPeriod.MONTH_3.ordinal -> pluralStringResource(R.plurals.n_month, 3, 3)
            StatPeriod.MONTH_6.ordinal -> pluralStringResource(R.plurals.n_month, 6, 6)
            StatPeriod.YEAR_1.ordinal -> pluralStringResource(R.plurals.n_year, 1, 1)
            StatPeriod.ALL.ordinal -> stringResource(R.string.filter_all)
            else -> ""
        }
    }
    val deviceStats by viewModel.deviceStats.collectAsStateWithLifecycle()
    val ready = deviceStats as? DeviceStatsState.Ready
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val cloud = ready?.snapshot?.rankings?.let { DeviceRanking(it.getValue(RecapTopKind.SONG), it.getValue(RecapTopKind.ARTIST)) }
    val summary = ready?.summary
    val totalPlayTime = summary?.totalPlayTimeMs ?: localTotalPlayTime
    val uniqueSongsCount = summary?.uniqueSongs ?: localUniqueSongsCount
    val uniqueArtistsCount = summary?.uniqueArtists ?: localUniqueArtistsCount
    val uniqueAlbumsCount = summary?.uniqueAlbums ?: localUniqueAlbumsCount
    val device by viewModel.deviceFilter.collectAsStateWithLifecycle()
    val figure = listeningFigure(totalPlayTime)
    val figureUnit = stringResource(
        if (figure.unit == ListeningUnit.HOURS) R.string.stats_share_hours else R.string.stats_share_minutes,
    )
    val figureExtra = if (figure.showRemainder) {
        stringResource(R.string.stats_share_and_minutes, figure.remainderMinutes)
    } else {
        null
    }
    val topSong = mostPlayedSongsStats.firstOrNull().takeIf { ready == null }
    val topArtist = mostPlayedArtists.firstOrNull().takeIf { ready == null }
    val cloudSong = cloud?.songs?.firstOrNull()
    val cloudArtist = cloud?.artists?.firstOrNull()
    val countsLabel = listOf(
        uniqueSongsCount to stringResource(R.string.songs),
        uniqueArtistsCount to stringResource(R.string.artists),
        uniqueAlbumsCount to stringResource(R.string.albums),
    ).joinToString("  ·  ") { (count, label) -> "$count $label" }
    val hasActivity = totalPlayTime > 0L || (ready == null && mostPlayedSongsStats.isNotEmpty())
    val songDetail = topSong?.let { song ->
        listOf(
            pluralStringResource(R.plurals.n_time, song.songCountListened, song.songCountListened),
            makeTimeString(song.timeListened),
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }
    val artistDetail = topArtist?.let { artist ->
        listOf(
            pluralStringResource(R.plurals.n_time, artist.songCount, artist.songCount),
            makeTimeString(artist.timeListened?.toLong()),
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }
    val is24Hour = DateFormat.is24HourFormat(context)
    val dayFormatter = remember { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
    val profileUi = listenerProfileState
    val profileMetric = profileUi?.profile?.let {
        if (it.isPercent) "${it.metric}%" else it.metric.toString()
    }
    val profileTitle = profileUi?.profile?.let { stringResource(it.titleRes) }
    val profileDescription = profileUi?.profile?.let { stringResource(it.descriptionRes, it.metric) }
    val profilePeakWindow = profileUi?.peakWindow?.let { formatPeakWindow(it, is24Hour) }
    val profilePeakShare = profileUi?.peakWindow?.let {
        stringResource(R.string.stats_profile_peak_share, it.sharePercent)
    }
    val profileBestDay = profileUi?.bestDayDate?.let { date ->
        stringResource(R.string.stats_profile_best_day_value, dayFormatter.format(date), profileUi.bestDayMinutes)
    }
    val profileFootprint = profileUi?.let {
        stringResource(R.string.stats_profile_footprint_value, it.uniqueSongs, it.uniqueArtists)
    }
    val peakCardLabel = profilePeakWindow?.let {
        "${stringResource(R.string.stats_profile_peak_label)} · $it"
    }
    val bestDayCardLabel = profileBestDay?.let {
        "${stringResource(R.string.stats_profile_best_day_label)} · $it"
    }

    val shareModel = StatsShareModel(
        periodLabel = periodLabel,
        figureValue = if (totalPlayTime > 0L) figure.value else "",
        figureUnit = figureUnit,
        figureExtra = figureExtra,
        songsCount = uniqueSongsCount.toString(),
        songsLabel = stringResource(R.string.songs),
        artistsCount = uniqueArtistsCount.toString(),
        artistsLabel = stringResource(R.string.artists),
        albumsCount = uniqueAlbumsCount.toString(),
        albumsLabel = stringResource(R.string.albums),
        songTitle = cloudSong?.title ?: cloudSong?.key ?: topSong?.title,
        songArtist = cloudSong?.subtitle ?: topSong?.artistName,
        songDetail = cloudSong?.let { makeTimeString(it.playMs) } ?: songDetail,
        songArtUrl = cloudSong?.thumbnailUrl ?: topSong?.thumbnailUrl,
        artistName = cloudArtist?.title ?: cloudArtist?.key ?: topArtist?.artist?.name,
        artistDetail = cloudArtist?.let { makeTimeString(it.playMs) } ?: artistDetail,
        artistArtUrl = cloudArtist?.thumbnailUrl ?: topArtist?.artist?.thumbnailUrl,
        lineup = cloud?.songs?.take(5)?.map {
            StatsShareLine(it.title ?: it.key, it.subtitle.orEmpty(), it.thumbnailUrl)
        } ?: mostPlayedSongsStats.take(5).map { song ->
            StatsShareLine(
                title = song.title,
                detail = song.artistName.orEmpty(),
                artUrl = song.thumbnailUrl,
            )
        },
        profileTitle = profileTitle,
        profileMetric = profileMetric,
        profileDescription = profileDescription,
        profilePeakWindow = profilePeakWindow,
        profilePeakShare = profilePeakShare,
        profileBestDay = profileBestDay,
        profileFootprint = profileFootprint,
    )
    val canShare = shareDesigns(
        hasListening = totalPlayTime > 0L,
        hasProfile = profileUi != null,
        hasSong = shareModel.songTitle != null,
        hasArtist = shareModel.artistName != null,
        lineupCount = shareModel.lineup.size,
    ).isNotEmpty()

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

            if (ready != null || device != null) {
                item(key = "device_filters") {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                null to R.string.stats_device_all,
                                "phone" to R.string.stats_device_phone,
                                "desktop" to R.string.stats_device_desktop,
                            ).forEach { (key, label) ->
                                FilterChip(
                                    selected = device == key,
                                    onClick = { viewModel.deviceFilter.value = key },
                                    label = { Text(stringResource(label)) },
                                )
                            }
                        }
                }
            }
            if (pending > 0 || ready?.stale == true) {
                item(key = "sync_status") {
                    Text((if (ready?.stale == true) "Última copia guardada · " else "") + "Pendientes locales · $pending",
                        Modifier.padding(horizontal = 16.dp))
                }
            }
            if (deviceStats == DeviceStatsState.Loading) {
                item(key = "stats_loading") {
                    androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            } else if (deviceStats == DeviceStatsState.Fallback) {
                item(key = "stats_fallback") {
                    Text(
                        stringResource(R.string.stats_cloud_fallback),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            item(key = "stats_hero") {
                StatsWrappedHero(
                    periodLabel = periodLabel,
                    figureValue = if (totalPlayTime > 0L) figure.value else null,
                    figureUnit = figureUnit,
                    figureExtra = figureExtra,
                    countsLabel = if (hasActivity) countsLabel else "",
                    emptyLabel = if (hasActivity) null else stringResource(R.string.stats_empty_period),
                    coverUrl = shareModel.songArtUrl ?: shareModel.artistArtUrl,
                    onShare = if (canShare) {
                        {
                            initialShareDesign = StatsShareDesign.TIME
                            showShare = true
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.animateItem(),
                )
            }
            if (summary != null) {
                item(key = "device_shares") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        var exact by remember { mutableStateOf(false) }
                        Text(
                            if (exact) "${summary.totalPlayTimeMs} ms" else stringResource(R.string.stats_device_total,
                                if (summary.totalPlayTimeMs > 0) maxOf(1L, summary.totalPlayTimeMs / 60_000) else 0L, summary.uniqueSongs),
                            modifier = Modifier.clickable { exact = !exact },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "phone" to R.string.stats_device_phone,
                                "desktop" to R.string.stats_device_desktop,
                                "tv" to R.string.stats_device_tv,
                            ).forEach { (key, label) ->
                                Text(
                                    stringResource(R.string.stats_device_share, stringResource(label), summary.percent(key)),
                                    modifier = Modifier.padding(vertical = 8.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }
            if (profileUi != null) {
                item(key = "stats_profile") {
                    StatsProfileCard(
                        profile = profileUi.profile,
                        periodLabel = periodLabel,
                        peakLabel = peakCardLabel,
                        bestDayLabel = bestDayCardLabel,
                        onShareProfile = if (canShare) {
                            {
                                initialShareDesign = StatsShareDesign.PROFILE
                                showShare = true
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            contextualRecapCard?.takeIf {
                it.isClosed && it.isReady && it.periodKey == selectedRecapKey
            }?.let { card ->
                item(key = "contextual_recap_${card.periodKey}") {
                    StatsRecapTile(
                        card = card,
                        onClick = { navController.navigate("wrapped/${card.periodKey}") },
                        onSecondaryClick = null,
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            item(key = "rankings") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 16.dp)
                        .animateItem(),
                ) {
                    StatsRankTabs(
                        selected = rank,
                        onSelect = { rank = it },
                    )
                    if (ready != null) {
                        val songs = rank == StatsRank.SONGS
                        val rows = ready.snapshot.rankings.getValue(when (rank) {
                            StatsRank.SONGS -> RecapTopKind.SONG
                            StatsRank.ARTISTS -> RecapTopKind.ARTIST
                            StatsRank.ALBUMS -> RecapTopKind.ALBUM
                            StatsRank.PLAYLISTS -> RecapTopKind.PLAYLIST
                        })
                        if (rows.isEmpty()) EmptyRankText()
                        rows.take(if (rankExpanded) 20 else 5).forEachIndexed { index, row ->
                            RankRow(
                                position = index + 1,
                                title = row.title ?: row.key,
                                subtitle = listOfNotNull(row.subtitle.takeIf { songs }, makeTimeString(row.playMs))
                                    .joinToString(" · "),
                                thumbnailUrl = row.thumbnailUrl,
                                placeholder = if (songs) R.drawable.music_note else R.drawable.artist,
                                highlighted = songs && row.key == mediaMetadata?.id,
                                onClick = {
                                    when {
                                        songs && row.key == mediaMetadata?.id -> playerConnection.togglePlayPause()
                                        songs -> playerConnection.playQueue(YouTubeQueue(WatchEndpoint(row.key)))
                                        row.key.startsWith("UC") -> navController.navigate("artist/${android.net.Uri.encode(row.key)}")
                                        else -> navController.navigate("search/${android.net.Uri.encode(row.title ?: row.key)}")
                                    }
                                },
                            )
                        }
                        RankExpandButton(total = rows.size, expanded = rankExpanded, onToggle = { rankExpanded = !rankExpanded })
                    } else when (rank) {
                        StatsRank.SONGS -> {
                            if (mostPlayedSongsStats.isEmpty()) {
                                EmptyRankText()
                            } else {
                                val visible = if (rankExpanded) mostPlayedSongsStats.take(20) else mostPlayedSongsStats.take(5)
                                visible.forEachIndexed { index, song ->
                                    val playable = mostPlayedSongs.getOrNull(index)?.takeIf { it.id == song.id }
                                        ?: mostPlayedSongs.firstOrNull { it.id == song.id }
                                    RankRow(
                                        position = index + 1,
                                        title = song.title,
                                        subtitle = listOf(
                                            pluralStringResource(
                                                R.plurals.n_time,
                                                song.songCountListened,
                                                song.songCountListened,
                                            ),
                                            makeTimeString(song.timeListened),
                                        ).filter { it.isNotBlank() }.joinToString(" · "),
                                        thumbnailUrl = song.thumbnailUrl,
                                        placeholder = R.drawable.music_note,
                                        highlighted = song.id == mediaMetadata?.id,
                                        onClick = {
                                            if (playable == null) return@RankRow
                                            if (playable.id == mediaMetadata?.id) {
                                                playerConnection.togglePlayPause()
                                            } else {
                                                playerConnection.playQueue(
                                                    YouTubeQueue(
                                                        endpoint = WatchEndpoint(playable.id),
                                                        preloadItem = playable.toMediaMetadata(),
                                                    ),
                                                )
                                            }
                                        },
                                        onLongClick = if (playable == null) {
                                            null
                                        } else {
                                            {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                menuState.show {
                                                    SongMenu(
                                                        originalSong = playable,
                                                        navController = navController,
                                                        onDismiss = menuState::dismiss,
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                                RankExpandButton(
                                    total = mostPlayedSongsStats.size,
                                    expanded = rankExpanded,
                                    onToggle = { rankExpanded = !rankExpanded },
                                )
                            }
                        }

                        StatsRank.ARTISTS -> {
                            if (mostPlayedArtists.isEmpty()) {
                                EmptyRankText()
                            } else {
                                val visible = if (rankExpanded) mostPlayedArtists.take(20) else mostPlayedArtists.take(5)
                                visible.forEachIndexed { index, artist ->
                                    RankRow(
                                        position = index + 1,
                                        title = artist.artist.name,
                                        subtitle = listOf(
                                            pluralStringResource(R.plurals.n_time, artist.songCount, artist.songCount),
                                            makeTimeString(artist.timeListened?.toLong()),
                                        ).filter { it.isNotBlank() }.joinToString(" · "),
                                        thumbnailUrl = artist.artist.thumbnailUrl,
                                        placeholder = R.drawable.artist,
                                        onClick = { navController.navigate("artist/${artist.id}") },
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
                                }
                                RankExpandButton(
                                    total = mostPlayedArtists.size,
                                    expanded = rankExpanded,
                                    onToggle = { rankExpanded = !rankExpanded },
                                )
                            }
                        }

                        StatsRank.ALBUMS -> {
                            if (mostPlayedAlbums.isEmpty()) {
                                EmptyRankText()
                            } else {
                                val visible = if (rankExpanded) mostPlayedAlbums.take(20) else mostPlayedAlbums.take(5)
                                visible.forEachIndexed { index, album ->
                                    val plays = album.songCountListened ?: 0
                                    RankRow(
                                        position = index + 1,
                                        title = album.album.title,
                                        subtitle = listOf(
                                            pluralStringResource(R.plurals.n_time, plays, plays),
                                            makeTimeString(album.timeListened),
                                        ).filter { it.isNotBlank() }.joinToString(" · "),
                                        thumbnailUrl = album.album.thumbnailUrl,
                                        placeholder = R.drawable.album,
                                        highlighted = album.id == mediaMetadata?.album?.id,
                                        onClick = { navController.navigate("album/${album.id}") },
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
                                }
                                RankExpandButton(
                                    total = mostPlayedAlbums.size,
                                    expanded = rankExpanded,
                                    onToggle = { rankExpanded = !rankExpanded },
                                )
                            }
                        }

                        StatsRank.PLAYLISTS -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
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
                                        Text(
                                            text = stringResource(R.string.stats_mode_estimated),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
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
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            } else if (isBeforePlaylistCoverage && playlistTrackingStartDate > 0L) {
                                val trackingDate = remember(playlistTrackingStartDate) {
                                    val ldt = LocalDateTime.ofInstant(
                                        Instant.ofEpochMilli(playlistTrackingStartDate),
                                        ZoneOffset.UTC,
                                    )
                                    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()).format(ldt)
                                }
                                Text(
                                    text = stringResource(R.string.stats_playlists_tracked_since, trackingDate),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            }

                            when {
                                playlistRankingState.loading -> {
                                    Text(
                                        stringResource(R.string.stats_loading_rankings),
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                playlistRankingState.failed -> {
                                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                        Text(
                                            stringResource(R.string.stats_rankings_error),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        TextButton(onClick = viewModel::retryPlaylistRankings) {
                                            Text(stringResource(R.string.stats_retry))
                                        }
                                    }
                                }
                                mostPlayedPlaylists.isEmpty() -> {
                                    Text(
                                        text = if (effectivePlaylistMode == PlaylistStatsMode.REAL) {
                                            stringResource(R.string.stats_top_playlists_real_empty)
                                        } else {
                                            stringResource(R.string.stats_top_playlists_estimated_empty)
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    )
                                }
                                else -> {
                                    mostPlayedPlaylists.forEachIndexed { index, playlist ->
                                        val duration = makeTimeString(playlist.playTimeMs)
                                        val subtitle = if (playlist.isEstimated) {
                                            stringResource(
                                                R.string.stats_estimated_subtitle,
                                                duration,
                                                playlist.matchedSongsCount,
                                            )
                                        } else {
                                            listOf(
                                                duration,
                                                stringResource(R.string.stats_plays_count, playlist.playCount),
                                            ).filter { it.isNotBlank() }.joinToString(" · ")
                                        }
                                        val availability = if (playlist.isAvailable) {
                                            subtitle
                                        } else {
                                            "$subtitle · ${stringResource(R.string.stats_playlist_unavailable)}"
                                        }
                                        RankRow(
                                            position = index + 1,
                                            title = playlist.name,
                                            subtitle = availability,
                                            thumbnailUrl = playlist.thumbnailUrl,
                                            placeholder = R.drawable.queue_music,
                                            badge = if (playlist.isEstimated) {
                                                stringResource(R.string.stats_badge_estimated)
                                            } else {
                                                null
                                            },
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
                                        .padding(horizontal = 16.dp),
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
                                                onClick = {
                                                    viewModel.syncPlaylistContent(
                                                        browseId,
                                                        origin.name,
                                                        origin.thumbnailUrl,
                                                    )
                                                },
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
                        }
                    }
                }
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

        if (showShare) {
            StatsShareSheet(
                model = shareModel,
                initialDesign = initialShareDesign,
                onDismiss = { showShare = false },
            )
        }

        if (showHistorySheet) {
            val allTimePlayTime by viewModel.allTimePlayTime.collectAsStateWithLifecycle()
            ActivityHistoryBottomSheet(
                onDismiss = { showHistorySheet = false },
                totalPlayTimeMs = totalPlayTime,
                allTimePlayTimeMs = allTimePlayTime,
                uniqueSongs = uniqueSongsCount,
                uniqueArtists = uniqueArtistsCount,
                uniqueAlbums = uniqueAlbumsCount,
                periodLabel = periodLabel,
            )
        }
    }
}

private enum class StatsRank { SONGS, ARTISTS, ALBUMS, PLAYLISTS }

@Composable
private fun StatsRankTabs(
    selected: StatsRank,
    onSelect: (StatsRank) -> Unit,
) {
    val tabs = listOf(
        StatsRank.SONGS to stringResource(R.string.songs),
        StatsRank.ARTISTS to stringResource(R.string.artists),
        StatsRank.ALBUMS to stringResource(R.string.albums),
        StatsRank.PLAYLISTS to stringResource(R.string.playlists),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tabs.forEach { (tab, label) ->
            val isSelected = tab == selected
            Box(
                modifier = Modifier
                    .widthIn(min = 76.dp)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        },
                    )
                    .clickable(role = Role.Tab, onClick = { onSelect(tab) })
                    .semantics { this.selected = isSelected }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EmptyRankText() {
    Text(
        text = stringResource(R.string.stats_empty_period),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
    )
}

@Composable
private fun RankExpandButton(
    total: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    if (total <= 5) return
    TextButton(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(if (expanded) R.string.stats_show_less else R.string.stats_show_more))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RankRow(
    position: Int,
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    placeholder: Int,
    highlighted: Boolean = false,
    badge: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = position.toString(),
            modifier = Modifier.width(28.dp),
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Bold,
            color = if (position <= 3) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            style = MaterialTheme.typography.titleMedium,
        )
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (!thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    painter = painterResource(placeholder),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badge != null) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

enum class OptionStats { WEEKS, MONTHS, YEARS, CONTINUOUS }

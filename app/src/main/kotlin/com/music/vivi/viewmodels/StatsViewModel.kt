/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.innertube.YouTube
import com.music.vivi.R
import com.music.vivi.constants.HideVideoSongsKey
import com.music.vivi.constants.InnerTubeCookieKey
import java.security.MessageDigest
import com.music.vivi.constants.PlaylistTrackingStartDateKey
import com.music.vivi.constants.statToPeriod
import com.music.vivi.db.MusicDatabase
import com.music.vivi.db.entities.PlaylistOriginEntity
import com.music.vivi.repositories.PlaylistMembershipRepository
import com.music.vivi.ui.screens.OptionStats
import com.music.vivi.ui.screens.wrapped.RecapPeriod
import com.music.vivi.ui.screens.wrapped.RecapPeriods
import com.music.vivi.ui.screens.wrapped.RecapReadState
import com.music.vivi.ui.screens.wrapped.TopPlaylist
import com.music.vivi.ui.screens.wrapped.readState
import com.music.vivi.utils.PlaylistCandidate
import com.music.vivi.utils.PlaylistEstimationCalculator
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.reportException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject

private const val WEEK_CLOSED_LOOKBACK = 8
private const val MONTH_CLOSED_LOOKBACK = 6

data class RecapCardUiState(
    val titleRes: Int,
    val periodKey: String,
    val periodLabel: String,
    val isClosed: Boolean,
    val isReady: Boolean,
    val minutes: Long,
    val targetMinutes: Long,
    val songsCount: Int,
    val targetSongs: Int,
    val readStatus: RecapReadState,
    val thumbnailUrl: String? = null,
    val secondaryPeriodKey: String? = null,
    val secondaryLabelRes: Int? = null,
)

enum class PlaylistStatsMode {
    REAL,
    ESTIMATED,
}

data class PlaylistQueryContext(val option: OptionStats, val index: Int, val hideVideos: Boolean, val account: String)

data class PlaylistRankingState(
    val items: List<TopPlaylist> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val query: PlaylistQueryContext? = null,
)

fun initialPlaylistMode(real: PlaylistRankingState, estimated: PlaylistRankingState): PlaylistStatsMode? = when {
    real.loading || estimated.loading || real.failed || estimated.failed || real.query != estimated.query -> null
    real.items.isNotEmpty() -> PlaylistStatsMode.REAL
    estimated.items.isNotEmpty() -> PlaylistStatsMode.ESTIMATED
    else -> PlaylistStatsMode.REAL
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StatsViewModel
@Inject
constructor(
    @ApplicationContext private val context: Context,
    val database: MusicDatabase,
    private val playlistMembershipRepository: PlaylistMembershipRepository,
) : ViewModel() {
    val selectedOption = MutableStateFlow(OptionStats.CONTINUOUS)
    val indexChips = MutableStateFlow(0)

    /**
     * Effective range for [selection] and chip [t]. The end is inclusive: the legacy DAO
     * queries used by these metrics compare with `<=`.
     */
    fun getPeriodRange(selection: OptionStats, t: Int): Pair<Long, Long> {
        val fromTimeStamp = statToPeriod(selection, t)
        val toTimeStamp = if (selection == OptionStats.CONTINUOUS || t == 0) {
            LocalDateTime.now().toInstant(ZoneOffset.UTC).toEpochMilli()
        } else {
            statToPeriod(selection, t - 1) - 1
        }
        return Pair(fromTimeStamp, toTimeStamp)
    }

    val totalPlayTime =
        combine(
            selectedOption,
            indexChips,
        ) { selection, t -> Pair(selection, t) }
            .flatMapLatest { (selection, t) ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(selection, t)
                database.getTotalPlayTimeInRange(fromTimeStamp, toTimeStamp)
            }.map { it ?: 0L }
            .stateIn(viewModelScope, SharingStarted.Lazily, 0L)

    val allTimePlayTime = database.getTotalPlayTimeInRange(0, Long.MAX_VALUE)
        .map { it ?: 0L }
        .stateIn(viewModelScope, SharingStarted.Lazily, 0L)

    val uniqueSongsCount =
        combine(
            selectedOption,
            indexChips,
        ) { selection, t -> Pair(selection, t) }
            .flatMapLatest { (selection, t) ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(selection, t)
                database.getUniqueSongCountInRange(fromTimeStamp, toTimeStamp)
            }.stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val uniqueArtistsCount =
        combine(
            selectedOption,
            indexChips,
        ) { selection, t -> Pair(selection, t) }
            .flatMapLatest { (selection, t) ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(selection, t)
                database.getUniqueArtistCountInRange(fromTimeStamp, toTimeStamp)
            }.stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val uniqueAlbumsCount =
        combine(
            selectedOption,
            indexChips,
        ) { selection, t -> Pair(selection, t) }
            .flatMapLatest { (selection, t) ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(selection, t)
                database.getUniqueAlbumCountInRange(fromTimeStamp, toTimeStamp)
            }.stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val allTimeSongsCount = database.getUniqueSongCountInRange(0, Long.MAX_VALUE)
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val allTimeArtistsCount = database.getUniqueArtistCountInRange(0, Long.MAX_VALUE)
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val allTimeAlbumsCount = database.getUniqueAlbumCountInRange(0, Long.MAX_VALUE)
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val mostPlayedSongsStats =
        combine(
            selectedOption,
            indexChips,
            context.dataStore.data.map { it[HideVideoSongsKey] ?: false }.distinctUntilChanged()
        ) { first, second, third -> Triple(first, second, third) }
            .flatMapLatest { (selection, t, hideVideoSongs) ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(selection, t)
                database
                    .mostPlayedSongsStats(
                        fromTimeStamp = fromTimeStamp - 1,
                        limit = -1,
                        toTimeStamp = toTimeStamp,
                    ).map { songs ->
                        if (hideVideoSongs) songs.filter { !it.isVideo } else songs
                    }
            }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val mostPlayedSongs =
        combine(
            selectedOption,
            indexChips,
            context.dataStore.data.map { it[HideVideoSongsKey] ?: false }.distinctUntilChanged()
        ) { first, second, third -> Triple(first, second, third) }
            .flatMapLatest { (selection, t, hideVideoSongs) ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(selection, t)
                database
                    .mostPlayedSongs(
                        fromTimeStamp = fromTimeStamp - 1,
                        limit = -1,
                        toTimeStamp = toTimeStamp,
                    ).map { songs ->
                        if (hideVideoSongs) songs.filter { !it.song.isVideo } else songs
                    }
            }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val mostPlayedArtists =
        combine(
            selectedOption,
            indexChips,
        ) { first, second -> Pair(first, second) }
            .flatMapLatest { (selection, t) ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(selection, t)
                database
                    .mostPlayedArtists(
                        fromTimeStamp = fromTimeStamp - 1,
                        limit = -1,
                        toTimeStamp = toTimeStamp,
                    ).map { artists ->
                        // Local artists are part of the stats too.
                        artists
                    }
            }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val mostPlayedAlbums =
        combine(
            selectedOption,
            indexChips,
        ) { first, second -> Pair(first, second) }
            .flatMapLatest { (selection, t) ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(selection, t)
                database.mostPlayedAlbums(
                    fromTimeStamp = fromTimeStamp - 1,
                    limit = -1,
                    toTimeStamp = toTimeStamp,
                )
            }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val selectedPlaylistMode = MutableStateFlow<PlaylistStatsMode?>(null)

    fun selectPlaylistMode(mode: PlaylistStatsMode) {
        selectedPlaylistMode.value = mode
    }

    private val rankingRefresh = MutableStateFlow(0)
    private val playlistContext = combine(
        selectedOption, indexChips,
        context.dataStore.data.map { prefs ->
            val account = prefs[InnerTubeCookieKey]?.takeIf { it.isNotBlank() }?.let { cookie ->
                "user_" + MessageDigest.getInstance("SHA-256").digest(cookie.toByteArray()).joinToString("") { "%02x".format(it) }
            } ?: "guest"
            (prefs[HideVideoSongsKey] ?: false) to account
        }.distinctUntilChanged(),
    ) { option, index, (hideVideos, account) -> PlaylistQueryContext(option, index, hideVideos, account) }
        .distinctUntilChanged()

    private val automaticPlaylistMode = MutableStateFlow<Pair<PlaylistQueryContext, PlaylistStatsMode>?>(null)

    fun retryPlaylistRankings() {
        rankingRefresh.value += 1
    }

    private fun Flow<List<TopPlaylist>>.rankingState(query: PlaylistQueryContext): Flow<PlaylistRankingState> =
        map { PlaylistRankingState(items = it, loading = false, query = query) }
            .onStart { emit(PlaylistRankingState(query = query)) }
            .catch { error ->
                reportException(error)
                emit(PlaylistRankingState(loading = false, failed = true, query = query))
            }

    private val realRanking: StateFlow<PlaylistRankingState> =
        rankingRefresh.flatMapLatest {
            combine(
                playlistContext,
                database.allPlaylistOrigins(),
                database.playlistsByNameAsc(),
            ) { query, origins, localPlaylists ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(query.option, query.index)
                database.mostPlayedPlaylists(
                    fromTimeStamp = fromTimeStamp,
                    toTimeStamp = toTimeStamp + 1,
                    excludeVideos = query.hideVideos,
                    limit = 5,
                ).map { stats ->
                    val originMap = origins.associateBy { it.key }
                    val localMap = localPlaylists.associateBy { it.id }
                    val localByBrowseId = localPlaylists.mapNotNull { lp ->
                        lp.playlist.browseId?.let { it to lp.playlist }
                    }.toMap()

                    stats.map { stat ->
                        val origin = originMap[stat.playlistKey]
                        val isRemote = stat.playlistKey.startsWith("remote:")
                        val browseId = if (isRemote) stat.playlistKey.removePrefix("remote:") else null
                        val localId = if (!isRemote && stat.playlistKey.startsWith("local:")) {
                            stat.playlistKey.removePrefix("local:")
                        } else null

                        val localPlaylist = (localId?.let { localMap[it]?.playlist } ?: browseId?.let { localByBrowseId[it] })
                        val name = localPlaylist?.name ?: origin?.name ?: context.getString(R.string.stats_unknown_playlist)
                        val thumbnail = origin?.thumbnailUrl ?: localPlaylist?.thumbnailUrl
                        val isAvailable = if (localId != null) localPlaylist != null else true

                        TopPlaylist(
                            key = stat.playlistKey,
                            name = name,
                            playTimeMs = stat.playTimeMs,
                            playCount = stat.playCount,
                            thumbnailUrl = thumbnail,
                            isAvailable = isAvailable,
                            localId = localPlaylist?.id ?: localId,
                            browseId = browseId,
                            isEstimated = false,
                        )
                    }
                }.rankingState(query)
            }.flatMapLatest { it }
            .onStart { emit(PlaylistRankingState()) }
            .catch { emit(PlaylistRankingState(loading = false, failed = true, query = playlistContext.first())) }
        }.stateIn(viewModelScope, SharingStarted.Lazily, PlaylistRankingState())

    private val playlistCandidatesFlow: Flow<List<PlaylistCandidate>> =
        combine(
            database.allPlaylistSongMaps(),
            database.playlistsByNameAsc(),
            playlistMembershipRepository.revision,
        ) { allSongMaps, localPlaylists, _ ->
            val songsByPlaylist = allSongMaps.groupBy { it.playlistId }
            val remoteSnapshots = playlistMembershipRepository.getAllRemoteSnapshots()

            val localCandidates = localPlaylists.mapNotNull { p ->
                if (p.id == "LMR" || p.id == "DL") return@mapNotNull null
                val songs = songsByPlaylist[p.id]?.map { it.songId }?.toSet().orEmpty()
                if (songs.isEmpty()) return@mapNotNull null
                val key = if (p.playlist.browseId != null) "remote:${p.playlist.browseId}" else "local:${p.id}"
                PlaylistCandidate(
                    key = key,
                    localId = p.id,
                    browseId = p.playlist.browseId,
                    name = p.playlist.name,
                    thumbnailUrl = p.playlist.thumbnailUrl ?: p.songThumbnails.firstOrNull { it != null },
                    songIds = songs,
                    isAvailable = true,
                    isComplete = p.playlist.browseId == null || p.playlist.isLocal ||
                        (p.playlist.remoteSongCount != null && songs.size == p.playlist.remoteSongCount),
                )
            }

            val remoteCandidates = remoteSnapshots.values
                .filter { it.isComplete && it.songIds.isNotEmpty() }
                .map { s ->
                    PlaylistCandidate(
                        key = s.key,
                        localId = null,
                        browseId = s.browseId,
                        name = s.name,
                        thumbnailUrl = s.thumbnailUrl,
                        songIds = s.songIds.toSet(),
                        isAvailable = true,
                        accountContext = s.accountContext,
                    )
                }

            PlaylistEstimationCalculator.resolveCandidates(localCandidates, remoteCandidates)
        }

    private val estimatedRanking: StateFlow<PlaylistRankingState> =
        rankingRefresh.flatMapLatest {
            combine(
                playlistContext,
                playlistCandidatesFlow,
            ) { query, allCandidates ->
                val (fromTimeStamp, toTimeStamp) = getPeriodRange(query.option, query.index)
                database.songPlayTimesInRange(
                    fromTimeStamp = fromTimeStamp,
                    toTimeStamp = toTimeStamp + 1,
                    excludeVideos = query.hideVideos,
                ).map { songPlayTimesList ->
                    val songPlayTimes = songPlayTimesList.associate { it.songId to it.totalPlayTime }
                    if (songPlayTimes.isEmpty()) {
                        return@map emptyList()
                    }

                    PlaylistEstimationCalculator.calculate(allCandidates, songPlayTimes, limit = 5, accountContext = query.account)
                }.rankingState(query)
            }.flatMapLatest { it }
            .onStart { emit(PlaylistRankingState()) }
            .catch { emit(PlaylistRankingState(loading = false, failed = true, query = playlistContext.first())) }
        }.stateIn(viewModelScope, SharingStarted.Lazily, PlaylistRankingState())

    val effectivePlaylistMode: StateFlow<PlaylistStatsMode> =
        combine(selectedPlaylistMode, automaticPlaylistMode, playlistContext) { selected, automatic, query ->
            selected ?: automatic?.takeIf { it.first == query }?.second ?: PlaylistStatsMode.REAL
        }.stateIn(viewModelScope, SharingStarted.Lazily, PlaylistStatsMode.REAL)

    val playlistRankingState: StateFlow<PlaylistRankingState> =
        combine(selectedPlaylistMode, automaticPlaylistMode, realRanking, estimatedRanking, playlistContext) { selected, automatic, real, estimated, query ->
            val initial = automatic?.takeIf { it.first == query }?.second
            if (selected == null && initial == null) {
                if ((real.query == query && real.failed) || (estimated.query == query && estimated.failed))
                    PlaylistRankingState(loading = false, failed = true, query = query)
                else PlaylistRankingState(query = query)
            } else {
                val chosen = if ((selected ?: initial) == PlaylistStatsMode.ESTIMATED) estimated else real
                if (chosen.query == query) chosen else PlaylistRankingState(query = query)
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, PlaylistRankingState())

    val mostPlayedPlaylists = playlistRankingState.map { it.items }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val pendingRemotePlaylists: StateFlow<List<PlaylistOriginEntity>> =
        combine(
            database.allPlaylistOrigins(),
            database.playlistsByNameAsc(),
            playlistMembershipRepository.revision,
        ) { origins, localPlaylists, _ ->
            val localBrowseIds = localPlaylists.filter { p ->
                p.playlist.isLocal || (p.playlist.remoteSongCount != null && p.songCount == p.playlist.remoteSongCount)
            }.mapNotNull { it.playlist.browseId }.toSet()
            val remoteSnapshots = playlistMembershipRepository.getAllRemoteSnapshots()
            val staged = playlistMembershipRepository.getAllRemoteSnapshots(stagingOnly = true)

            origins.filter { origin ->
                val browseId = origin.browseId
                browseId != null &&
                    ((browseId !in localBrowseIds && remoteSnapshots[origin.key]?.isComplete != true) ||
                        staged[origin.key]?.isComplete == false)
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val partialBrowseIds = playlistMembershipRepository.revision.map {
        playlistMembershipRepository.getAllRemoteSnapshots(stagingOnly = true).values
            .filter { !it.isComplete && it.songIds.isNotEmpty() }.map { it.browseId }.toSet()
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptySet())

    val syncingBrowseIds = MutableStateFlow<Set<String>>(emptySet())
    val failedSyncBrowseIds = MutableStateFlow<Set<String>>(emptySet())

    fun syncPlaylistContent(browseId: String, name: String? = null, thumb: String? = null) {
        if (browseId in syncingBrowseIds.value) return
        syncingBrowseIds.value = syncingBrowseIds.value + browseId
        viewModelScope.launch {
            failedSyncBrowseIds.value = failedSyncBrowseIds.value - browseId
            try {
                playlistMembershipRepository.syncRemotePlaylist(browseId, name, thumb).onFailure {
                    failedSyncBrowseIds.value = failedSyncBrowseIds.value + browseId
                    reportException(it)
                }
            } finally {
                syncingBrowseIds.value = syncingBrowseIds.value - browseId
            }
        }
    }

    val playlistTrackingStartDate = context.dataStore.data
        .map { it[PlaylistTrackingStartDateKey] ?: 0L }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Lazily, 0L)

    val isBeforePlaylistCoverage =
        combine(
            selectedOption,
            indexChips,
            playlistTrackingStartDate,
        ) { selection, t, trackingStartDate ->
            if (trackingStartDate == 0L) return@combine false
            val (fromTimeStamp, _) = getPeriodRange(selection, t)
            fromTimeStamp < trackingStartDate
        }.stateIn(viewModelScope, SharingStarted.Lazily, false)

    val weeklyRecapCard: StateFlow<RecapCardUiState?> =
        combine(
            database.recapRecords(),
            database.firstEvent(),
            context.dataStore.data.map { it[HideVideoSongsKey] ?: false }.distinctUntilChanged(),
        ) { records, firstEvent, hideVideos ->
            Triple(records, firstEvent, hideVideos)
        }.flatMapLatest { (records, _, hideVideos) ->
            flow {
                val now = LocalDateTime.now()
                val locale = Locale.getDefault()
                val recordMap = records.associateBy { it.periodKey }
                val lastClosed = RecapPeriods.lastClosedWeek(now, locale)
                val currentWeek = RecapPeriods.currentWeek(now, locale)

                val closedCard = findEligibleClosed(lastClosed, WEEK_CLOSED_LOOKBACK, hideVideos)

                if (closedCard != null) {
                    val offered = closedCard.period

                    emit(
                        RecapCardUiState(
                            titleRes = R.string.stats_your_week,
                            periodKey = offered.key,
                            periodLabel = offered.label(context),
                            isClosed = true,
                            isReady = true,
                            minutes = closedCard.minutes,
                            targetMinutes = offered.minMinutes,
                            songsCount = closedCard.songs,
                            targetSongs = offered.minSongs,
                            readStatus = recordMap[offered.key].readState(offered),
                            thumbnailUrl = topSongThumbnail(offered, hideVideos),
                            secondaryPeriodKey = currentWeek.key,
                            secondaryLabelRes = R.string.stats_view_current_week,
                        )
                    )
                } else {
                    val current = measurePeriod(currentWeek, hideVideos)

                    emit(
                        RecapCardUiState(
                            titleRes = R.string.stats_your_week,
                            periodKey = currentWeek.key,
                            periodLabel = currentWeek.label(context),
                            isClosed = false,
                            isReady = current.minutes >= currentWeek.minMinutes && current.songs >= currentWeek.minSongs,
                            minutes = current.minutes,
                            targetMinutes = currentWeek.minMinutes,
                            songsCount = current.songs,
                            targetSongs = currentWeek.minSongs,
                            readStatus = recordMap[currentWeek.key].readState(currentWeek),
                            thumbnailUrl = topSongThumbnail(currentWeek, hideVideos),
                            secondaryPeriodKey = null,
                            secondaryLabelRes = null,
                        )
                    )
                }
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    val monthlyRecapCard: StateFlow<RecapCardUiState?> =
        combine(
            database.recapRecords(),
            database.firstEvent(),
            context.dataStore.data.map { it[HideVideoSongsKey] ?: false }.distinctUntilChanged(),
        ) { records, firstEvent, hideVideos ->
            Triple(records, firstEvent, hideVideos)
        }.flatMapLatest { (records, _, hideVideos) ->
            flow {
                val now = LocalDateTime.now()
                val recordMap = records.associateBy { it.periodKey }
                val previousMonth = RecapPeriods.previousMonth(now)
                val currentMonth = RecapPeriods.currentMonth(now)

                val closedCard = findEligibleClosed(previousMonth, MONTH_CLOSED_LOOKBACK, hideVideos)

                if (closedCard != null) {
                    val offered = closedCard.period

                    emit(
                        RecapCardUiState(
                            titleRes = R.string.stats_your_month,
                            periodKey = offered.key,
                            periodLabel = offered.label(context),
                            isClosed = true,
                            isReady = true,
                            minutes = closedCard.minutes,
                            targetMinutes = offered.minMinutes,
                            songsCount = closedCard.songs,
                            targetSongs = offered.minSongs,
                            readStatus = recordMap[offered.key].readState(offered),
                            thumbnailUrl = topSongThumbnail(offered, hideVideos),
                            secondaryPeriodKey = currentMonth.key,
                            secondaryLabelRes = R.string.stats_view_current_month,
                        )
                    )
                } else {
                    val current = measurePeriod(currentMonth, hideVideos)

                    emit(
                        RecapCardUiState(
                            titleRes = R.string.stats_your_month,
                            periodKey = currentMonth.key,
                            periodLabel = currentMonth.label(context),
                            isClosed = false,
                            isReady = current.minutes >= currentMonth.minMinutes && current.songs >= currentMonth.minSongs,
                            minutes = current.minutes,
                            targetMinutes = currentMonth.minMinutes,
                            songsCount = current.songs,
                            targetSongs = currentMonth.minSongs,
                            readStatus = recordMap[currentMonth.key].readState(currentMonth),
                            thumbnailUrl = topSongThumbnail(currentMonth, hideVideos),
                            secondaryPeriodKey = null,
                            secondaryLabelRes = null,
                        )
                    )
                }
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    val contextualRecapCard: StateFlow<RecapCardUiState?> =
        combine(
            selectedOption,
            indexChips,
            database.recapRecords(),
            context.dataStore.data.map { it[HideVideoSongsKey] ?: false }.distinctUntilChanged(),
        ) { selection, t, records, hideVideos ->
            val now = LocalDateTime.now()
            val recordMap = records.associateBy { it.periodKey }
            val firstDay = WeekFields.of(Locale.getDefault()).firstDayOfWeek

            val period: RecapPeriod? = when (selection) {
                OptionStats.WEEKS -> {
                    val currentStart = now.toLocalDate().with(TemporalAdjusters.previousOrSame(firstDay))
                    val weekStart = currentStart.minusWeeks(t.toLong())
                    RecapPeriod.Week(weekStart, now, firstDay)
                }
                OptionStats.MONTHS -> {
                    val currentStart = now.toLocalDate().withDayOfMonth(1)
                    val targetMonth = currentStart.minusMonths(t.toLong())
                    RecapPeriod.Month(targetMonth.year, targetMonth.monthValue, now)
                }
                OptionStats.YEARS -> {
                    val targetYear = now.year - t
                    RecapPeriod.Year(targetYear, now)
                }
                OptionStats.CONTINUOUS -> null
            }

            if (period != null) {
                val progress = measurePeriod(period, hideVideos)
                val isReady = progress.minutes >= period.minMinutes && progress.songs >= period.minSongs
                val titleRes = when (selection) {
                    OptionStats.WEEKS -> if (!period.isClosed) R.string.stats_your_week else R.string.recap_this_week
                    OptionStats.MONTHS -> if (!period.isClosed) R.string.stats_your_month else R.string.recap_this_month
                    else -> R.string.stats_your_recaps
                }

                RecapCardUiState(
                    titleRes = titleRes,
                    periodKey = period.key,
                    periodLabel = period.label(context),
                    isClosed = period.isClosed,
                    isReady = isReady,
                    minutes = progress.minutes,
                    targetMinutes = period.minMinutes,
                    songsCount = progress.songs,
                    targetSongs = period.minSongs,
                    readStatus = recordMap[period.key].readState(period),
                    thumbnailUrl = topSongThumbnail(period, hideVideos),
                    secondaryPeriodKey = null,
                    secondaryLabelRes = null,
                )
            } else {
                null
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** Last closed period that reaches its own threshold, searched newest first. */
    private suspend fun findEligibleClosed(
        first: RecapPeriod,
        maxLookback: Int,
        hideVideos: Boolean,
    ): PeriodProgress? {
        var candidate: RecapPeriod? = first
        var inspected = 0
        while (candidate != null && inspected < maxLookback) {
            val progress = measurePeriod(candidate, hideVideos)
            if (progress.minutes >= candidate.minMinutes && progress.songs >= candidate.minSongs) {
                return progress
            }
            candidate = candidate.previous
            inspected++
        }
        return null
    }

    private suspend fun measurePeriod(period: RecapPeriod, hideVideos: Boolean): PeriodProgress {
        val stats = database.periodStats(
            fromTimeStamp = period.fromMillis,
            toTimeStamp = period.toExclusiveMillis,
            excludeVideos = hideVideos,
        ).first()
        return PeriodProgress(
            period = period,
            minutes = stats.totalPlayTime / 1000 / 60,
            songs = stats.uniqueSongs,
        )
    }

    private suspend fun topSongThumbnail(period: RecapPeriod, hideVideos: Boolean): String? =
        database.mostPlayedSongsStats(
            fromTimeStamp = period.fromMillis - 1,
            limit = 5,
            toTimeStamp = period.toInclusiveMillis,
        ).first()
            .firstOrNull { !hideVideos || !it.isVideo }
            ?.thumbnailUrl

    private data class PeriodProgress(
        val period: RecapPeriod,
        val minutes: Long,
        val songs: Int,
    )

    val firstEvent =
        database
            .firstEvent()
            .stateIn(viewModelScope, SharingStarted.Lazily, null)

    init {
        viewModelScope.launch {
            combine(playlistContext, realRanking, estimatedRanking) { query, real, estimated ->
                if (real.query == query && estimated.query == query) initialPlaylistMode(real, estimated)?.let { query to it }
                else null
            }.collect { initial ->
                if (initial != null && automaticPlaylistMode.value?.first != initial.first) automaticPlaylistMode.value = initial
            }
        }
        viewModelScope.launch {
            mostPlayedArtists.collect { artists ->
                artists
                    .map { it.artist }
                    .filter {
                        it.thumbnailUrl == null || Duration.between(
                            it.lastUpdateTime,
                            LocalDateTime.now()
                        ) > Duration.ofDays(10)
                    }.forEach { artist ->
                        YouTube.artist(artist.id).onSuccess { artistPage ->
                            database.query {
                                update(artist, artistPage)
                            }
                        }
                    }
            }
        }
        viewModelScope.launch {
            mostPlayedAlbums.collect { albums ->
                albums
                    .filter {
                        it.album.songCount == 0
                    }.forEach { album ->
                        YouTube
                            .album(album.id)
                            .onSuccess { albumPage ->
                                database.query {
                                    update(album.album, albumPage, album.artists)
                                }
                            }.onFailure {
                                reportException(it)
                                if (it.message?.contains("NOT_FOUND") == true) {
                                    database.query {
                                        delete(album.album)
                                    }
                                }
                            }
                    }
            }
        }
    }
}

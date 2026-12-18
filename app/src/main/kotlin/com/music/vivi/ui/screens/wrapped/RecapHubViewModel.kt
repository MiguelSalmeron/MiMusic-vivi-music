/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.vivi.R
import com.music.vivi.constants.CloudRecapsKey
import com.music.vivi.constants.HideVideoSongsKey
import com.music.vivi.constants.RecapNotificationsEnabledKey
import com.music.vivi.constants.RecapNotificationsOfferedKey
import com.music.vivi.db.DatabaseDao
import com.music.vivi.mimusic.MimusicSync
import com.music.vivi.utils.dataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject

enum class RecapFilter(@StringRes val labelRes: Int) {
    ALL(R.string.recap_hub_filter_all),
    MONTHLY(R.string.recap_hub_filter_monthly),
    WEEKLY(R.string.recap_hub_filter_weekly),
    ;

    fun matches(period: RecapPeriod): Boolean = when (period) {
        is RecapPeriod.Month -> this != WEEKLY
        is RecapPeriod.Week -> this != MONTHLY
        else -> false
    }
}

data class RecapHubItem(
    val period: RecapPeriod,
    val label: String,
    val minutes: Long,
    val status: RecapReadState,
    val uniqueSongs: Int,
    val coverUrl: String? = null,
    val secondaryCoverUrl: String? = null,
    val highlightText: String? = null,
) {
    val isWrapped: Boolean get() = period.isWrapped
    val year: Int get() = period.start.year
}

data class RecapHubUiState(
    val isLoading: Boolean = true,
    val error: Boolean = false,
    val wrappedItems: List<RecapHubItem> = emptyList(),
    val recapItems: List<RecapHubItem> = emptyList(),
    val filter: RecapFilter = RecapFilter.ALL,
    val isLoadingRecaps: Boolean = false,
    val canLoadMore: Boolean = false,
    val notificationOptIn: Boolean = false,
    val nextWrappedDate: LocalDate? = null,
    val nextRecapDate: LocalDate? = null,
    val artworkGeneration: Long = 0,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class RecapHubViewModel @Inject constructor(
    private val databaseDao: DatabaseDao,
    private val recapSelector: SelectingRecapDataSource,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val requests = MutableStateFlow(PageRequest())
    private val refresh = MutableStateFlow(0)
    private val artworkCache = MutableStateFlow(ArtworkCache())
    private val preferences = context.dataStore.data.shareIn(viewModelScope, sharing, replay = 1)

    private val pages = combine(
        databaseDao.eventCount().debounce(200),
        preferences.map { it[HideVideoSongsKey] == true }.distinctUntilChanged(),
        preferences.map { it[CloudRecapsKey] == true }.distinctUntilChanged(),
        MimusicSync.recapCacheVersion,
        refresh,
    ) { count, hideVideos, cloudRecaps, _, _ -> Triple(count, hideVideos, cloudRecaps) }
        .flatMapLatest { (count, hideVideos, cloudRecaps) ->
            flow {
                val generation = artworkCache.updateAndGet {
                    ArtworkCache(generation = it.generation + 1, hideVideos = hideVideos)
                }.generation
                val now = LocalDateTime.now()
                val locale = Locale.getDefault()
                val cloudFirst = if (cloudRecaps) {
                    recapSelector.bounds(hideVideos)?.firstAtMs?.let { ms ->
                        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDateTime()
                    }
                } else null
                val firstPlayedAt = cloudFirst ?: if (count > 0) databaseDao.firstEvent().first()?.event?.timestamp else null
                val candidates = firstPlayedAt?.let { start ->
                    RecapPeriods.closedCandidates(now, locale)
                        .filter { it.endExclusive.isAfter(start) }
                        .sortedWith(
                            compareByDescending<RecapPeriod> { it.endExclusive }
                                .thenByDescending { it is RecapPeriod.Year },
                        )
                }.orEmpty()
                val wrapped = candidates.filter { it.isWrapped }.mapNotNull { loadItem(it, hideVideos) }
                val recaps = candidates.filterNot { it.isWrapped }
                val recapCache = mutableMapOf<String, RecapHubItem?>()
                val nextWrappedDate = RecapPeriods.currentHalf(now).endExclusive.toLocalDate()
                val nextRecapDate = RecapPeriods.currentWeek(now, locale).endExclusive.toLocalDate()
                val canOfferNotifications = firstPlayedAt?.isAfter(now.minusDays(14)) == false

                emitAll(requests.mapLatest { request ->
                    val items = mutableListOf<RecapHubItem>()
                    for (period in recaps) {
                        if (!request.filter.matches(period)) continue
                        if (!recapCache.containsKey(period.key)) {
                            recapCache[period.key] = loadItem(period, hideVideos)
                        }
                        recapCache[period.key]?.let(items::add)
                        if (items.size > request.limit) break
                    }

                    HubPage(
                        request = request,
                        wrapped = wrapped,
                        recaps = items.take(request.limit),
                        canLoadMore = items.size > request.limit,
                        canOfferNotifications = canOfferNotifications,
                        nextWrappedDate = nextWrappedDate,
                        nextRecapDate = nextRecapDate,
                        generation = generation,
                    )
                })
            }.catch {
                Timber.tag("RecapHubViewModel").e(it, "Could not load recaps")
                emit(HubPage(error = true))
            }
        }
        .flowOn(Dispatchers.IO)
        .onStart { emit(HubPage(isLoading = true)) }

    val uiState = combine(
        pages,
        requests,
        databaseDao.recapRecords(),
        preferences,
        artworkCache,
    ) { page, request, records, prefs, cache ->
        val byKey = records.associateBy { it.periodKey }
        val artwork = if (cache.generation == page.generation) cache.items else emptyMap()
        fun decorate(item: RecapHubItem): RecapHubItem {
            val cover = artwork[item.period.key]
            return item.copy(
                status = byKey[item.period.key].readState(item.period),
                coverUrl = cover?.coverUrl,
                secondaryCoverUrl = cover?.secondaryCoverUrl,
                highlightText = cover?.highlightText,
            )
        }
        RecapHubUiState(
            isLoading = page.isLoading,
            error = page.error,
            wrappedItems = page.wrapped.map(::decorate),
            recapItems = page.recaps.filter { request.filter.matches(it.period) }.map(::decorate),
            filter = request.filter,
            isLoadingRecaps = page.request != request,
            canLoadMore = page.canLoadMore,
            notificationOptIn = page.canOfferNotifications &&
                prefs[RecapNotificationsEnabledKey] != true &&
                prefs[RecapNotificationsOfferedKey] != true,
            nextWrappedDate = page.nextWrappedDate,
            nextRecapDate = page.nextRecapDate,
            artworkGeneration = page.generation,
        )
    }.stateIn(viewModelScope, sharing, RecapHubUiState())

    fun retry() {
        refresh.update { it + 1 }
    }

    fun selectFilter(filter: RecapFilter) {
        requests.update { if (it.filter == filter) it else PageRequest(filter) }
    }

    fun loadMore() {
        val state = uiState.value
        if (!state.canLoadMore || state.isLoadingRecaps) return
        requests.update { it.copy(limit = it.limit + PAGE_SIZE) }
    }

    suspend fun loadArtwork(period: RecapPeriod, generation: Long) {
        val cache = artworkCache.value
        if (cache.generation != generation || period.key in cache.items) return

        try {
            val artwork = withContext(Dispatchers.IO) {
                coroutineScope {
                    val source = recapSelector.select(period, cache.hideVideos).source
                    val songs = async {
                        source.top(
                            kind = RecapTopKind.SONG,
                            period = period,
                            limit = 2,
                            offset = 0,
                            hideVideos = cache.hideVideos,
                        )
                    }
                    val topArtist = async {
                        source.top(
                            kind = RecapTopKind.ARTIST,
                            period = period,
                            limit = 1,
                            offset = 0,
                            hideVideos = cache.hideVideos,
                        ).firstOrNull()
                    }
                    val topSongs = songs.await()
                    val song = topSongs.firstOrNull()
                    val artist = topArtist.await()
                    val covers = listOfNotNull(
                        song?.thumbnailUrl,
                        artist?.thumbnailUrl,
                        topSongs.getOrNull(1)?.thumbnailUrl,
                    ).filter { it.isNotBlank() }.distinct()
                    RecapArtwork(
                        coverUrl = covers.firstOrNull(),
                        secondaryCoverUrl = covers.getOrNull(1).takeIf { period.isWrapped },
                        highlightText = song?.let {
                            listOfNotNull(it.title, it.subtitle).filter(String::isNotBlank).joinToString(" · ")
                        }?.takeIf(String::isNotBlank) ?: artist?.title,
                    )
                }
            }

            artworkCache.update { latest ->
                if (latest.generation != generation) latest
                else latest.copy(items = latest.items + (period.key to artwork))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("RecapHubViewModel").w(e, "Could not load recap artwork")
        }
    }

    fun enableNotifications() {
        viewModelScope.launch(Dispatchers.IO) {
            context.dataStore.edit {
                it[RecapNotificationsEnabledKey] = true
                it[RecapNotificationsOfferedKey] = true
            }
            RecapNotifications.schedule(context)
        }
    }

    fun dismissNotifications() {
        viewModelScope.launch(Dispatchers.IO) {
            context.dataStore.edit {
                it[RecapNotificationsOfferedKey] = true
            }
        }
    }

    private suspend fun loadItem(period: RecapPeriod, hideVideos: Boolean): RecapHubItem? {
        // Cached per session; falls back to Room after 5 s so the Hub never waits on the network.
        val stats = recapSelector.select(period, hideVideos, detailed = false, useCache = true).summary
        val minutes = stats.totalPlayTimeMs / 60_000
        if (!period.isEligible(minutes, stats.uniqueSongs)) return null

        return RecapHubItem(
            period = period,
            label = period.label(context),
            minutes = minutes,
            status = RecapReadState.NEW,
            uniqueSongs = stats.uniqueSongs,
        )
    }

    private data class PageRequest(
        val filter: RecapFilter = RecapFilter.ALL,
        val limit: Int = PAGE_SIZE,
    )

    private data class HubPage(
        val request: PageRequest = PageRequest(),
        val wrapped: List<RecapHubItem> = emptyList(),
        val recaps: List<RecapHubItem> = emptyList(),
        val canLoadMore: Boolean = false,
        val canOfferNotifications: Boolean = false,
        val nextWrappedDate: LocalDate? = null,
        val nextRecapDate: LocalDate? = null,
        val generation: Long = 0,
        val isLoading: Boolean = false,
        val error: Boolean = false,
    )

    private data class RecapArtwork(
        val coverUrl: String?,
        val secondaryCoverUrl: String?,
        val highlightText: String?,
    )

    private data class ArtworkCache(
        val generation: Long = 0,
        val hideVideos: Boolean = false,
        val items: Map<String, RecapArtwork> = emptyMap(),
    )

    private companion object {
        const val PAGE_SIZE = 12
        val sharing = SharingStarted.WhileSubscribed(5_000)
    }
}

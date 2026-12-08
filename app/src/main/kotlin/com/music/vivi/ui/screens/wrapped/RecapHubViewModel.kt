/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.vivi.R
import com.music.vivi.constants.HideVideoSongsKey
import com.music.vivi.constants.RecapNotificationsEnabledKey
import com.music.vivi.constants.RecapNotificationsOfferedKey
import com.music.vivi.db.DatabaseDao
import com.music.vivi.db.entities.RecapRecordEntity
import com.music.vivi.utils.dataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.LocalDateTime
import java.util.Locale
import javax.inject.Inject

enum class RecapStatus {
    NEW,
    IN_PROGRESS,
    SEEN,
    UNFINISHED,
    LOCKED,
}

data class RecapHubItem(
    val period: RecapPeriod,
    val label: String,
    val minutes: Long,
    val status: RecapStatus,
    val missingMinutes: Long = 0,
    val missingSongs: Int = 0,
)

data class RecapArchiveYear(
    val year: Int,
    val items: List<RecapHubItem>,
)

data class RecapHubUiState(
    val isLoading: Boolean = true,
    val error: Boolean = false,
    val hasData: Boolean = false,
    val hero: RecapHubItem? = null,
    val today: RecapHubItem? = null,
    val yesterday: RecapHubItem? = null,
    val inProgress: List<RecapHubItem> = emptyList(),
    val archive: List<RecapArchiveYear> = emptyList(),
    val history: RecapHubItem? = null,
    val canLoadMore: Boolean = false,
    val notificationOptIn: Boolean = false,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class RecapHubViewModel @Inject constructor(
    private val databaseDao: DatabaseDao,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RecapHubUiState())
    val uiState = _uiState.asStateFlow()

    private var lastRecords: List<RecapRecordEntity> = emptyList()
    private var currentArchiveLimit = ARCHIVE_PAGE_SIZE

    init {
        viewModelScope.launch(Dispatchers.IO) {
            combine(
                databaseDao.eventCount(),
                databaseDao.recapRecords(),
            ) { _, records -> records }
                .debounce(500)
                .collect { records ->
                    lastRecords = records
                    load(records)
                }
        }
    }

    fun retry() {
        viewModelScope.launch(Dispatchers.IO) {
            load(lastRecords)
        }
    }

    /** Archives are paged so opening the Hub never queries every week of every year at once. */
    fun loadMore() {
        if (!_uiState.value.canLoadMore) return
        currentArchiveLimit += ARCHIVE_PAGE_SIZE
        viewModelScope.launch(Dispatchers.IO) {
            load(lastRecords)
        }
    }

    fun enableNotifications() {
        viewModelScope.launch(Dispatchers.IO) {
            context.dataStore.edit {
                it[RecapNotificationsEnabledKey] = true
                it[RecapNotificationsOfferedKey] = true
            }
            RecapNotifications.schedule(context)
            _uiState.value = _uiState.value.copy(notificationOptIn = false)
        }
    }

    fun dismissNotifications() {
        viewModelScope.launch(Dispatchers.IO) {
            context.dataStore.edit {
                it[RecapNotificationsOfferedKey] = true
            }
            _uiState.value = _uiState.value.copy(notificationOptIn = false)
        }
    }

    /** Names the running period ("This week · 12 - 18 oct") instead of a bare date range. */
    private fun labelFor(period: RecapPeriod): String {
        val prefixRes = when {
            period.isClosed -> null
            period is RecapPeriod.Week -> R.string.recap_this_week
            period is RecapPeriod.Month -> R.string.recap_this_month
            period is RecapPeriod.Season -> R.string.recap_this_season
            period is RecapPeriod.Half -> R.string.recap_this_half
            period is RecapPeriod.Year -> R.string.recap_this_year
            else -> null
        } ?: return period.label(context)

        return "${context.getString(prefixRes)} · ${period.label(context)}"
    }

    private suspend fun load(records: List<RecapRecordEntity>) {
        try {
            val now = LocalDateTime.now()
            val locale = Locale.getDefault()
            val firstEvent = databaseDao.firstEvent().first()
            val prefs = context.dataStore.data.first()
            val hideVideos = prefs[HideVideoSongsKey] ?: false
            val recordByKey = records.associateBy { it.periodKey }

            if (firstEvent == null) {
                _uiState.value = RecapHubUiState(isLoading = false)
                return
            }

            val firstEventTime = firstEvent.event.timestamp

            suspend fun itemOf(period: RecapPeriod): RecapHubItem? {
                val record = recordByKey[period.key]
                val stats = databaseDao
                    .periodStats(
                        fromTimeStamp = period.fromMillis,
                        toTimeStamp = period.toExclusiveMillis,
                        excludeVideos = hideVideos,
                    )
                    .first()
                val minutes = stats.totalPlayTime / 1000 / 60
                val songs = stats.uniqueSongs

                if (minutes <= 0 && record == null) return null

                val status = if (!period.isClosed) {
                    RecapStatus.IN_PROGRESS
                } else {
                    when {
                        record?.completedAt != null -> RecapStatus.SEEN
                        record?.openedAt != null -> RecapStatus.UNFINISHED
                        minutes >= period.minMinutes && songs >= period.minSongs -> RecapStatus.NEW
                        else -> RecapStatus.LOCKED
                    }
                }

                return RecapHubItem(
                    period = period,
                    label = labelFor(period),
                    minutes = minutes,
                    status = status,
                    missingMinutes = period.missingMinutes(minutes),
                    missingSongs = period.missingSongs(songs),
                )
            }

            val today = itemOf(RecapPeriods.today(now))
            val yesterday = itemOf(RecapPeriods.yesterday(now))

            val allTime = RecapPeriods.allTime(firstEventTime, now)
            val inProgressPeriods = buildList {
                add(RecapPeriods.currentWeek(now, locale))
                add(RecapPeriods.currentMonth(now))
                add(RecapPeriods.currentSeason(now, locale))
                add(RecapPeriods.currentHalf(now))
                RecapPeriods.year(now.year, now)?.let { add(it) }
                add(allTime)
            }
            val inProgress = inProgressPeriods.mapNotNull { itemOf(it) }
                .filter { it.minutes > 0 }

            val archiveCandidates = RecapPeriods.closedCandidates(now, locale)
                .filter { it.endExclusive.isAfter(firstEventTime) }
                .sortedByDescending { it.endExclusive }
            val archiveItems = archiveCandidates
                .take(currentArchiveLimit)
                .mapNotNull { itemOf(it) }

            val allItems = (archiveItems + inProgress + listOfNotNull(today, yesterday, itemOf(allTime)))
                .associateBy { it.period.key }

            val heroPeriod = RecapPeriods.latestClosedUnopened(records, now, locale, firstEvent)
            val hero = heroPeriod?.let { allItems[it.key] ?: itemOf(it) }
            val history = allItems[allTime.key]

            val archive = archiveItems
                .sortedByDescending { it.period.endExclusive }
                .groupBy { it.period.start.year }
                .map { (year, items) -> RecapArchiveYear(year, items) }
                .sortedByDescending { it.year }

            val notificationsEligible = !firstEventTime.isAfter(now.minusDays(14)) &&
                prefs[RecapNotificationsEnabledKey] != true &&
                prefs[RecapNotificationsOfferedKey] != true

            _uiState.value = RecapHubUiState(
                isLoading = false,
                error = false,
                hasData = true,
                hero = hero,
                today = today,
                yesterday = yesterday,
                inProgress = inProgress,
                archive = archive,
                history = history,
                canLoadMore = archiveCandidates.size > currentArchiveLimit,
                notificationOptIn = notificationsEligible,
            )
        } catch (e: Exception) {
            Timber.tag("RecapHubViewModel").e(e, "Could not load recaps")
            _uiState.value = _uiState.value.copy(isLoading = false, error = true)
        }
    }

    private companion object {
        const val ARCHIVE_PAGE_SIZE = 12
    }
}

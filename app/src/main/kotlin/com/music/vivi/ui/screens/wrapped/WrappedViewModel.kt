/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.vivi.db.DatabaseDao
import com.music.vivi.db.entities.RecapRecordEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.LocalDateTime
import javax.inject.Inject

internal fun WrappedState.soundtrackFor(slide: RecapSlideType): String? {
    val main = topSongs.firstOrNull()?.id?.takeIf { it.isNotBlank() }
    val configured = trackMap[slide]?.takeIf { it.isNotBlank() }
    return if (slide == RecapSlideType.MINUTES) main ?: configured else configured ?: main
}

@HiltViewModel
class WrappedViewModel @Inject constructor(
    private val databaseDao: DatabaseDao,
    private val wrappedManager: WrappedManager,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val periodKey: String = savedStateHandle.get<String>("periodKey").orEmpty()

    val period: RecapPeriod? = RecapPeriods.fromKey(periodKey)

    val manager: WrappedManager = wrappedManager

    val state = wrappedManager.state

    private val _resumePage = MutableStateFlow<Int?>(null)
    val resumePage: StateFlow<Int?> = _resumePage.asStateFlow()

    private var pageJob: Job? = null

    init {
        val period = period
        if (period == null || (period is RecapPeriod.Year && !period.isClosed)) {
            _resumePage.value = 0
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                val savedPage = resolveResumePage(period)
                markOpened(period)
                _resumePage.value = savedPage
            }
        }
    }

    suspend fun prepareRecap() = withContext(Dispatchers.IO) {
        val currentPeriod = period ?: return@withContext
        if (currentPeriod is RecapPeriod.Year && !currentPeriod.isClosed) return@withContext
        try {
            wrappedManager.prepare(currentPeriod)
            wrappedManager.migrateLegacyCover(currentPeriod)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("WrappedViewModel").e(e, "Could not prepare ${currentPeriod.key}")
        }
    }

    private suspend fun markOpened(period: RecapPeriod) {
        val record = databaseDao.recapRecord(period.key).first()
        val now = LocalDateTime.now()
        val alreadyOpened = if (period.isClosed) {
            record?.openedAt != null
        } else {
            record?.previewOpenedAt != null
        }
        if (record != null && alreadyOpened) return

        val updated = (record ?: RecapRecordEntity(periodKey = period.key)).let {
            if (period.isClosed) it.copy(openedAt = it.openedAt ?: now) else it.copy(previewOpenedAt = it.previewOpenedAt ?: now)
        }
        databaseDao.insert(updated)
    }

    private suspend fun resolveResumePage(period: RecapPeriod): Int {
        val record = databaseDao.recapRecord(period.key).first() ?: return 0
        // Preview progress must not leak into the closed read.
        val relevantOpened = if (period.isClosed) record.openedAt else record.previewOpenedAt
        if (relevantOpened == null) return 0
        val alreadyCompleted = if (period.isClosed) record.completedAt != null else record.previewCompletedAt != null
        if (alreadyCompleted) return 0
        if (record.lastPageIndex <= 0) return 0

        val updatedAt = record.lastPageUpdatedAt ?: return 0
        val withinResumeWindow = !updatedAt.isBefore(relevantOpened) &&
            updatedAt.isAfter(LocalDateTime.now().minusHours(24))
        return if (withinResumeWindow) record.lastPageIndex else 0
    }

    fun onPageChanged(index: Int, slideCount: Int) {
        pageJob?.cancel()
        pageJob = viewModelScope.launch(Dispatchers.IO) {
            delay(300)
            saveProgress(index, completed = slideCount > 0 && index == slideCount - 1)
        }
    }

    suspend fun onClose(index: Int, slideCount: Int) {
        if (slideCount <= 0) return
        pageJob?.cancelAndJoin()
        try {
            withContext(Dispatchers.IO) {
                saveProgress(index, completed = index == slideCount - 1)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("WrappedViewModel").e(e, "Could not save recap progress on close")
        }
    }

    private suspend fun saveProgress(index: Int, completed: Boolean) {
        val period = period ?: return
        val record = databaseDao.recapRecord(period.key).first()
            ?: RecapRecordEntity(periodKey = period.key)
        val now = LocalDateTime.now()

        val closed = period.isClosed
        databaseDao.insert(
            record.copy(
                openedAt = if (closed) record.openedAt ?: now else record.openedAt,
                previewOpenedAt = if (closed) record.previewOpenedAt else record.previewOpenedAt ?: now,
                lastPageIndex = index,
                lastPageUpdatedAt = now,
                completedAt = when {
                    record.completedAt != null -> record.completedAt
                    closed && completed -> now
                    else -> null
                },
                previewCompletedAt = when {
                    record.previewCompletedAt != null -> record.previewCompletedAt
                    !closed && completed -> now
                    else -> null
                },
            ),
        )
    }

    fun createPlaylist(coverResName: String) {
        val period = period ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                wrappedManager.createOrUpdatePlaylist(period, coverResName)
            }
        }
    }
}

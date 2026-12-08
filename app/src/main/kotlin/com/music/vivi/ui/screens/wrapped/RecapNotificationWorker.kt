/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.music.vivi.constants.HideVideoSongsKey
import com.music.vivi.constants.RecapNotificationsEnabledKey
import com.music.vivi.db.entities.RecapRecordEntity
import com.music.vivi.di.WidgetEntryPoint
import com.music.vivi.utils.dataStore
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.time.LocalDateTime
import java.util.Locale

class RecapNotificationWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val settings = applicationContext.dataStore.data.first()
        if (settings[RecapNotificationsEnabledKey] != true) return Result.success()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return Result.success()
        }

        val database = EntryPointAccessors.fromApplication(
            applicationContext,
            WidgetEntryPoint::class.java,
        ).database()

        return try {
            val firstEvent = database.firstEvent().first() ?: return Result.success()
            val now = LocalDateTime.now()
            val week = RecapPeriods.lastClosedWeek(now, Locale.getDefault())
            val hideVideos = settings[HideVideoSongsKey] ?: false

            val totalPlayTime = database
                .getTotalPlayTimeInRangeFiltered(
                    week.fromMillis,
                    week.toExclusiveMillis,
                    hideVideos,
                )
                .first() ?: 0L
            val minutes = totalPlayTime / 1000 / 60
            val songs = database
                .getUniqueSongCountInRangeFiltered(
                    week.fromMillis,
                    week.toExclusiveMillis,
                    hideVideos,
                )
                .first()

            if (minutes < week.minMinutes || songs < week.minSongs) return Result.success()

            val record = database.recapRecord(week.key).first()
            if (record?.openedAt != null || record?.completedAt != null) return Result.success()

            val lastNotified = record?.notifiedAt
            if (lastNotified != null && !lastNotified.isBefore(week.start)) return Result.success()

            database.insert(
                (record ?: RecapRecordEntity(periodKey = week.key)).copy(notifiedAt = now),
            )

            RecapNotifications.show(applicationContext, week)
            Timber.tag("RecapNotificationWorker").d("Notified ${week.key} for %s", firstEvent.event.songId)
            Result.success()
        } catch (e: Exception) {
            Timber.tag("RecapNotificationWorker").e(e, "Weekly recap notification failed")
            Result.retry()
        }
    }
}

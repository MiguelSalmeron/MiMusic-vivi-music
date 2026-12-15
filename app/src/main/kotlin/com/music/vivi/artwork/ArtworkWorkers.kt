package com.music.vivi.artwork

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.vivi.constants.OfflineArtworkEnabledKey
import com.music.vivi.constants.OfflineArtworkWifiOnlyKey
import com.music.vivi.utils.ViviPrefCache
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ArtworkWorkerEntryPoint {
    fun artworkRepository(): ArtworkRepository
}

object ArtworkRepositories {
    fun get(context: Context): ArtworkRepository =
        EntryPoints.get(context.applicationContext, ArtworkWorkerEntryPoint::class.java).artworkRepository()
}

class ArtworkBackfillWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (ViviPrefCache.get(OfflineArtworkEnabledKey) == false) return Result.success()
        return runCatching {
            ArtworkRepositories.get(applicationContext).backfill()
            ArtworkWorkScheduler.enqueueDownload(applicationContext)
            Result.success()
        }.getOrElse { Result.retry() }
    }
}

class ArtworkDownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (ViviPrefCache.get(OfflineArtworkEnabledKey) == false) return Result.success()
        val completed = withTimeoutOrNull(TimeUnit.MINUTES.toMillis(8)) {
            val repository = ArtworkRepositories.get(applicationContext)
            var hasMore: Boolean
            do {
                hasMore = repository.downloadPendingBatch()
            } while (hasMore && !isStopped)
            !hasMore
        } ?: return Result.retry()
        return if (completed) Result.success() else Result.retry()
    }
}

class ArtworkRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (ViviPrefCache.get(OfflineArtworkEnabledKey) == false) return Result.success()
        return runCatching {
            val repository = ArtworkRepositories.get(applicationContext)
            repository.refreshDue()
            repository.reconcile()
            ArtworkWorkScheduler.enqueueDownload(applicationContext)
            Result.success()
        }.getOrElse { Result.retry() }
    }
}

object ArtworkWorkScheduler {
    private const val BACKFILL_WORK = "offline_artwork_backfill_v1"
    private const val DOWNLOAD_WORK = "offline_artwork_download"
    private const val REFRESH_WORK = "offline_artwork_refresh"

    fun enable(context: Context, wifiOnly: Boolean? = null) {
        // CrashActivity runs in :crash without WorkManagerInitializer — never hard-crash there.
        val manager = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        val constraints = constraints(wifiOnly)
        val backfill = OneTimeWorkRequestBuilder<ArtworkBackfillWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniqueWork(BACKFILL_WORK, ExistingWorkPolicy.KEEP, backfill)

        val refresh = PeriodicWorkRequestBuilder<ArtworkRefreshWorker>(
            24,
            TimeUnit.HOURS,
            6,
            TimeUnit.HOURS,
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
            .build()
        manager.enqueueUniquePeriodicWork(REFRESH_WORK, ExistingPeriodicWorkPolicy.UPDATE, refresh)
    }

    fun enqueueDownload(context: Context, wifiOnly: Boolean? = null) {
        val request = OneTimeWorkRequestBuilder<ArtworkDownloadWorker>()
            .setConstraints(constraints(wifiOnly))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(DOWNLOAD_WORK, ExistingWorkPolicy.KEEP, request)
    }

    fun reschedule(context: Context, wifiOnly: Boolean? = null) {
        disable(context)
        enable(context, wifiOnly)
    }

    fun disable(context: Context) {
        runCatching {
            WorkManager.getInstance(context).apply {
                cancelUniqueWork(BACKFILL_WORK)
                cancelUniqueWork(DOWNLOAD_WORK)
                cancelUniqueWork(REFRESH_WORK)
            }
        }
    }

    private fun constraints(wifiOnly: Boolean? = null): Constraints = Constraints.Builder()
        .setRequiredNetworkType(
            if (wifiOnly ?: (ViviPrefCache.get(OfflineArtworkWifiOnlyKey) != false)) {
                NetworkType.UNMETERED
            } else {
                NetworkType.CONNECTED
            },
        )
        .setRequiresBatteryNotLow(true)
        .setRequiresStorageNotLow(true)
        .build()
}

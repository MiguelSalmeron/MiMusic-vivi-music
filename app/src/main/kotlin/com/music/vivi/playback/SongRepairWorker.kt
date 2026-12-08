package com.music.vivi.playback

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.music.vivi.db.MusicDatabase
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SongRepairEntryPoint {
    fun database(): MusicDatabase
    fun downloadUtil(): DownloadUtil
}

class SongRepairWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val TAG = "song_repair"
        const val KEY_SONG_ID = "songId"
        const val KEY_MANUAL = "manual"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val songId = inputData.getString(KEY_SONG_ID) ?: return@withContext Result.failure()
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val entry = EntryPoints.get(applicationContext, SongRepairEntryPoint::class.java)
        for (formatAttempt in 0..1) {
            try {
                return@withContext when (entry.downloadUtil().repairDownload(songId, manual).status) {
                    DownloadHealthStatus.READY_OFFLINE, DownloadHealthStatus.NOT_DOWNLOADED -> Result.success()
                    DownloadHealthStatus.WAITING_FOR_WIFI -> if (manual) Result.failure() else Result.retry()
                    DownloadHealthStatus.NEEDS_REPAIR -> retryOrFail(entry, songId, manual)
                    else -> Result.failure()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is RepairFormatChangedException && formatAttempt == 0) continue
                Timber.w(e, "Repair transfer failed for %s", songId)
                return@withContext retryOrFail(entry, songId, manual)
            }
        }
        Result.failure()
    }

    private fun retryOrFail(entry: SongRepairEntryPoint, songId: String, manual: Boolean): Result {
        val record = entry.database().getDownloadHealthSync(songId)
        return if (!manual && record?.reason != DownloadHealthReason.STORAGE_LOW.name &&
            (record?.attemptCount ?: 0) < 2) Result.retry() else Result.failure()
    }
}

object SongRepairScheduler {
    fun scheduleAutoRepair(context: Context, songId: String) = schedule(context, songId, false)
    fun scheduleManualRepair(context: Context, songId: String) = schedule(context, songId, true)

    private fun schedule(context: Context, songId: String, manual: Boolean) {
        val request = OneTimeWorkRequestBuilder<SongRepairWorker>()
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (manual) NetworkType.CONNECTED else NetworkType.UNMETERED)
                .setRequiresStorageNotLow(true).build())
            .setInputData(workDataOf(SongRepairWorker.KEY_SONG_ID to songId, SongRepairWorker.KEY_MANUAL to manual))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(SongRepairWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "repair_$songId", if (manual) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request,
        )
    }

    fun cancelRepair(context: Context, songId: String) {
        WorkManager.getInstance(context).cancelUniqueWork("repair_$songId")
    }

    fun cancelAllRepairs(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(SongRepairWorker.TAG)
    }
}

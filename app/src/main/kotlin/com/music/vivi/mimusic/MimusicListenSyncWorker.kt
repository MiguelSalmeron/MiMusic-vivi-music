package com.music.vivi.mimusic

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
import androidx.work.workDataOf
import com.music.vivi.db.MusicDatabase
import com.music.vivi.db.entities.Event
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

internal object ListenDelivery {
    fun owns(account: String?, uid: String) = uid.isNotBlank() && account == uid

    suspend fun apply(
        receipt: MimusicCloud.IngestReceipt,
        record: (String, String?) -> Unit,
    ): Boolean {
        var retry = false
        for (result in receipt.results) {
            when (result.status) {
                "inserted", "duplicate" -> record(result.id, null)
                "rejected" -> if (result.retryable || result.reason == "40001") retry = true
                    else record(result.id, requireNotNull(result.reason))
                else -> error("Invalid receipt")
            }
        }
        return retry
    }

    fun upload(db: MusicDatabase, event: Event): MimusicCloud.ListenUpload {
        val meta = db.listenMetadata(event.songId, event.playlistKey)
        val (type, id) = MimusicSync.playlistContext(event.playlistKey)
        return MimusicCloud.ListenUpload(
            MimusicCloud.ListenEventDraft(
                id = event.eventUuid, videoId = event.songId, title = meta?.title.orEmpty(),
                artist = meta?.artist.orEmpty(), playedMs = Math.toIntExact(event.playTime),
                listenedAtMs = event.listenedAtUtcMs, contextType = type, contextId = id,
                deviceLabel = event.originDeviceLabel, deviceId = event.originDeviceId,
                artistId = meta?.artistId, albumId = meta?.albumId, albumTitle = meta?.albumName,
                thumbnailUrl = meta?.thumbnailUrl, contextName = meta?.contextName,
                isVideo = meta?.isVideo == true,
            ), event.isLegacy,
        )
    }
}

class MimusicListenSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (inputData.getBoolean("sweep", false)) {
            enqueue(applicationContext)
            return@withContext Result.success()
        }
        val uid = inputData.getString("uid") ?: return@withContext Result.failure()
        val cloud = MimusicSync.cloud(applicationContext)
        exclusive.withLock {
            if (!ListenDelivery.owns(cloud.accountId(), uid) || restoring) return@withLock Result.success()
            val db = MimusicListenBackfill.database(applicationContext)
            MimusicListenBackfill.startRun()
            var message: String? = null
            try {
                var retry = false
                try {
                    cloud.prepareLegacy()
                    cloud.legacy.drain(uid, db::isLocalListenSong) { cloud.ingestListenEventsV2(uid, it) }
                    cloud.flush()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    retry = true
                    message = "Cola anterior pendiente. Se reintentará."
                }
                while (ListenDelivery.owns(cloud.accountId(), uid) && !restoring) {
                    currentCoroutineContext().ensureActive()
                    val rows = db.pendingListenEvents(uid, 500)
                    if (rows.isEmpty()) break
                    val batch = rows.map { ListenDelivery.upload(db, it) }
                    val receipt = cloud.ingestListenEventsV2(uid, batch)
                    var deferred = false
                    db.withTransaction {
                        check(cloud.accountId() == uid && !restoring)
                        deferred = ListenDelivery.apply(receipt) { uuid, reason ->
                            recordReceipt(uid, uuid, reason)
                        }
                        check(cloud.accountId() == uid)
                    }
                    MimusicListenBackfill.report(receipt)
                    MimusicSync.invalidateRecapCaches()
                    if (deferred) {
                        retry = true
                        message = "Confirmaciones pendientes. Se reintentará."
                        break
                    }
                }
                if (retry) Result.retry() else Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("MIMUSIC").w("Listen sync deferred: %s", e.javaClass.simpleName)
                message = "Sin confirmación. Reintento automático."
                Result.retry()
            } finally {
                if (cloud.accountId() == uid) MimusicListenBackfill.finish(message)
            }
        }
    }

    companion object {
        private val exclusive = Mutex()
        @Volatile var restoring = false
        private const val TAG = "mimusic-listens"
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun initialize(context: Context) {
            runCatching { MimusicSync.cloud(context).prepareLegacy() }.onFailure { Timber.e(it, "Legacy queue unavailable") }
            val sweep = PeriodicWorkRequestBuilder<MimusicListenSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(network).setInputData(workDataOf("sweep" to true)).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("$TAG-sweep", ExistingPeriodicWorkPolicy.KEEP, sweep)
            enqueue(context)
        }

        fun enqueue(context: Context) {
            if (restoring) return
            val uid = MimusicSync.cloud(context).accountId() ?: return
            val work = OneTimeWorkRequestBuilder<MimusicListenSyncWorker>()
                .setInputData(workDataOf("uid" to uid)).setConstraints(network)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG).build()
            WorkManager.getInstance(context).enqueueUniqueWork("$TAG-$uid", ExistingWorkPolicy.KEEP, work)
        }

        fun cancel(context: Context, uid: String) {
            WorkManager.getInstance(context).cancelUniqueWork("$TAG-$uid")
        }

        suspend fun suspendForRestore(context: Context) {
            restoring = true
            WorkManager.getInstance(context).cancelAllWorkByTag(TAG).result.get()
            exclusive.withLock { }
        }
    }
}

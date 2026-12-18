package com.music.vivi.mimusic

import android.content.Context
import com.music.vivi.db.MusicDatabase
import com.music.vivi.di.WidgetEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

object MimusicListenBackfill {
    data class Progress(
        val running: Boolean = false,
        val processed: Int = 0,
        val inserted: Int = 0,
        val duplicates: Int = 0,
        val rejected: Int = 0,
        val message: String? = null,
        val smoke: String? = null,
    )

    private val state = MutableStateFlow(Progress())
    val progress = state.asStateFlow()

    fun database(context: Context) =
        EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java).database()

    fun resetOnSignOut() { state.value = Progress() }
    fun startRun() { state.value = Progress(running = true, smoke = state.value.smoke) }
    fun finish(message: String?) { state.update { it.copy(running = false, message = message) } }
    fun report(receipt: MimusicCloud.IngestReceipt) {
        state.update {
            it.copy(
                processed = it.processed + receipt.received,
                inserted = it.inserted + receipt.inserted,
                duplicates = it.duplicates + receipt.duplicates,
                rejected = it.rejected + receipt.rejected,
            )
        }
    }

    suspend fun authorize(context: Context, uid: String, single: Boolean) = withContext(Dispatchers.IO) {
        val cloud = MimusicSync.cloud(context)
        database(context).withTransaction {
            check(cloud.accountId() == uid)
            val candidate = if (single) checkNotNull(smokeCandidate()) else null
            check(claimListens(uid, candidate?.eventUuid) > 0)
            check(cloud.accountId() == uid)
            if (candidate != null) {
                state.update { it.copy(smoke = "Prueba · ${candidate.eventUuid}\n${candidate.songId} · ${candidate.playTime} ms\nUTC ${java.time.Instant.ofEpochMilli(candidate.listenedAtUtcMs)}") }
            }
        }
        MimusicListenSyncWorker.enqueue(context)
    }
}

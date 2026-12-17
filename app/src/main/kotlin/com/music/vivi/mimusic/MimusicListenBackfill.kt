package com.music.vivi.mimusic

import android.content.Context
import com.music.vivi.constants.CloudRecapsKey
import com.music.vivi.constants.MimusicBackfillLastEventIdKey
import com.music.vivi.constants.MimusicBackfillUserIdKey
import com.music.vivi.di.WidgetEntryPoint
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
import com.music.vivi.utils.isTv
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import timber.log.Timber
import kotlin.math.min

/**
 * Manual backfill of Room `event` → Supabase `ingest_listen_events`.
 * Does not auto-start; only [start] from settings when cloudRecaps is on.
 */
object MimusicListenBackfill {
    private const val TAG = "MIMUSIC"
    private const val BATCH = 500

    data class Progress(
        val running: Boolean = false,
        val lastEventId: Long = 0L,
        val uploadedInRun: Int = 0,
        val message: String? = null,
        val done: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    fun start(context: Context) {
        val app = context.applicationContext
        if (!app.dataStore.get(CloudRecapsKey, false)) {
            _progress.value = Progress(message = "cloudRecaps is off")
            return
        }
        val cloud = MimusicSync.cloud(app)
        if (!cloud.signedIn()) {
            _progress.value = Progress(message = "not signed in")
            return
        }
        if (job?.isActive == true) return
        job = scope.launch { runBackfill(app, cloud) }
    }

    fun stop() {
        job?.cancel()
        job = null
        val prev = _progress.value
        _progress.value = prev.copy(running = false, message = "stopped")
        if (prev.uploadedInRun > 0) {
            MimusicSync.invalidateRecapCaches()
        }
    }

    fun resetOnSignOut() {
        job?.cancel()
        job = null
        _progress.value = Progress()
    }

    private suspend fun runBackfill(context: Context, cloud: MimusicCloud) {
        val tok = cloud.tokens()
        val userId = tok?.userId ?: tok?.accessToken?.let { MimusicCloud.jwtSub(it) }.orEmpty()
        val storedUser = context.dataStore.get(MimusicBackfillUserIdKey, "")
        var afterId = context.dataStore.get(MimusicBackfillLastEventIdKey, 0L)
        if (userId.isNotEmpty() && storedUser.isNotEmpty() && storedUser != userId) {
            Timber.tag(TAG).i("backfill user changed; resetting cursor")
            afterId = 0L
            persist(context, 0L, userId)
        } else if (userId.isNotEmpty() && storedUser.isEmpty()) {
            persist(context, afterId, userId)
        }

        val db = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java).database()
        val deviceLabel = if (context.isTv()) "tv" else "phone"
        val deviceId = cloud.deviceId()
        var uploaded = 0
        var backoffMs = 2_000L
        _progress.value = Progress(running = true, lastEventId = afterId, uploadedInRun = 0)

        while (coroutineContext.isActive) {
            val batch = db.eventsAfterId(afterId, BATCH)
            if (batch.isEmpty()) {
                _progress.value = Progress(
                    running = false,
                    lastEventId = afterId,
                    uploadedInRun = uploaded,
                    done = true,
                    message = "done",
                )
                MimusicSync.invalidateRecapCaches()
                Timber.tag(TAG).i("backfill complete lastId=%d uploaded=%d", afterId, uploaded)
                return
            }

            val payload = buildJsonArray {
                for (ev in batch) {
                    val song = db.song(ev.songId).first()?.song
                    val artistId = db.songArtistMap(ev.songId).minByOrNull { it.position }?.artistId
                    val artistName = artistId?.let { id -> db.artist(id).first()?.artist?.name }.orEmpty()
                    val origin = ev.playlistKey?.let { db.playlistOrigin(it).first() }
                    val (ctxType, ctxId) = when {
                        ev.playlistKey == null -> null to null
                        ev.playlistKey.startsWith("remote:") || ev.playlistKey.startsWith("local:") ->
                            "playlist" to ev.playlistKey.substringAfter(':')
                        else -> null to null
                    }
                    val listenedAt = MimusicTime.roomWallClockToUtcIso(ev.timestamp)
                    add(
                        buildJsonObject {
                            put("video_id", ev.songId)
                            put("title", song?.title.orEmpty())
                            put("artist", artistName)
                            put("played_ms", ev.playTime.toInt().coerceAtLeast(0))
                            put("listened_at", listenedAt)
                            put("context_type", ctxType?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("context_id", ctxId?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("context_name", origin?.name?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("device_label", deviceLabel)
                            put("device_id", deviceId)
                            put("artist_id", artistId?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("album_id", song?.albumId?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("album_title", song?.albumName?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("thumbnail_url", song?.thumbnailUrl?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("is_video", song?.isVideo == true)
                        },
                    )
                }
            }

            val ok = runCatching {
                val n = cloud.ingestListenEvents(payload)
                Timber.tag(TAG).i(
                    "backfill batch after=%d size=%d inserted=%d",
                    afterId,
                    batch.size,
                    n,
                )
                afterId = batch.last().id
                uploaded += batch.size
                persist(context, afterId, userId)
                backoffMs = 2_000L
                _progress.value = Progress(
                    running = true,
                    lastEventId = afterId,
                    uploadedInRun = uploaded,
                )
            }
            if (ok.isFailure) {
                val err = ok.exceptionOrNull()
                Timber.tag(TAG).w(err, "backfill batch failed; backoff=%dms", backoffMs)
                if (err is MimusicCloud.PermanentListenInsertException) {
                    _progress.value = Progress(
                        running = false,
                        lastEventId = afterId,
                        uploadedInRun = uploaded,
                        message = err.message,
                    )
                    return
                }
                _progress.value = Progress(
                    running = true,
                    lastEventId = afterId,
                    uploadedInRun = uploaded,
                    message = err?.message,
                )
                delay(backoffMs)
                backoffMs = min(backoffMs * 2, 60_000L)
            }
        }
    }

    private suspend fun persist(context: Context, lastId: Long, userId: String) {
        context.dataStore.edit { prefs ->
            prefs[MimusicBackfillLastEventIdKey] = lastId
            if (userId.isNotEmpty()) prefs[MimusicBackfillUserIdKey] = userId
        }
    }
}

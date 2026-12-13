package com.music.vivi.mimusic

import android.content.Context
import com.music.vivi.utils.isTv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds

/** Process-wide MIMUSIC cloud sync (Fase 1). */
object MimusicSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cloudRef = AtomicReference<MimusicCloud?>(null)
    private val lastSessionPushMs = AtomicLong(0)
    private var tickerJob: Job? = null
    @Volatile var lastRemoteSession: MimusicCloud.LastSession? = null
        private set

    fun cloud(context: Context): MimusicCloud {
        cloudRef.get()?.let { return it }
        val created = MimusicCloud(context.applicationContext)
        return if (cloudRef.compareAndSet(null, created)) created else cloudRef.get()!!
    }

    fun onListenCounted(
        context: Context,
        videoId: String,
        title: String,
        artist: String,
        playedMs: Long,
        playlistKey: String?,
    ) {
        val c = cloud(context)
        if (!c.signedIn()) return
        val device = if (context.isTv()) "tv" else "phone"
        val now = System.currentTimeMillis()
        val (ctxType, ctxId) = playlistContext(playlistKey)
        scope.launch {
            c.enqueueOrSendEvent(
                MimusicCloud.ListenEventDraft(
                    id = MimusicCloud.newEventId(),
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    playedMs = playedMs.toInt().coerceAtLeast(0),
                    listenedAtMs = now,
                    contextType = ctxType,
                    contextId = ctxId,
                    deviceLabel = device,
                ),
            )
        }
    }

    fun onSessionProgress(
        context: Context,
        videoId: String,
        title: String,
        artist: String,
        positionMs: Long,
        durationMs: Long?,
        playlistKey: String?,
        force: Boolean = false,
    ) {
        val c = cloud(context)
        if (!c.signedIn()) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSessionPushMs.get() < 18_000L) return
        lastSessionPushMs.set(now)
        val device = if (context.isTv()) "tv" else "phone"
        val (ctxType, ctxId) = playlistContext(playlistKey)
        scope.launch {
            c.pushSession(
                MimusicCloud.PendingSession(
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    positionMs = positionMs.toInt().coerceAtLeast(0),
                    durationMs = durationMs?.toInt()?.takeIf { it > 0 },
                    contextType = ctxType,
                    contextId = ctxId,
                    deviceLabel = device,
                    clientUpdatedAtMs = now,
                ),
            )
        }
    }

    /** Call from MusicService: push session ~every 20s while playing. Snapshot runs on Main (ExoPlayer). */
    fun startSessionTicker(
        context: Context,
        snapshot: () -> SessionSnapshot?,
    ) {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(20.seconds)
                val snap = withContext(Dispatchers.Main) { snapshot() } ?: continue
                if (!snap.isPlaying) continue
                onSessionProgress(
                    context = context,
                    videoId = snap.videoId,
                    title = snap.title,
                    artist = snap.artist,
                    positionMs = snap.positionMs,
                    durationMs = snap.durationMs,
                    playlistKey = snap.playlistKey,
                    force = true,
                )
            }
        }
    }

    fun flush(context: Context) {
        scope.launch {
            val c = cloud(context)
            c.flush()
            lastRemoteSession = c.fetchLastSession()
        }
    }

    fun pullResume(context: Context) {
        scope.launch {
            lastRemoteSession = cloud(context).fetchLastSession()
        }
    }

    data class SessionSnapshot(
        val videoId: String,
        val title: String,
        val artist: String,
        val positionMs: Long,
        val durationMs: Long?,
        val playlistKey: String?,
        val isPlaying: Boolean,
    )

    private fun playlistContext(playlistKey: String?): Pair<String?, String?> {
        val ctxType = when {
            playlistKey == null -> null
            playlistKey.startsWith("remote:") -> "playlist"
            playlistKey.startsWith("local:") -> "playlist"
            else -> null
        }
        val ctxId = playlistKey?.substringAfter(':', missingDelimiterValue = playlistKey)
        return ctxType to ctxId
    }
}

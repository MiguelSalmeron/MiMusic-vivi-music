package com.music.vivi.mimusic

import android.content.Context
import com.music.vivi.di.WidgetEntryPoint
import com.music.vivi.utils.isTv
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
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds

/** Process-wide MIMUSIC cloud sync (Fase 1 + recaps upload). */
object MimusicSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cloudRef = AtomicReference<MimusicCloud?>(null)
    private val lastSessionPushMs = AtomicLong(0)
    private var tickerJob: Job? = null
    private val _lastRemoteSession = MutableStateFlow<MimusicCloud.LastSession?>(null)
    val lastRemoteSessionFlow: StateFlow<MimusicCloud.LastSession?> = _lastRemoteSession.asStateFlow()
    val lastRemoteSession: MimusicCloud.LastSession?
        get() = _lastRemoteSession.value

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
        listenedAtMs: Long = System.currentTimeMillis(),
    ) {
        val c = cloud(context)
        if (!c.signedIn()) {
            timber.log.Timber.tag("MIMUSIC").d("onListenCounted skipped: not signed in")
            return
        }
        val device = if (context.isTv()) "tv" else "phone"
        val (ctxType, ctxId) = playlistContext(playlistKey)
        timber.log.Timber.tag("MIMUSIC").d("onListenCounted video=%s playedMs=%d", videoId, playedMs)
        scope.launch {
            val meta = resolveListenMeta(context, videoId, playlistKey)
            c.enqueueOrSendEvent(
                MimusicCloud.ListenEventDraft(
                    id = MimusicCloud.newEventId(),
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    playedMs = playedMs.toInt().coerceAtLeast(0),
                    listenedAtMs = listenedAtMs,
                    contextType = ctxType,
                    contextId = ctxId,
                    deviceLabel = device,
                    deviceId = c.deviceId(),
                    artistId = meta.artistId,
                    albumId = meta.albumId,
                    albumTitle = meta.albumTitle,
                    thumbnailUrl = meta.thumbnailUrl,
                    contextName = meta.contextName,
                    isVideo = meta.isVideo,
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
        if (!c.signedIn()) {
            timber.log.Timber.tag("MIMUSIC").d("onSessionProgress skipped: not signed in")
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastSessionPushMs.get() < 18_000L) return
        lastSessionPushMs.set(now)
        val device = if (context.isTv()) "tv" else "phone"
        val (ctxType, ctxId) = playlistContext(playlistKey)
        timber.log.Timber.tag("MIMUSIC").d(
            "onSessionProgress video=%s pos=%d force=%s",
            videoId,
            positionMs,
            force,
        )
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

    /** Call from MusicService: last_session ~20s + device_presence ~15s while playing. */
    fun startSessionTicker(
        context: Context,
        snapshot: () -> SessionSnapshot?,
    ) {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(15.seconds)
                val snap = withContext(Dispatchers.Main) { snapshot() } ?: continue
                MimusicPresence.push(
                    context = context,
                    videoId = snap.videoId,
                    title = snap.title,
                    artist = snap.artist,
                    positionMs = snap.positionMs,
                    durationMs = snap.durationMs,
                    isPlaying = snap.isPlaying,
                    playlistKey = snap.playlistKey,
                    force = true,
                )
                if (snap.isPlaying) {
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
        MimusicPresence.pullAndStart(context)
    }

    fun flush(context: Context) {
        scope.launch {
            val c = cloud(context)
            c.flush()
            MimusicPresence.pullAndStart(context)
        }
    }

    fun pullResume(context: Context) {
        MimusicPresence.pullAndStart(context)
    }

    fun clearResumePrompt() {
        _lastRemoteSession.value = null
        MimusicPresence.dismiss()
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

    data class ListenMeta(
        val artistId: String? = null,
        val albumId: String? = null,
        val albumTitle: String? = null,
        val thumbnailUrl: String? = null,
        val contextName: String? = null,
        val isVideo: Boolean = false,
    )

    internal suspend fun resolveListenMeta(
        context: Context,
        videoId: String,
        playlistKey: String?,
    ): ListenMeta = runCatching {
        val db = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java,
        ).database()
        val song = db.song(videoId).first()?.song
        val artistId = db.songArtistMap(videoId).minByOrNull { it.position }?.artistId
        val contextName = playlistKey?.let { key ->
            db.playlistOrigin(key).first()?.name
        }
        ListenMeta(
            artistId = artistId,
            albumId = song?.albumId,
            albumTitle = song?.albumName,
            thumbnailUrl = song?.thumbnailUrl,
            contextName = contextName,
            isVideo = song?.isVideo == true,
        )
    }.getOrElse {
        timber.log.Timber.tag("MIMUSIC").w(it, "resolveListenMeta failed video=%s", videoId)
        ListenMeta()
    }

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

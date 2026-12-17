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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds

/** Process-wide MIMUSIC cloud sync (Fase 1 + recaps upload). */
object MimusicSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cloudRef = AtomicReference<MimusicCloud?>(null)
    private val lastSessionPushMs = AtomicLong(0)
    private val tickerLock = Any()
    private var tickerJob: Job? = null
    private var tickerState: SessionTickerState? = null
    private var tickerProvider: (() -> SessionSnapshot?)? = null
    private val _lastRemoteSession = MutableStateFlow<MimusicCloud.LastSession?>(null)
    val lastRemoteSessionFlow: StateFlow<MimusicCloud.LastSession?> = _lastRemoteSession.asStateFlow()
    val lastRemoteSession: MimusicCloud.LastSession?
        get() = _lastRemoteSession.value

    private val _recapCacheVersion = MutableStateFlow(0L)
    val recapCacheVersion: StateFlow<Long> = _recapCacheVersion.asStateFlow()
    private val recapInvalidationListeners = CopyOnWriteArrayList<() -> Unit>()

    fun addRecapInvalidationListener(listener: () -> Unit) {
        recapInvalidationListeners.addIfAbsent(listener)
    }

    fun invalidateRecapCaches() {
        for (listener in recapInvalidationListeners) {
            runCatching { listener() }
        }
        _recapCacheVersion.value += 1L
    }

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

    /**
     * Call from MusicService: sends last_session + device_presence heartbeats every 15s ONLY
     * while playing (at most one transition update if paused without a prior callback, then silent).
     */
    fun startSessionTicker(
        context: Context,
        snapshot: () -> SessionSnapshot?,
    ) {
        val app = context.applicationContext
        synchronized(tickerLock) {
            tickerProvider = snapshot
            tickerJob?.cancel()
            val state = SessionTickerState()
            tickerState = state
            tickerJob = if (cloud(app).signedIn()) {
                launchSessionTickerLoop(
                    scope = scope,
                    intervalMs = 15.seconds.inWholeMilliseconds,
                    state = state,
                    readSnapshot = { withContext(Dispatchers.Main) { snapshot() } },
                    onPushPresence = { snap ->
                        MimusicPresence.push(
                            context = app,
                            videoId = snap.videoId,
                            title = snap.title,
                            artist = snap.artist,
                            positionMs = snap.positionMs,
                            durationMs = snap.durationMs,
                            isPlaying = snap.isPlaying,
                            playlistKey = snap.playlistKey,
                            force = true,
                        )
                    },
                    onPushSession = { snap ->
                        onSessionProgress(
                            context = app,
                            videoId = snap.videoId,
                            title = snap.title,
                            artist = snap.artist,
                            positionMs = snap.positionMs,
                            durationMs = snap.durationMs,
                            playlistKey = snap.playlistKey,
                            force = true,
                        )
                    },
                )
            } else {
                null
            }
        }
        MimusicPresence.pullAndStart(app)
    }

    /** Call when playback explicitly transitions to paused and a paused push was already sent. */
    fun notifyPlaybackPaused() {
        synchronized(tickerLock) {
            tickerState?.markPaused()
        }
    }

    /**
     * Stops the presence/session ticker. Pass [clearProvider] = true from `MusicService.onDestroy()`
     * so no service reference is retained by this singleton.
     */
    fun stopSessionTicker(clearProvider: Boolean = true) {
        synchronized(tickerLock) {
            tickerJob?.cancel()
            tickerJob = null
            tickerState = null
            if (clearProvider) {
                tickerProvider = null
            }
        }
    }

    internal fun launchSessionTickerLoop(
        scope: CoroutineScope,
        intervalMs: Long,
        readSnapshot: suspend () -> SessionSnapshot?,
        onPushPresence: (SessionSnapshot) -> Unit,
        onPushSession: (SessionSnapshot) -> Unit,
        state: SessionTickerState = SessionTickerState(),
    ): Job = scope.launch {
        while (isActive) {
            delay(intervalMs)
            val snap = readSnapshot()
            when (state.onTick(snap)) {
                SessionTickerState.Action.PUSH_PLAYING -> {
                    val active = snap ?: continue
                    onPushPresence(active)
                    onPushSession(active)
                }
                SessionTickerState.Action.PUSH_PAUSED_ONCE -> {
                    val paused = snap ?: continue
                    onPushPresence(paused)
                }
                SessionTickerState.Action.SKIP -> Unit
            }
        }
    }

    internal class SessionTickerState {
        @Volatile
        private var lastWasPlaying: Boolean = false

        enum class Action {
            PUSH_PLAYING,
            PUSH_PAUSED_ONCE,
            SKIP,
        }

        fun markPaused() {
            lastWasPlaying = false
        }

        fun onTick(snapshot: SessionSnapshot?): Action {
            if (snapshot == null) {
                lastWasPlaying = false
                return Action.SKIP
            }
            return if (snapshot.isPlaying) {
                lastWasPlaying = true
                Action.PUSH_PLAYING
            } else if (lastWasPlaying) {
                lastWasPlaying = false
                Action.PUSH_PAUSED_ONCE
            } else {
                Action.SKIP
            }
        }
    }

    /** Full local cleanup on MIMUSIC sign-out (tokens, outbox, Realtime, ticker, backfill, caches). */
    fun signOut(context: Context) {
        val app = context.applicationContext
        MimusicListenBackfill.resetOnSignOut()
        stopSessionTicker(clearProvider = false)
        MimusicPresence.reset()
        _lastRemoteSession.value = null
        lastSessionPushMs.set(0)
        cloud(app).signOut()
        invalidateRecapCaches()
    }

    /** Called after a successful MIMUSIC sign-in to refresh caches, Realtime and ticker. */
    fun onSignedIn(context: Context) {
        val app = context.applicationContext
        invalidateRecapCaches()
        val provider = synchronized(tickerLock) { tickerProvider }
        if (provider != null) {
            startSessionTicker(app, provider)
        } else {
            pullResume(app)
        }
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

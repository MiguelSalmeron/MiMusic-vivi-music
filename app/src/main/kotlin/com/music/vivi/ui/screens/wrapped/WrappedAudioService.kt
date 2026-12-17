/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.datastore.preferences.core.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.music.vivi.R
import com.music.vivi.constants.AudioQuality
import com.music.vivi.constants.AudioQualityKey
import com.music.vivi.constants.RecapAudioMutedKey
import com.music.vivi.utils.YTPlayerUtils
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class WrappedAudioService(private val context: Context) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val _isMuted = MutableStateFlow(context.dataStore.get(RecapAudioMutedKey, false))
    val isMuted = _isMuted.asStateFlow()

    private var player: ExoPlayer? = null
    private var playbackJob: Job? = null
    private var startupTimeout: Job? = null
    private var pendingSongId: String? = null
    private var hasPendingTrack = false
    private var isPaused = true

    fun toggleMute() {
        val muted = !_isMuted.value
        _isMuted.value = muted
        Timber.tag(TAG).d("Recap audio mute toggled: muted=%s", muted)
        updatePlayback()
        scope.launch {
            context.dataStore.edit { it[RecapAudioMutedKey] = muted }
        }
    }

    fun playTrack(songId: String?) {
        val normalized = songId?.takeIf { it.isNotBlank() }
        if (hasPendingTrack && pendingSongId == normalized) return
        Timber.tag(TAG).d("playTrack requested: songId=%s (paused=%s, muted=%s)", normalized ?: "<theme>", isPaused, _isMuted.value)
        pendingSongId = normalized
        hasPendingTrack = true
        playbackJob?.cancel()
        playbackJob = null
        startupTimeout?.cancel()
        startupTimeout = null
        player?.stop()
        player?.clearMediaItems()
        updatePlayback()
    }

    @OptIn(UnstableApi::class)
    private fun updatePlayback() {
        if (_isMuted.value || isPaused || !hasPendingTrack) {
            startupTimeout?.cancel()
            startupTimeout = null
            player?.pause()
            return
        }
        val current = player ?: createPlayer().also { player = it }
        current.volume = 1f
        if (current.currentMediaItem != null) {
            if (current.playerError == null &&
                current.playbackState != Player.STATE_IDLE &&
                current.playbackState != Player.STATE_ENDED
            ) {
                Timber.tag(TAG).d(
                    "Resuming recap mediaId=%s state=%d",
                    current.currentMediaItem?.mediaId,
                    current.playbackState,
                )
                current.playWhenReady = true
                current.play()
                return
            }
            if (current.playerError == null) {
                Timber.tag(TAG).d("Re-preparing recap mediaId=%s", current.currentMediaItem?.mediaId)
                prepare(current)
                return
            }
            current.stop()
            current.clearMediaItems()
        }
        if (playbackJob?.isActive == true) {
            val activeSongId = pendingSongId
            if (startupTimeout?.isActive != true && activeSongId != null) {
                scheduleStartupTimeout(current, activeSongId)
            }
            return
        }
        val songId = pendingSongId
        if (songId == null) {
            Timber.tag(TAG).d("No recap songId provided; playing local wrapped_theme")
            playTheme(current)
            return
        }
        scheduleStartupTimeout(current, songId)
        Timber.tag(TAG).d("Resolving recap stream for videoId=%s", songId)
        playbackJob = scope.launch {
            try {
                val quality = runCatching {
                    AudioQuality.valueOf(context.dataStore.get(AudioQualityKey, AudioQuality.AUTO.name))
                }.getOrDefault(AudioQuality.AUTO)
                val data = withContext(Dispatchers.IO) {
                    YTPlayerUtils.playerResponseForPlayback(
                        videoId = songId,
                        audioQuality = quality,
                        connectivityManager = connectivityManager,
                        context = context,
                    ).getOrThrow()
                }
                if (pendingSongId != songId) return@launch
                Timber.tag(TAG).d(
                    "Starting recap stream playback for videoId=%s client=%s mime=%s",
                    songId,
                    data.streamClient,
                    data.format.mimeType,
                )
                val http = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(HTTP_TIMEOUT_MS)
                    .setReadTimeoutMs(HTTP_TIMEOUT_MS)
                    .setDefaultRequestProperties(data.streamHeaders)
                val dataSourceFactory = DefaultDataSource.Factory(context, http)
                val item = MediaItem.Builder().setMediaId(songId).setUri(data.streamUrl).build()
                current.setMediaSource(ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(item))
                prepare(current)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(
                    "Recap stream unavailable for videoId=%s (%s); falling back to local wrapped_theme",
                    songId,
                    e.javaClass.simpleName,
                )
                if (pendingSongId == songId && !isPaused && !_isMuted.value) {
                    playTheme(current)
                }
            } finally {
                playbackJob = null
            }
        }
    }

    private fun scheduleStartupTimeout(current: ExoPlayer, songId: String) {
        startupTimeout?.cancel()
        startupTimeout = scope.launch {
            delay(STARTUP_TIMEOUT_MS)
            if (isPaused || _isMuted.value || pendingSongId != songId) return@launch
            Timber.tag(TAG).w(
                "Recap stream startup timed out after %d ms for videoId=%s; falling back to local wrapped_theme",
                STARTUP_TIMEOUT_MS,
                songId,
            )
            playbackJob?.cancel()
            playbackJob = null
            playTheme(current)
        }
    }

    private fun createPlayer(): ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(buildAudioAttributes(), /* handleAudioFocus = */ true)
        .build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 1f
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    Timber.tag(TAG).d(
                        "ExoPlayer state=%d isPlaying=%s mediaId=%s",
                        playbackState,
                        isPlaying,
                        currentMediaItem?.mediaId,
                    )
                    if (playbackState == Player.STATE_READY) {
                        startupTimeout?.cancel()
                        startupTimeout = null
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    startupTimeout?.cancel()
                    startupTimeout = null
                    val failedId = currentMediaItem?.mediaId
                    Timber.tag(TAG).w(
                        "Recap ExoPlayer error (%s) on mediaId=%s",
                        error.errorCodeName,
                        failedId,
                    )
                    if (failedId == null || failedId == THEME_MEDIA_ID) return
                    scope.launch(Dispatchers.Main) {
                        if (failedId == pendingSongId && currentMediaItem?.mediaId == failedId) {
                            Timber.tag(TAG).w("Falling back to local wrapped_theme after ExoPlayer error on %s", failedId)
                            playTheme(this@apply)
                        }
                    }
                }
            })
        }

    @OptIn(UnstableApi::class)
    private fun playTheme(current: ExoPlayer) {
        startupTimeout?.cancel()
        startupTimeout = null
        val themeUri = RawResourceDataSource.buildRawResourceUri(R.raw.wrapped_theme)
        Timber.tag(TAG).d("Playing local recap fallback theme (resId=%d)", R.raw.wrapped_theme)
        val item = MediaItem.Builder()
            .setMediaId(THEME_MEDIA_ID)
            .setUri(themeUri)
            .build()
        val source = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(item)
        current.setMediaSource(source)
        prepare(current)
    }

    private fun prepare(current: ExoPlayer) {
        current.volume = 1f
        current.prepare()
        val shouldPlay = !isPaused && !_isMuted.value
        current.playWhenReady = shouldPlay
        if (shouldPlay) current.play()
    }

    fun pause() {
        if (isPaused) return
        Timber.tag(TAG).d("Recap audio paused")
        isPaused = true
        updatePlayback()
    }

    fun resume() {
        val wasPaused = isPaused
        isPaused = false
        if (wasPaused) {
            Timber.tag(TAG).d("Recap audio resumed (hasPendingTrack=%s, muted=%s)", hasPendingTrack, _isMuted.value)
        }
        updatePlayback()
    }

    fun release() {
        Timber.tag(TAG).d("Releasing recap audio service")
        startupTimeout?.cancel()
        startupTimeout = null
        playbackJob?.cancel()
        playbackJob = null
        scope.cancel()
        player?.release()
        player = null
    }

    companion object {
        private const val TAG = "WrappedAudioService"
        private const val THEME_MEDIA_ID = "__wrapped_theme__"
        internal const val STARTUP_TIMEOUT_MS = 7_500L
        private const val HTTP_TIMEOUT_MS = 8_000

        internal fun buildAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
    }
}

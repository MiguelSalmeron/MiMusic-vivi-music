/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import android.net.ConnectivityManager
import androidx.datastore.preferences.core.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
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
        updatePlayback()
        scope.launch {
            context.dataStore.edit { it[RecapAudioMutedKey] = muted }
        }
    }

    fun playTrack(songId: String?) {
        if (hasPendingTrack && pendingSongId == songId) return
        pendingSongId = songId
        hasPendingTrack = true
        playbackJob?.cancel()
        playbackJob = null
        startupTimeout?.cancel()
        player?.stop()
        player?.clearMediaItems()
        updatePlayback()
    }

    private fun updatePlayback() {
        if (_isMuted.value || isPaused || !hasPendingTrack) {
            player?.pause()
            return
        }
        val current = player ?: createPlayer().also { player = it }
        if (current.currentMediaItem != null) {
            current.play()
            return
        }
        if (playbackJob?.isActive == true) return
        val songId = pendingSongId ?: return playTheme(current)
        startupTimeout = scope.launch {
            delay(4_500L)
            playbackJob?.cancel()
            playTheme(current)
        }
        playbackJob = scope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    YTPlayerUtils.playerResponseForPlayback(
                        videoId = songId,
                        audioQuality = AudioQuality.valueOf(context.dataStore.get(AudioQualityKey, AudioQuality.AUTO.name)),
                        connectivityManager = connectivityManager,
                        context = context,
                    ).getOrThrow()
                }
                val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(data.streamHeaders)
                val item = MediaItem.Builder().setMediaId(songId).setUri(data.streamUrl).build()
                current.setMediaSource(ProgressiveMediaSource.Factory(http).createMediaSource(item))
                prepare(current)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("Recap stream unavailable (%s)", e.javaClass.simpleName)
                playTheme(current)
            }
        }
    }

    private fun createPlayer(): ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) startupTimeout?.cancel()
                }

                override fun onPlayerError(error: PlaybackException) {
                    Timber.w("Recap playback error (%s)", error.errorCodeName)
                    val failedId = currentMediaItem?.mediaId ?: return
                    scope.launch(Dispatchers.Main) {
                        if (failedId == pendingSongId && currentMediaItem?.mediaId == failedId) {
                            playTheme(this@apply)
                        }
                    }
                }
            })
        }

    private fun playTheme(current: ExoPlayer) {
        startupTimeout?.cancel()
        current.setMediaItem(MediaItem.fromUri("android.resource://${context.packageName}/${R.raw.wrapped_theme}"))
        prepare(current)
    }

    private fun prepare(current: ExoPlayer) {
        current.prepare()
        current.playWhenReady = !isPaused && !_isMuted.value
    }

    fun pause() {
        isPaused = true
        updatePlayback()
    }

    fun resume() {
        isPaused = false
        updatePlayback()
    }

    fun release() {
        scope.cancel()
        player?.release()
        player = null
    }
}

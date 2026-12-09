/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Screen scoped playback of the recap soundtrack. Muted by default: while muted no URL is
 * resolved and no player is created.
 */
class WrappedAudioService(
    private val context: Context,
) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var player: ExoPlayer? = null
    private var playbackJob: Job? = null
    private var pendingSongId: String? = null
    private var didApplyStart = false
    private var hasAudioFocus = false
    private var focusInterrupted = false
    private var isPaused = true
    private var hasPendingTrack = false

    private val _isMuted = MutableStateFlow(true)
    val isMuted = _isMuted.asStateFlow()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                updatePlayback()
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                focusInterrupted = true
                updatePlayback()
            }

            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                focusInterrupted = false
                updatePlayback()
            }
        }
    }

    private val focusRequest: AudioFocusRequest? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
        } else {
            null
        }
    }

    private val mutePreferenceJob = scope.launch {
        try {
            _isMuted.value = context.dataStore.data.first()[RecapAudioMutedKey] ?: true
            if (!_isMuted.value && hasPendingTrack) playTrack(pendingSongId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("WrappedAudioService").e(e, "Could not read recap mute preference")
        }
    }

    fun toggleMute() {
        setMuted(!_isMuted.value)
    }

    fun setMuted(muted: Boolean) {
        mutePreferenceJob.cancel()
        if (_isMuted.value == muted) return
        _isMuted.value = muted
        scope.launch {
            context.dataStore.edit { it[RecapAudioMutedKey] = muted }
        }

        if (muted) {
            player?.pause()
            playbackJob?.cancel()
            releasePlayer()
            abandonFocus()
        } else if (hasPendingTrack) {
            playTrack(pendingSongId)
        }
    }

    fun playTrack(songId: String?) {
        pendingSongId = songId
        hasPendingTrack = true
        if (_isMuted.value) return

        val mediaId = songId ?: FALLBACK_MEDIA_ID
        playbackJob?.cancel()
        if (player?.currentMediaItem?.mediaId == mediaId) {
            updatePlayback()
            return
        }

        player?.pause()
        playbackJob = scope.launch {
            try {
                val uri = resolveUri(songId)
                val currentPlayer = ensurePlayer()
                didApplyStart = false
                currentPlayer.setMediaItem(
                    MediaItem.Builder().setUri(uri).setMediaId(mediaId).build(),
                )
                currentPlayer.prepare()
                if (!isPaused) requestAudioFocus()
                updatePlayback()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("WrappedAudioService").e(e, "Could not start recap audio")
            }
        }
    }

    private fun updatePlayback() {
        val current = player ?: return
        current.playWhenReady = hasAudioFocus && !focusInterrupted && !isPaused && !_isMuted.value &&
            current.currentMediaItem?.mediaId == (pendingSongId ?: FALLBACK_MEDIA_ID)
    }

    private fun ensurePlayer(): ExoPlayer {
        val existing = player
        if (existing != null) return existing

        return ExoPlayer.Builder(context).build().also { newPlayer ->
            newPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY && !didApplyStart) {
                        didApplyStart = true
                        val duration = newPlayer.duration
                        val start = if (duration in 1..59_999L) 0L else (duration * 0.30).toLong()
                        newPlayer.seekTo(start.coerceAtLeast(0L))
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Timber.tag("WrappedAudioService").e(error, "Player error")
                }
            })
            player = newPlayer
        }
    }

    private suspend fun resolveUri(songId: String?): Uri {
        val fallback = "android.resource://${context.packageName}/${R.raw.wrapped_theme}".toUri()
        if (songId == null) return fallback

        return try {
            val quality = context.dataStore.get(AudioQualityKey).let {
                AudioQuality.valueOf(it ?: AudioQuality.AUTO.name)
            }
            val playbackData = withContext(Dispatchers.IO) {
                YTPlayerUtils.playerResponseForPlayback(
                    videoId = songId,
                    audioQuality = quality,
                    connectivityManager = connectivityManager,
                ).getOrNull()
            }
            val streamUrl = playbackData?.streamUrl
            if (streamUrl.isNullOrBlank()) fallback else streamUrl.toUri()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("WrappedAudioService").e(e, "Falling back to the local theme")
            fallback
        }
    }

    private fun releasePlayer() {
        player?.release()
        player = null
        didApplyStart = false
    }

    fun pause() {
        isPaused = true
        updatePlayback()
    }

    fun resume() {
        isPaused = false
        if (!_isMuted.value && player != null) requestAudioFocus()
        updatePlayback()
    }

    fun release() {
        mutePreferenceJob.cancel()
        playbackJob?.cancel()
        player?.pause()
        releasePlayer()
        abandonFocus()
        Timber.tag("WrappedAudioService").d("Recap audio released")
    }

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        hasAudioFocus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioManager.requestAudioFocus(focusRequest!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if (hasAudioFocus) focusInterrupted = false
        return hasAudioFocus
    }

    private fun abandonFocus() {
        if (!hasAudioFocus) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
        hasAudioFocus = false
        focusInterrupted = false
    }

    companion object {
        private const val FALLBACK_MEDIA_ID = "fallback"
    }
}

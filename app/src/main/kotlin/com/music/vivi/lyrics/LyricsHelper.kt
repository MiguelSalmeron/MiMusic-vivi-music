/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.lyrics

import android.content.Context
import android.util.LruCache
import com.music.vivi.constants.LyricsProviderOrderKey
import com.music.vivi.constants.PreferredLyricsProvider
import com.music.vivi.constants.PreferredLyricsProviderKey
import com.music.vivi.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import com.music.vivi.extensions.toEnum
import com.music.vivi.models.MediaMetadata
import com.music.vivi.utils.NetworkConnectivityObserver
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.reportException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LyricsHelper
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val networkConnectivity: NetworkConnectivityObserver,
) {
    /**
     * Resolves the ordered list of lyrics providers from the user's saved priority order.
     * Falls back to migrating the legacy [PreferredLyricsProvider] enum if the new order
     * preference has not been written yet, ensuring a smooth upgrade for existing users.
     */
    private suspend fun resolveLyricsProviders(): List<LyricsProvider> {
        val preferences = context.dataStore.data.first()
        val orderString = preferences[LyricsProviderOrderKey].orEmpty()

        if (orderString.isNotBlank()) {
            return LyricsProviderRegistry.getOrderedProviders(orderString)
        }

        // Migration path: place the old preferred provider first in the default order
        val preferredEnum = preferences[PreferredLyricsProviderKey]
            .toEnum(PreferredLyricsProvider.MUSIXMATCH)
        val preferredName = LyricsProviderRegistry.getProviderNameForEnum(preferredEnum)
        val defaultOrder = LyricsProviderRegistry.getDefaultProviderOrder()
        val migratedOrder = listOf(preferredName) + defaultOrder.filter { it != preferredName }
        return migratedOrder.mapNotNull { LyricsProviderRegistry.getProviderByName(it) }
    }

    private val cache = LruCache<String, List<LyricsResult>>(MAX_CACHE_SIZE)
    private val songSourcesCache = object : LinkedHashMap<String, List<SongLyricsSource>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<SongLyricsSource>>?): Boolean =
            size > MAX_SOURCES_CACHE_SIZE
    }
    private val confirmedNoneCache = ConcurrentHashMap<String, Long>()
    private var currentLyricsJob: Job? = null

    private val helperScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeFetches = mutableMapOf<String, Deferred<LyricsWithProvider>>()
    private val fetchesMutex = Mutex()

    fun getAvailableSources(mediaId: String): List<SongLyricsSource> =
        synchronized(songSourcesCache) { songSourcesCache[mediaId].orEmpty() }

    fun clearSongCache(mediaId: String) {
        synchronized(songSourcesCache) { songSourcesCache.remove(mediaId) }
        confirmedNoneCache.remove(mediaId)
    }

    fun isRecentlyConfirmedNone(mediaId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val recordedAt = confirmedNoneCache[mediaId] ?: return false
        val valid = nowMs - recordedAt < CACHE_TTL_NONE_MS
        if (!valid) confirmedNoneCache.remove(mediaId)
        return valid
    }

    private fun isNetworkOrTransientError(t: Throwable): Boolean {
        if (t is IOException) return true
        val msg = t.message.orEmpty().lowercase()
        return msg.contains("timeout") ||
            msg.contains("timed out") ||
            msg.contains("unable to resolve host") ||
            msg.contains("connection") ||
            msg.contains("http 5") ||
            msg.contains("429")
    }

    private suspend fun querySingleProvider(
        provider: LyricsProvider,
        orderIndex: Int,
        mediaMetadata: MediaMetadata,
        artistsText: String,
        timeoutMs: Long,
    ): ProviderAttempt {
        var answered = true
        var source: SongLyricsSource? = null
        val timedOutResult = withTimeoutOrNull(timeoutMs) {
            try {
                val res = provider.getLyrics(
                    mediaMetadata.id,
                    mediaMetadata.title,
                    artistsText,
                    mediaMetadata.duration,
                    mediaMetadata.album?.title,
                )
                res.onSuccess { raw ->
                    val cleaned = raw.trim()
                    if (cleaned.isNotEmpty() && cleaned != LYRICS_NOT_FOUND) {
                        val tier = LyricsUtils.classifySyncTier(cleaned, provider.name)
                        if (tier != LyricsSyncTier.NONE) {
                            source = SongLyricsSource(
                                providerName = provider.name,
                                lyrics = cleaned,
                                tier = tier,
                                orderIndex = orderIndex,
                            )
                        }
                    }
                }.onFailure { err ->
                    if (isNetworkOrTransientError(err)) {
                        answered = false
                        Timber.tag("LyricsHelper").d(err, "Provider ${provider.name} transient failure")
                    }
                    reportException(err)
                }
            } catch (e: Exception) {
                if (isNetworkOrTransientError(e)) {
                    answered = false
                }
                reportException(e)
            }
            true
        }
        if (timedOutResult == null) {
            answered = false
            Timber.tag("LyricsHelper").d("Provider ${provider.name} timed out for ${mediaMetadata.id}")
        }
        return ProviderAttempt(source = source, answered = answered)
    }

    suspend fun getLyrics(mediaMetadata: MediaMetadata): LyricsWithProvider {
        currentLyricsJob?.cancel()

        val cached = cache.get(mediaMetadata.id)?.firstOrNull()
        if (cached != null) {
            val tier = LyricsUtils.classifySyncTier(cached.lyrics, cached.providerName)
            return LyricsWithProvider(cached.lyrics, cached.providerName, allProvidersAnswered = true, tier = tier)
        }

        val cachedBestSource = synchronized(songSourcesCache) { songSourcesCache[mediaMetadata.id]?.firstOrNull() }
        if (cachedBestSource != null) {
            return LyricsWithProvider(
                lyrics = cachedBestSource.lyrics,
                provider = cachedBestSource.providerName,
                allProvidersAnswered = true,
                tier = cachedBestSource.tier,
            )
        }

        val isNetworkAvailable = try {
            networkConnectivity.isCurrentlyConnected()
        } catch (e: Exception) {
            true
        }

        if (!isNetworkAvailable) {
            return LyricsWithProvider(
                lyrics = LYRICS_NOT_FOUND,
                provider = "Unknown",
                allProvidersAnswered = false,
                tier = LyricsSyncTier.NONE,
            )
        }

        val cacheKey = mediaMetadata.id
        val deferred = fetchesMutex.withLock {
            activeFetches.getOrPut(cacheKey) {
                helperScope.async {
                    val orderedProviders = resolveLyricsProviders()
                    val enabledProviders = orderedProviders.filter { it.isEnabled(context) }
                    val primaryProviders = enabledProviders.filter { it.name != OriginalRetimedLyricsProvider.name }
                    val retimedProvider = enabledProviders.firstOrNull { it.name == OriginalRetimedLyricsProvider.name }
                    val artistsText = mediaMetadata.artists.joinToString { it.name }

                    var allAnswered = true
                    val collected = mutableListOf<SongLyricsSource>()

                    val primaryAttempts = coroutineScope {
                        primaryProviders.mapIndexed { idx, provider ->
                            async {
                                querySingleProvider(
                                    provider = provider,
                                    orderIndex = idx,
                                    mediaMetadata = mediaMetadata,
                                    artistsText = artistsText,
                                    timeoutMs = PRIMARY_PROVIDER_TIMEOUT_MS,
                                )
                            }
                        }.awaitAll()
                    }
                    for (attempt in primaryAttempts) {
                        allAnswered = allAnswered && attempt.answered
                        attempt.source?.let { collected.add(it) }
                    }

                    // Run SpeedEditRetimer if no provider returned a line/word synced track
                    val hasSynced = collected.any { it.tier.priority >= LyricsSyncTier.LINE_SYNCED.priority }
                    if (!hasSynced && retimedProvider != null) {
                        val retimedAttempt = querySingleProvider(
                            provider = retimedProvider,
                            orderIndex = primaryProviders.size,
                            mediaMetadata = mediaMetadata,
                            artistsText = artistsText,
                            timeoutMs = RETIMED_PROVIDER_TIMEOUT_MS,
                        )
                        allAnswered = allAnswered && retimedAttempt.answered
                        retimedAttempt.source?.let { collected.add(it) }
                    }

                    val ranked = collected
                        .distinctBy { it.providerName }
                        .sortedWith(
                            compareByDescending<SongLyricsSource> { it.tier.priority }
                                .thenByDescending { it.lyrics.contains("<tr:") || it.lyrics.contains("<rm:") }
                                .thenBy { it.orderIndex }
                        )

                    if (ranked.isNotEmpty()) {
                        synchronized(songSourcesCache) {
                            songSourcesCache[mediaMetadata.id] = ranked
                        }
                        confirmedNoneCache.remove(mediaMetadata.id)
                        val best = ranked.first()
                        LyricsWithProvider(
                            lyrics = best.lyrics,
                            provider = best.providerName,
                            allProvidersAnswered = allAnswered,
                            tier = best.tier,
                        )
                    } else {
                        if (allAnswered) {
                            confirmedNoneCache[mediaMetadata.id] = System.currentTimeMillis()
                        }
                        LyricsWithProvider(
                            lyrics = LYRICS_NOT_FOUND,
                            provider = "Unknown",
                            allProvidersAnswered = allAnswered,
                            tier = LyricsSyncTier.NONE,
                        )
                    }
                }
            }
        }

        return try {
            deferred.await()
        } finally {
            fetchesMutex.withLock {
                activeFetches.remove(cacheKey)
            }
        }
    }

    suspend fun getAllLyrics(
        mediaId: String,
        songTitle: String,
        songArtists: String,
        duration: Int,
        album: String? = null,
        callback: (LyricsResult) -> Unit,
    ) {
        currentLyricsJob?.cancel()

        val cacheKey = "$songArtists-$songTitle".replace(" ", "")
        cache.get(cacheKey)?.let { results ->
            results.forEach {
                callback(it)
            }
            return
        }

        val isNetworkAvailable = try {
            networkConnectivity.isCurrentlyConnected()
        } catch (e: Exception) {
            true
        }

        if (!isNetworkAvailable) {
            return
        }

        val allResult = mutableListOf<LyricsResult>()
        val providers = resolveLyricsProviders()
        currentLyricsJob = CoroutineScope(SupervisorJob()).launch {
            coroutineScope {
                providers.filter { it.isEnabled(context) }.map { provider ->
                    async {
                        withTimeoutOrNull(PRIMARY_PROVIDER_TIMEOUT_MS) {
                            try {
                                provider.getAllLyrics(mediaId, songTitle, songArtists, duration, album) { lyrics ->
                                    val result = LyricsResult(provider.name, lyrics)
                                    synchronized(allResult) {
                                        allResult += result
                                    }
                                    callback(result)
                                }
                            } catch (e: Exception) {
                                reportException(e)
                            }
                        }
                    }
                }.awaitAll()
            }
            cache.put(cacheKey, allResult)
        }

        currentLyricsJob?.join()
    }

    fun cancelCurrentLyricsJob() {
        currentLyricsJob?.cancel()
        currentLyricsJob = null
    }

    private data class ProviderAttempt(
        val source: SongLyricsSource?,
        val answered: Boolean,
    )

    companion object {
        private const val MAX_CACHE_SIZE = 3
        private const val MAX_SOURCES_CACHE_SIZE = 12
        private const val PRIMARY_PROVIDER_TIMEOUT_MS = 9_000L
        private const val RETIMED_PROVIDER_TIMEOUT_MS = 8_000L
        private const val CACHE_TTL_NONE_MS = 3L * 24 * 60 * 60 * 1000
    }
}

data class LyricsResult(
    val providerName: String,
    val lyrics: String,
)

data class SongLyricsSource(
    val providerName: String,
    val lyrics: String,
    val tier: LyricsSyncTier,
    val orderIndex: Int = 0,
)

data class LyricsWithProvider(
    val lyrics: String,
    val provider: String,
    val allProvidersAnswered: Boolean = true,
    val tier: LyricsSyncTier = LyricsSyncTier.NONE,
)

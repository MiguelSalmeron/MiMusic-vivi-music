/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.common.MediaItem
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.offline.ProgressiveDownloader
import com.music.innertube.YouTube
import com.music.vivi.constants.AudioQuality
import com.music.vivi.constants.AudioQualityKey
import com.music.vivi.constants.IpVersionKey
import com.music.innertube.models.IpVersion
import com.music.innertube.models.YouTubeClient
import com.music.innertube.strategy.ContentHints
import okhttp3.Dns
import java.net.InetAddress
import java.net.Inet4Address
import java.net.Inet6Address
import com.music.vivi.db.MusicDatabase
import com.music.vivi.db.entities.DownloadHealthEntity
import com.music.vivi.db.entities.FormatEntity
import com.music.vivi.db.entities.SongEntity
import com.music.vivi.db.entities.ArtworkOwnerType
import com.music.vivi.di.DownloadCache
import com.music.vivi.di.PlayerCache
import com.music.vivi.artwork.ArtworkRepository
import com.music.vivi.artwork.ArtworkWorkScheduler
import com.music.vivi.ui.utils.resize
import com.music.vivi.utils.YTPlayerUtils
import com.music.vivi.utils.enumPreference
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import timber.log.Timber
import okhttp3.OkHttpClient
import java.time.LocalDateTime
import java.util.concurrent.Executor
import java.util.concurrent.ConcurrentHashMap
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadUtil
@Inject
constructor(
    @ApplicationContext context: Context,
    val database: MusicDatabase,
    val databaseProvider: DatabaseProvider,
    @DownloadCache val downloadCache: SimpleCache,
    @PlayerCache val playerCache: SimpleCache,
    private val httpClient: OkHttpClient,
    private val artworkRepository: ArtworkRepository,
) {
    private val connectivityManager = context.getSystemService<ConnectivityManager>()!!
    private val audioQuality by enumPreference(context, AudioQualityKey, AudioQuality.AUTO)
    private val ipVersion by enumPreference(context, IpVersionKey, IpVersion.AUTO)
    private val songUrlCache = StreamUrlCache()
    // Keep a reference to context so we can read DataStore prefs for JioSaavn support
    private val appContext: Context = context

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playbackClient = httpClient.newBuilder()
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val addresses = Dns.SYSTEM.lookup(hostname)
                return when (ipVersion) {
                    IpVersion.IPV4 -> addresses.filter { it is Inet4Address }.ifEmpty { addresses }
                    IpVersion.IPV6 -> addresses.filter { it is Inet6Address }.ifEmpty { addresses }
                    IpVersion.AUTO -> addresses
                }
            }
        })
        .proxy(YouTube.proxy)
        .proxyAuthenticator { _, response ->
            YouTube.proxyAuth?.let { auth ->
                response.request.newBuilder()
                    .header("Proxy-Authorization", auth)
                    .build()
            } ?: response.request
        }
        .build()

    val downloads = MutableStateFlow<Map<String, Download>>(emptyMap())
    val healthStates = MutableStateFlow<Map<String, DownloadHealthResult>>(emptyMap())
    private val initialization = CompletableDeferred<Unit>()
    private val repairMutex = Mutex()
    private val healthLock = Any()
    private val activeRepairs = ConcurrentHashMap.newKeySet<String>()
    private var downloadsInitialized = false
    private val removedDuringInitialization = mutableSetOf<String>()

    private val dataSourceFactory =
        ResolvingDataSource.Factory(
            CacheDataSource
                .Factory()
                .setCache(playerCache)
                .setUpstreamDataSourceFactory(
                    OkHttpDataSource.Factory(
                        playbackClient,
                    ),
                ),
        ) { dataSpec ->
            val mediaId = dataSpec.key ?: error("No media id")

            if (playerCache.isRequestCached(mediaId, dataSpec.position, dataSpec.length)) {
                return@Factory dataSpec
            }

            songUrlCache[mediaId]?.let { cachedStream ->
                return@Factory dataSpec
                    .withUri(cachedStream.url.toUri())
                    .withRequestHeaders(dataSpec.httpRequestHeaders + cachedStream.requestHeaders)
            }
            val cacheGeneration = songUrlCache.generation(mediaId)

            val playbackData = runBlocking(Dispatchers.IO) {
                val song = database.getSongByIdBlocking(mediaId)?.song
                YTPlayerUtils.playerResponseForPlayback(
                    mediaId,
                    audioQuality = audioQuality,
                    connectivityManager = connectivityManager,
                    context = appContext,
                    contentHints = ContentHints(
                        isExplicit = song?.explicit,
                        isUploaded = song?.isUploaded,
                    ),
                )
            }.getOrThrow()
            val format = playbackData.format
            if (mediaId in activeRepairs && downloadCache.getCachedSpans(mediaId).isNotEmpty()) {
                val previousFormat = runBlocking(Dispatchers.IO) { database.format(mediaId).first() }
                if (previousFormat != null && previousFormat.itag != format.itag) {
                    downloadCache.removeResource(mediaId)
                    songUrlCache.invalidate(mediaId)
                    throw RepairFormatChangedException()
                }
            }

            val actualContentLength = format.contentLength ?: run {
                var length: Long? = null
                val request = okhttp3.Request.Builder()
                    .head()
                    .url(playbackData.streamUrl)
                    .apply {
                        playbackData.streamHeaders.forEach { (name, value) ->
                            header(name, value)
                        }
                    }
                    .build()
                playbackClient.newCall(request).execute().use { response ->
                    length = response.header("Content-Length")?.toLongOrNull()
                }
                length ?: 0L
            }

            database.query {
                upsert(
                    FormatEntity(
                        id = mediaId,
                        itag = format.itag,
                        mimeType = format.mimeType.split(";")[0],
                        codecs = format.mimeType.split("codecs=").getOrNull(1)?.removeSurrounding("\"") ?: "mp4a.40.2",
                        bitrate = format.bitrate,
                        sampleRate = format.audioSampleRate,
                        contentLength = actualContentLength,
                        loudnessDb = playbackData.audioConfig?.loudnessDb,
                        perceptualLoudnessDb = playbackData.audioConfig?.perceptualLoudnessDb,
                        playbackUrl = playbackData.playbackTracking?.videostatsPlaybackUrl?.baseUrl
                    ),
                )

                val now = LocalDateTime.now()
                val existing = getSongByIdBlocking(mediaId)?.song

                val updatedSong = if (existing != null) {
                    if (existing.dateDownload == null) {
                        existing.copy(dateDownload = now)
                    } else {
                        existing
                    }
                } else {
                    SongEntity(
                        id = mediaId,
                        title = playbackData.videoDetails?.title ?: "Unknown",
                        duration = playbackData.videoDetails?.lengthSeconds?.toIntOrNull() ?: 0,
                        thumbnailUrl = playbackData.videoDetails?.thumbnail?.thumbnails?.lastOrNull()?.url?.resize(1200, 1200),
                        dateDownload = now,
                        isDownloaded = false
                    )
                }

                upsert(updatedSong)

                updatedSong.thumbnailUrl?.let { url ->
                    scope.launch {
                        artworkRepository.register(ArtworkOwnerType.SONG, updatedSong.id, url)
                        ArtworkWorkScheduler.enqueueDownload(appContext)
                    }
                }
            }

            // For YouTube streams: append the &range= param so the download cache can
            // handle progressive HTTP range requests. For JioSaavn streams the CDN
            // doesn't need it and contentLength is null, so skip it.
            val streamUrl = if (playbackData.isSaavnStream) {
                playbackData.streamUrl
            } else {
                "${playbackData.streamUrl}&range=0-${format.contentLength ?: 10_000_000}"
            }

            songUrlCache.put(
                mediaId = mediaId,
                url = streamUrl,
                requestHeaders = playbackData.streamHeaders,
                clientName = playbackData.streamClient,
                expiresInSeconds = playbackData.streamExpiresInSeconds,
                expectedGeneration = cacheGeneration,
            )

            val cachedStream = songUrlCache[mediaId]
            if (cachedStream != null) {
                return@Factory dataSpec
                    .withUri(cachedStream.url.toUri())
                    .withRequestHeaders(dataSpec.httpRequestHeaders + cachedStream.requestHeaders)
            }

            dataSpec.withUri(streamUrl.toUri())
        }

    val downloadNotificationHelper =
        DownloadNotificationHelper(context, ExoDownloadService.CHANNEL_ID)

    @OptIn(DelicateCoroutinesApi::class)
    val downloadManager: DownloadManager =
        DownloadManager(
            context,
            databaseProvider,
            downloadCache,
            dataSourceFactory,
            Executor(Runnable::run)
        ).apply {
            maxParallelDownloads = 3
            addListener(
                object : DownloadManager.Listener {
                    override fun onInitialized(downloadManager: DownloadManager) {
                        scope.launch {
                            val persistedHealth = try {
                                database.getAllDownloadHealth().first()
                            } catch (e: Exception) {
                                emptyList()
                            }
                            val initialHealthMap = persistedHealth.associate { entity ->
                                val status = runCatching { DownloadHealthStatus.valueOf(entity.status) }
                                    .getOrDefault(DownloadHealthStatus.NEEDS_VERIFICATION)
                                val reason = runCatching { DownloadHealthReason.valueOf(entity.reason) }
                                    .getOrDefault(DownloadHealthReason.NONE)
                                entity.songId to DownloadHealthResult(
                                    songId = entity.songId,
                                    status = if (status == DownloadHealthStatus.READY_OFFLINE ||
                                        status == DownloadHealthStatus.REPAIRING) DownloadHealthStatus.NEEDS_VERIFICATION else status,
                                    reason = reason,
                                    generation = entity.generation,
                                )
                            }
                            healthStates.update { initialHealthMap + it }

                            val restored: Map<String, Download> = try {
                                buildMap {
                                    downloadManager.downloadIndex.getDownloads().use { cursor ->
                                        while (cursor.moveToNext()) {
                                            val download = cursor.download
                                            put(download.request.id, download)
                                        }
                                    }
                                }
                            } catch (error: java.io.IOException) {
                                Timber.e(error, "Failed to restore download index")
                                emptyMap()
                            }
                            withContext(Dispatchers.Main) {
                                downloads.update { current ->
                                    (restored + current) - removedDuringInitialization
                                }
                                downloadsInitialized = true
                                removedDuringInitialization.clear()
                                initialization.complete(Unit)
                            }
                        }
                    }

                    override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                        val songId = download.request.id
                        if (!downloadsInitialized) removedDuringInitialization.add(songId)
                        downloads.update { it - songId }
                        healthStates.update { it - songId }
                        SongRepairScheduler.cancelRepair(appContext, songId)
                        scope.launch(Dispatchers.IO) {
                            synchronized(healthLock) {
                                database.deleteDownloadHealth(songId)
                                healthStates.update { it - songId }
                                database.updateDownloadedInfo(songId, false, null)
                            }
                        }
                    }

                    override fun onDownloadChanged(
                        downloadManager: DownloadManager,
                        download: Download,
                        finalException: Exception?,
                    ) {
                        val songId = download.request.id
                        removedDuringInitialization.remove(songId)
                        downloads.update { map ->
                            map.toMutableMap().apply {
                                set(songId, download)
                            }
                        }

                        scope.launch(Dispatchers.IO) {
                            if (downloads.value[songId] !== download || songId in activeRepairs) return@launch
                            when (download.state) {
                                Download.STATE_COMPLETED -> {
                                    val health = checkHealthSync(songId)
                                    if (health.status == DownloadHealthStatus.READY_OFFLINE) {
                                        synchronized(healthLock) {
                                            if (downloads.value[songId] === download) {
                                                database.updateDownloadedInfo(songId, true, LocalDateTime.now())
                                            }
                                        }
                                        database.getSongById(songId)?.song?.let { song ->
                                            artworkRepository.register(ArtworkOwnerType.SONG, song.id, song.thumbnailUrl)
                                            ArtworkWorkScheduler.enqueueDownload(appContext)
                                        }
                                    } else if (health.status == DownloadHealthStatus.NEEDS_REPAIR) {
                                        database.updateDownloadedInfo(songId, false, null)
                                        SongRepairScheduler.scheduleAutoRepair(appContext, songId)
                                    }
                                }
                                Download.STATE_FAILED,
                                Download.STATE_STOPPED,
                                Download.STATE_REMOVING -> {
                                    checkHealthSync(songId)
                                    database.updateDownloadedInfo(songId, false, null)
                                }
                                Download.STATE_DOWNLOADING,
                                Download.STATE_QUEUED,
                                Download.STATE_RESTARTING -> {
                                    val currentHealth = healthStates.value[songId]
                                    val isRepair = currentHealth?.status == DownloadHealthStatus.REPAIRING
                                    val health = DownloadHealthDiagnostics.diagnoseDownloadHealth(
                                        songId = songId,
                                        cache = downloadCache,
                                        download = download,
                                        isDownloadedFlag = false,
                                        isRepairActive = isRepair,
                                    )
                                    healthStates.update { it + (songId to health) }
                                }
                            }
                        }
                    }
                }
            )
        }

    fun getDownload(songId: String): Flow<Download?> = downloads.map { it[songId] }

    fun getHealth(songId: String): Flow<DownloadHealthResult> =
        healthStates.map { it[songId] ?: getInitialHealth(songId) }

    private fun getInitialHealth(songId: String): DownloadHealthResult {
        val download = downloads.value[songId]
        return when (download?.state) {
            Download.STATE_COMPLETED -> DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.NEEDS_VERIFICATION,
                bytesCached = download.bytesDownloaded,
                contentLength = download.contentLength,
            )
            Download.STATE_DOWNLOADING,
            Download.STATE_QUEUED,
            Download.STATE_RESTARTING -> DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.DOWNLOADING,
                reason = DownloadHealthReason.QUEUED_OR_ACTIVE,
                bytesCached = download.bytesDownloaded,
                contentLength = download.contentLength,
            )
            Download.STATE_STOPPED -> DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.WAITING_FOR_WIFI,
                reason = DownloadHealthReason.QUEUED_OR_ACTIVE,
                bytesCached = download.bytesDownloaded,
                contentLength = download.contentLength,
            )
            else -> DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.NOT_DOWNLOADED,
                reason = DownloadHealthReason.NOT_REQUESTED,
            )
        }
    }

    fun checkHealthSync(songId: String): DownloadHealthResult = synchronized(healthLock) {
        if (songId in activeRepairs) return@synchronized healthStates.value[songId]
            ?: DownloadHealthResult(songId, DownloadHealthStatus.REPAIRING)
        val download = downloads.value[songId]
        val isDownloaded = database.getSongByIdBlocking(songId)?.song?.isDownloaded ?: false
        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId, downloadCache, download, isDownloaded,
            isWaitingWifi = download?.stopReason == REPAIR_STOP_REASON && !isRepairWifiAvailable(),
        )
        if (downloads.value[songId] !== download) return@synchronized getInitialHealth(songId)
        if (download == null && !isDownloaded && database.getDownloadHealthSync(songId) == null) return@synchronized result
        storeHealth(result)
        result
    }

    private fun storeHealth(result: DownloadHealthResult) = synchronized(healthLock) {
        val previous = database.getDownloadHealthSync(result.songId)
        val resetAttempts = result.status == DownloadHealthStatus.READY_OFFLINE ||
            previous?.status == DownloadHealthStatus.READY_OFFLINE.name
        database.insertDownloadHealth(
            DownloadHealthEntity(
                songId = result.songId, status = result.status.name, reason = result.reason.name,
                generation = result.generation ?: previous?.generation,
                checkedAt = LocalDateTime.now(),
                attemptCount = if (resetAttempts) 0 else previous?.attemptCount ?: 0,
                nextCheckAt = if (resetAttempts) null else previous?.nextCheckAt,
            )
        )
        healthStates.update { it + (result.songId to result) }
    }

    fun checkHealthAsync(songId: String) {
        scope.launch(Dispatchers.IO) {
            val result = checkHealthSync(songId)
            if (result.status == DownloadHealthStatus.NOT_DOWNLOADED) return@launch
            if (result.status == DownloadHealthStatus.NEEDS_REPAIR) {
                SongRepairScheduler.scheduleAutoRepair(appContext, songId)
            }
        }
    }

    fun checkHealthBatch(songIds: List<String>) {
        scope.launch(Dispatchers.IO) {
            songIds.chunked(10).forEach { batch ->
                for (songId in batch) {
                    val result = checkHealthSync(songId)
                    if (result.status == DownloadHealthStatus.NEEDS_REPAIR) {
                        SongRepairScheduler.scheduleAutoRepair(appContext, songId)
                    }
                }
            }
        }
    }

    fun repairSong(songId: String) {
        SongRepairScheduler.scheduleManualRepair(appContext, songId)
    }

    fun isRepairWifiAvailable(): Boolean {
        val capabilities = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            !connectivityManager.isActiveNetworkMetered
    }

    suspend fun repairDownload(songId: String, manual: Boolean): DownloadHealthResult = repairMutex.withLock {
        withTimeout(15_000) { initialization.await() }
        val requested = downloads.value[songId]?.state?.let { it != Download.STATE_REMOVING } == true ||
            database.getSongByIdBlocking(songId)?.song?.isDownloaded == true
        if (!requested) return@withLock DownloadHealthResult(songId, DownloadHealthStatus.NOT_DOWNLOADED)
        val stopReason = downloads.value[songId]?.stopReason ?: Download.STOP_REASON_NONE
        if (!manual && stopReason != Download.STOP_REASON_NONE && stopReason != REPAIR_STOP_REASON) {
            return@withLock DownloadHealthResult(songId, DownloadHealthStatus.NEEDS_VERIFICATION)
        }
        if (!manual && !isRepairWifiAvailable()) {
            return@withLock DownloadHealthResult(songId, DownloadHealthStatus.WAITING_FOR_WIFI).also(::storeHealth)
        }
        val physical = DownloadHealthDiagnostics.diagnoseDownloadHealth(songId, downloadCache, null, true)
        if (physical.status == DownloadHealthStatus.READY_OFFLINE) {
            synchronized(healthLock) {
                if (downloads.value[songId]?.state != Download.STATE_REMOVING && downloads.value[songId] != null) {
                    storeHealth(physical)
                    database.updateDownloadedInfo(songId, true, LocalDateTime.now())
                }
            }
            if (downloads.value[songId]?.stopReason == REPAIR_STOP_REASON) {
                withContext(Dispatchers.Main) { downloadManager.setStopReason(songId, Download.STOP_REASON_NONE) }
            }
            return@withLock physical
        }
        if (physical.status != DownloadHealthStatus.NEEDS_REPAIR) return@withLock physical.also(::storeHealth)
        val previous = database.getDownloadHealthSync(songId)
        if (!manual && (previous?.attemptCount ?: 0) >= 2) return@withLock physical.also(::storeHealth)
        if (appContext.filesDir.usableSpace < 20 * 1024 * 1024L) {
            return@withLock physical.copy(reason = DownloadHealthReason.STORAGE_LOW).also(::storeHealth)
        }
        val request = DownloadRequest.Builder(songId, songId.toUri())
            .setCustomCacheKey(songId)
            .setData((database.getSongByIdBlocking(songId)?.song?.title ?: "Song").toByteArray())
            .build()
        val repairing = physical.copy(status = DownloadHealthStatus.REPAIRING)
        activeRepairs.add(songId)
        var downloader: ProgressiveDownloader? = null
        var completed = false
        try {
            storeHealth(repairing)
            withContext(Dispatchers.Main) {
                downloadManager.addDownload(request, REPAIR_STOP_REASON)
            }
            withTimeout(15_000) {
                downloads.first { it[songId]?.stopReason == REPAIR_STOP_REASON }
            }
            currentCoroutineContext().ensureActive()
            database.updateDownloadedInfo(songId, false, null)
            DownloadHealthDiagnostics.purgeInvalidSpans(downloadCache, songId)
            playerCache.removeResource(songId)
            songUrlCache.invalidate(songId)
            synchronized(healthLock) {
                val record = database.getDownloadHealthSync(songId)
                if (record != null) database.insertDownloadHealth(record.copy(
                    attemptCount = if (manual) 0 else record.attemptCount + 1,
                    nextCheckAt = LocalDateTime.now().plusMinutes(15),
                ))
            }
            val guardedFactory = DataSource.Factory {
                RepairDataSource(dataSourceFactory.createDataSource()) { manual || isRepairWifiAvailable() }
            }
            val transfer = ProgressiveDownloader(
                MediaItem.Builder().setUri(songId.toUri()).setCustomCacheKey(songId).build(),
                CacheDataSource.Factory().setCache(downloadCache).setUpstreamDataSourceFactory(guardedFactory),
            )
            downloader = transfer
            withTimeout(30 * 60 * 1000L) {
                coroutineScope {
                    val task = async(Dispatchers.IO) {
                        var lastUpdate = 0L
                        transfer.download { length, bytes, _ ->
                            val now = System.currentTimeMillis()
                            if (now - lastUpdate >= 500 && songId in activeRepairs &&
                                downloads.value[songId]?.let { it.state != Download.STATE_REMOVING } == true) {
                                lastUpdate = now
                                healthStates.update { it + (songId to repairing.copy(bytesCached = bytes, contentLength = length)) }
                            }
                        }
                    }
                    try {
                        while (!task.isCompleted) {
                            if (!manual && !isRepairWifiAvailable()) throw IOException("Repair requires unmetered Wi-Fi")
                            delay(250)
                        }
                        task.await()
                    } finally {
                        transfer.cancel()
                        task.cancel()
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            val current = downloads.value[songId]
            if (current == null || current.state == Download.STATE_REMOVING || current.stopReason != REPAIR_STOP_REASON) {
                return@withLock DownloadHealthResult(songId, DownloadHealthStatus.NOT_DOWNLOADED)
            }
            val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(songId, downloadCache, null, true)
            if (result.status == DownloadHealthStatus.READY_OFFLINE) {
                completed = withContext(Dispatchers.Main) {
                    val latest = downloads.value[songId]
                    if (latest != null && latest.state != Download.STATE_REMOVING && latest.stopReason == REPAIR_STOP_REASON) {
                        downloadManager.addDownload(request, Download.STOP_REASON_NONE)
                        true
                    } else false
                }
                if (completed) synchronized(healthLock) {
                    if (downloads.value[songId]?.let { it.state != Download.STATE_REMOVING } == true) {
                        storeHealth(result)
                        database.updateDownloadedInfo(songId, true, LocalDateTime.now())
                    }
                }
            } else storeHealth(result)
            if (completed || result.status != DownloadHealthStatus.READY_OFFLINE) result
            else DownloadHealthResult(songId, DownloadHealthStatus.NOT_DOWNLOADED)
        } finally {
            downloader?.cancel()
            activeRepairs.remove(songId)
            if (!completed) withContext(NonCancellable + Dispatchers.IO) {
                synchronized(healthLock) {
                    val download = downloads.value[songId]
                    if (download != null && download.state != Download.STATE_REMOVING) {
                        storeHealth(physical.copy(status = if (!manual && !isRepairWifiAvailable())
                            DownloadHealthStatus.WAITING_FOR_WIFI else DownloadHealthStatus.NEEDS_REPAIR))
                    }
                }
            }
        }
    }

    companion object {
        private const val REPAIR_STOP_REASON = 2041
    }

    fun release() {
        scope.cancel()
    }
}

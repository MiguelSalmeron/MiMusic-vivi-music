package com.music.vivi.artwork

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.music.vivi.db.InternalDatabase
import com.music.vivi.db.daos.ArtworkStorageStats
import com.music.vivi.db.entities.ArtworkEntity
import com.music.vivi.db.entities.ArtworkOrigin
import com.music.vivi.db.entities.ArtworkOwnerType
import com.music.vivi.db.entities.ArtworkState
import com.music.vivi.constants.OfflineArtworkMaxSizeKey
import com.music.vivi.constants.OfflineArtworkEnabledKey
import com.music.vivi.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ArtworkRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    database: InternalDatabase,
    private val client: OkHttpClient,
    val fileStore: ArtworkFileStore,
) {
    private val dao = database.artworkDao
    private val fileOperationMutex = Mutex()

    fun observeStorageStats(): Flow<ArtworkStorageStats> = dao.observeStorageStats()

    @OptIn(FlowPreview::class)
    fun startEligibilityObserver(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            combine(
                context.dataStore.data,
                dao.observeEligiblePlaylists(),
                dao.observeEligibleAlbums(),
                dao.observeEligibleSongs(),
            ) { preferences, playlists, albums, songs ->
                EligibilitySnapshot(
                    enabled = preferences[OfflineArtworkEnabledKey] ?: true,
                    wifiOnly = preferences[com.music.vivi.constants.OfflineArtworkWifiOnlyKey] ?: true,
                    playlists = playlists,
                    albums = albums,
                    songs = songs,
                )
            }
                .distinctUntilChanged()
                .debounce(750)
                .collect { snapshot ->
                    if (!snapshot.enabled) return@collect
                    snapshot.playlists.forEach {
                        register(ArtworkOwnerType.PLAYLIST, it.ownerId, it.sourceUrl)
                    }
                    snapshot.albums.forEach {
                        register(ArtworkOwnerType.ALBUM, it.ownerId, it.sourceUrl)
                    }
                    snapshot.songs.forEach {
                        register(ArtworkOwnerType.SONG, it.ownerId, it.sourceUrl)
                    }
                    reconcile()
                    ArtworkWorkScheduler.enqueueDownload(context, snapshot.wifiOnly)
                }
        }
    }

    suspend fun register(
        ownerType: ArtworkOwnerType,
        ownerId: String,
        sourceUrl: String?,
    ) {
        if (!ArtworkUrlNormalizer.isRemote(sourceUrl)) return
        sourceUrl ?: return
        val now = System.currentTimeMillis()
        val resourceKey = ArtworkUrlNormalizer.resourceKey(sourceUrl)
        val existing = dao.get(ownerType.name, ownerId)
        if (existing?.origin == ArtworkOrigin.USER.name) {
            existing.relativePath?.let(fileStore::storedFile)?.delete()
        }
        val file = fileStore.remoteFile(resourceKey)
        val sameResource = existing?.resourceKey == resourceKey
        val existingState = existing?.state
        val state = when {
            file.isFile && sameResource && existingState == ArtworkState.STALE.name -> ArtworkState.STALE
            file.isFile && sameResource && existingState == ArtworkState.FAILED.name -> ArtworkState.FAILED
            file.isFile -> ArtworkState.READY
            sameResource && existingState == ArtworkState.FAILED.name -> ArtworkState.FAILED
            sameResource && existingState == ArtworkState.EVICTED.name -> ArtworkState.EVICTED
            else -> ArtworkState.PENDING
        }
        dao.upsert(
            ArtworkEntity(
                ownerType = ownerType.name,
                ownerId = ownerId,
                origin = ArtworkOrigin.REMOTE.name,
                state = state.name,
                sourceUrl = sourceUrl,
                resourceKey = resourceKey,
                relativePath = file.takeIf(File::isFile)?.relativeTo(fileStore.rootDir)?.path,
                mimeType = existing?.mimeType,
                byteSize = file.takeIf(File::isFile)?.length() ?: 0,
                etag = existing?.etag.takeIf { sameResource },
                lastModified = existing?.lastModified.takeIf { sameResource },
                fetchedAt = existing?.fetchedAt.takeIf { sameResource },
                nextRefreshAt = existing?.nextRefreshAt.takeIf { sameResource }
                    ?: file.takeIf(File::isFile)?.let { now + MAX_REFRESH_MS },
                lastAccessedAt = existing?.lastAccessedAt ?: now,
                failureCount = existing?.failureCount?.takeIf { sameResource } ?: 0,
            ),
        )
    }

    suspend fun backfill() {
        migrateLegacyCustomPlaylists()
        dao.eligiblePlaylists().forEach { register(ArtworkOwnerType.PLAYLIST, it.ownerId, it.sourceUrl) }
        dao.eligibleAlbums().forEach { register(ArtworkOwnerType.ALBUM, it.ownerId, it.sourceUrl) }
        dao.eligibleSongs().forEach { register(ArtworkOwnerType.SONG, it.ownerId, it.sourceUrl) }
        reconcile()
    }

    suspend fun refreshDue() {
        dao.markDueStale(System.currentTimeMillis())
    }

    suspend fun requeueEvicted() = dao.requeueEvicted()

    suspend fun downloadPendingBatch(limit: Int = 25): Boolean = fileOperationMutex.withLock {
        coroutineScope {
            val now = System.currentTimeMillis()
            val pending = dao.pending(now, limit * 3)
                .distinctBy { it.resourceKey ?: "${it.ownerType}:${it.ownerId}" }
                .take(limit)
            val semaphore = Semaphore(3)
            pending.map { entity ->
                async(Dispatchers.IO) {
                    semaphore.withPermit { download(entity) }
                }
            }.awaitAll()
            enforceQuotaLocked()
            dao.pendingCount(System.currentTimeMillis()) > 0
        }
    }

    suspend fun importCustomPlaylistCover(playlistId: String, uri: Uri): Uri = withContext(Dispatchers.IO) {
        val target = fileStore.userPlaylistFile(playlistId)
        val temp = File.createTempFile("user-", ".tmp", fileStore.tempDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().buffered().use { output ->
                    copyLimited(input, output, MAX_USER_BYTES)
                }
            } ?: throw IOException("Unable to read custom artwork")
            validateImage(temp)
            moveAtomically(temp, target)
            val now = System.currentTimeMillis()
            val contentUri = fileStore.contentUri(target)
            dao.upsert(
                ArtworkEntity(
                    ownerType = ArtworkOwnerType.PLAYLIST.name,
                    ownerId = playlistId,
                    origin = ArtworkOrigin.USER.name,
                    state = ArtworkState.READY.name,
                    sourceUrl = contentUri.toString(),
                    resourceKey = ArtworkUrlNormalizer.resourceKey("user:playlist:$playlistId"),
                    relativePath = target.relativeTo(fileStore.rootDir).path,
                    mimeType = "image/*",
                    byteSize = target.length(),
                    etag = null,
                    lastModified = null,
                    fetchedAt = now,
                    nextRefreshAt = null,
                    lastAccessedAt = now,
                    failureCount = 0,
                ),
            )
            contentUri
        } finally {
            temp.delete()
        }
    }

    suspend fun removeOwner(ownerType: ArtworkOwnerType, ownerId: String) = withContext(Dispatchers.IO) {
        fileOperationMutex.withLock { removeOwnerLocked(ownerType, ownerId) }
    }

    private suspend fun removeOwnerLocked(ownerType: ArtworkOwnerType, ownerId: String) {
        val entity = dao.get(ownerType.name, ownerId) ?: return
        dao.deleteOwner(ownerType.name, ownerId)
        if (entity.origin == ArtworkOrigin.USER.name) {
            entity.relativePath?.let(fileStore::storedFile)?.delete()
        }
        val resourceKey = entity.resourceKey ?: return
        if (entity.origin == ArtworkOrigin.REMOTE.name && dao.referenceCount(resourceKey) == 0) {
            fileStore.remoteFile(resourceKey).delete()
        }
    }

    suspend fun clearRemoteArtwork() = withContext(Dispatchers.IO) {
        fileOperationMutex.withLock {
            fileStore.remoteDir.listFiles()?.forEach(File::delete)
            dao.deleteRemoteRows()
        }
    }

    suspend fun reconcile() = withContext(Dispatchers.IO) {
        fileOperationMutex.withLock {
            dao.orphanedUserPlaylistArtwork().forEach { entity ->
                entity.relativePath?.let(fileStore::storedFile)?.delete()
                dao.deleteOwner(entity.ownerType, entity.ownerId)
            }
            val eligible = buildSet {
                dao.eligiblePlaylists().forEach { add(ArtworkOwnerType.PLAYLIST.name to it.ownerId) }
                dao.eligibleAlbums().forEach { add(ArtworkOwnerType.ALBUM.name to it.ownerId) }
                dao.eligibleSongs().forEach { add(ArtworkOwnerType.SONG.name to it.ownerId) }
            }
            dao.all().forEach { entity ->
                if (entity.origin == ArtworkOrigin.REMOTE.name && (entity.ownerType to entity.ownerId) !in eligible) {
                    removeOwnerLocked(ArtworkOwnerType.valueOf(entity.ownerType), entity.ownerId)
                } else if (entity.origin == ArtworkOrigin.REMOTE.name && entity.state == ArtworkState.READY.name) {
                    val key = entity.resourceKey
                    if (key == null || !fileStore.remoteFile(key).isFile) {
                        key?.let { dao.markResourcePending(it) }
                    }
                }
            }
            val referenced = dao.referencedRemoteKeys().toSet()
            fileStore.remoteDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.removeSuffix(".img") !in referenced) file.delete()
            }
            fileStore.tempDir.listFiles()?.forEach { file ->
                if (System.currentTimeMillis() - file.lastModified() > TEMP_MAX_AGE_MS) file.delete()
            }
        }
    }

    suspend fun migrateLegacyCustomPlaylists() = withContext(Dispatchers.IO) {
        dao.legacyCustomPlaylists().forEach { candidate ->
            val source = Uri.parse(candidate.sourceUrl)
            runCatching {
                val uri = importCustomPlaylistCover(candidate.ownerId, source)
                dao.updatePlaylistThumbnail(candidate.ownerId, uri.toString())
            }
        }
    }

    fun resolveLocal(sourceUrl: String?): File? = sourceUrl?.let(fileStore::resolveRemote)

    fun resolveContentUri(sourceUrl: String?): Uri? =
        resolveLocal(sourceUrl)?.let(fileStore::contentUri)

    private suspend fun download(entity: ArtworkEntity) {
        val sourceUrl = entity.sourceUrl ?: return
        val resourceKey = entity.resourceKey ?: ArtworkUrlNormalizer.resourceKey(sourceUrl)
        val target = fileStore.remoteFile(resourceKey)
        if (target.isFile && entity.state != ArtworkState.STALE.name) {
            markReady(entity, target, entity.mimeType, entity.etag, entity.lastModified, null)
            return
        }
        var lastFailure: Throwable? = null

        for (candidate in ArtworkUrlNormalizer.downloadCandidates(sourceUrl)) {
            val result = runCatching { downloadCandidate(entity, candidate, target) }
            if (result.isSuccess) return
            lastFailure = result.exceptionOrNull()
        }

        val failures = entity.failureCount + 1
        val delayHours = (1L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(24)
        dao.markResourceFailed(
            resourceKey = resourceKey,
            nextRefreshAt = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(delayHours),
            failureCount = failures,
        )
        if (lastFailure is InterruptedException) throw lastFailure
    }

    private suspend fun downloadCandidate(entity: ArtworkEntity, url: String, target: File) {
        val request = Request.Builder().url(url).apply {
            entity.etag?.let { header("If-None-Match", it) }
            entity.lastModified?.let { header("If-Modified-Since", it) }
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 304 && target.isFile) {
                markReady(entity, target, entity.mimeType, entity.etag, entity.lastModified, response.header("Cache-Control"))
                return
            }
            if (!response.isSuccessful) throw IOException("Artwork HTTP ${response.code}")
            val body = response.body
            val length = body.contentLength()
            if (length > MAX_REMOTE_BYTES) throw IOException("Artwork too large")
            val mimeType = body.contentType()?.let { "${it.type}/${it.subtype}" }
            if (mimeType != null && !mimeType.startsWith("image/") && mimeType != "application/octet-stream") {
                throw IOException("Invalid artwork MIME")
            }
            val temp = File.createTempFile("remote-", ".tmp", fileStore.tempDir)
            try {
                body.byteStream().use { input ->
                    temp.outputStream().buffered().use { output ->
                        copyLimited(input, output, MAX_REMOTE_BYTES)
                    }
                }
                validateImage(temp)
                moveAtomically(temp, target)
                markReady(
                    entity,
                    target,
                    mimeType,
                    response.header("ETag"),
                    response.header("Last-Modified"),
                    response.header("Cache-Control"),
                )
            } finally {
                temp.delete()
            }
        }
    }

    private suspend fun markReady(
        entity: ArtworkEntity,
        target: File,
        mimeType: String?,
        etag: String?,
        lastModified: String?,
        cacheControl: String?,
    ) {
        val now = System.currentTimeMillis()
        val maxAge = Regex("max-age=(\\d+)", RegexOption.IGNORE_CASE)
            .find(cacheControl.orEmpty())
            ?.groupValues
            ?.getOrNull(1)
            ?.toLongOrNull()
            ?.let(TimeUnit.SECONDS::toMillis)
            ?.coerceAtMost(MAX_REFRESH_MS)
            ?: MAX_REFRESH_MS
        dao.markResourceReady(
            resourceKey = entity.resourceKey ?: target.name.removeSuffix(".img"),
            relativePath = target.relativeTo(fileStore.rootDir).path,
            mimeType = mimeType,
            byteSize = target.length(),
            etag = etag,
            lastModified = lastModified,
            fetchedAt = now,
            nextRefreshAt = now + maxAge,
            lastAccessedAt = now,
        )
    }

    suspend fun enforceQuota(maxSizeMb: Int? = null) = withContext(Dispatchers.IO) {
        fileOperationMutex.withLock { enforceQuotaLocked(maxSizeMb) }
    }

    private suspend fun enforceQuotaLocked(maxSizeMb: Int? = null) {
        val maxBytes = (maxSizeMb ?: context.dataStore.data.first()[OfflineArtworkMaxSizeKey] ?: DEFAULT_MAX_MB)
            .toLong() * 1024 * 1024
        val files = fileStore.remoteDir.listFiles()?.filter(File::isFile).orEmpty()
        var total = files.sumOf(File::length)
        if (total <= maxBytes) return
        files.sortedBy(File::lastModified).forEach { file ->
            if (total <= maxBytes) return@forEach
            val size = file.length()
            val key = file.name.removeSuffix(".img")
            if (file.delete()) {
                total -= size
                dao.markResourceEvicted(key)
            }
        }
    }

    private fun validateImage(file: File) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Invalid artwork data")
    }

    private fun copyLimited(input: java.io.InputStream, output: java.io.OutputStream, maxBytes: Long) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw IOException("Artwork too large")
            output.write(buffer, 0, read)
        }
    }

    private fun moveAtomically(source: File, target: File) {
        target.parentFile?.mkdirs()
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val DEFAULT_MAX_MB = 256
        private const val MAX_REMOTE_BYTES = 8L * 1024 * 1024
        private const val MAX_USER_BYTES = 16L * 1024 * 1024
        private val MAX_REFRESH_MS = TimeUnit.DAYS.toMillis(30)
        private val TEMP_MAX_AGE_MS = TimeUnit.DAYS.toMillis(1)
    }

    private data class EligibilitySnapshot(
        val enabled: Boolean,
        val wifiOnly: Boolean,
        val playlists: List<com.music.vivi.db.daos.ArtworkCandidate>,
        val albums: List<com.music.vivi.db.daos.ArtworkCandidate>,
        val songs: List<com.music.vivi.db.daos.ArtworkCandidate>,
    )
}

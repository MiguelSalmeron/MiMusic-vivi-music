/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.repositories

import android.content.Context
import com.music.innertube.YouTube
import com.music.vivi.constants.InnerTubeCookieKey
import com.music.vivi.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class PlaylistMembershipSnapshot(
    val key: String,
    val browseId: String,
    val name: String,
    val thumbnailUrl: String? = null,
    val songIds: List<String>,
    val isComplete: Boolean,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val accountContext: String = "",
    val continuation: String? = null,
)

data class PlaylistMembershipPage(
    val songIds: List<String>,
    val continuation: String?,
    val name: String? = null,
    val thumbnailUrl: String? = null,
)

@Singleton
class PlaylistMembershipRepository(
    private val snapshotDir: File,
    private val cookieProvider: suspend () -> String?,
    private val fetchPage: suspend (String, String?) -> PlaylistMembershipPage,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        File(context.filesDir, "playlist_snapshots"),
        { context.dataStore.data.first()[InnerTubeCookieKey] },
        { browseId, continuation ->
            if (continuation == null) {
                val page = YouTube.playlist(browseId).getOrThrow()
                PlaylistMembershipPage(page.songs.map { it.id }, page.songsContinuation, page.playlist.title, page.playlist.thumbnail)
            } else {
                val page = YouTube.playlistContinuation(continuation).getOrThrow()
                PlaylistMembershipPage(page.songs.map { it.id }, page.continuation)
            }
        },
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val syncSlots = Semaphore(2)
    private val jobs = ConcurrentHashMap<Job, String>()
    private var activeContext: String? = null
    private val changes = MutableStateFlow(0L)
    val revision = changes.asStateFlow()

    suspend fun onAccountChanged(cookie: String?) = withContext(Dispatchers.IO) {
        mutex.withLock { activate(contextKey(cookie)) }
    }

    private fun contextKey(cookie: String?): String =
        if (cookie.isNullOrBlank()) "guest" else "user_${digest(cookie)}"

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun activate(key: String): String {
        if (activeContext != key) {
            val previous = activeContext
            activeContext = key
            jobs.forEach { (job, owner) -> if (owner != key) job.cancel() }
            if (previous != null) File(snapshotDir, previous).deleteRecursively()
            snapshotDir.listFiles { file -> file.isFile && file.name.startsWith("snapshot_") }
                ?.forEach { it.delete() }
            changes.update { it + 1 }
        }
        return key
    }

    suspend fun currentAccountContext(): String = session()

    private suspend fun session(): String = mutex.withLock { activate(contextKey(cookieProvider())) }

    private fun file(owner: String, browseId: String, staging: Boolean = false): File =
        File(File(snapshotDir, owner), "${if (staging) "staging" else "snapshot"}_${digest(browseId)}.json")

    private fun read(file: File, owner: String): PlaylistMembershipSnapshot? = runCatching {
        if (!file.exists()) return@runCatching null
        json.decodeFromString(PlaylistMembershipSnapshot.serializer(), file.readText())
            .takeIf { it.accountContext == owner }
    }.getOrNull()

    suspend fun getRemoteSnapshot(browseId: String): PlaylistMembershipSnapshot? = withContext(Dispatchers.IO) {
        val owner = session()
        mutex.withLock {
            if (owner != activeContext) return@withLock null
            read(file(owner, browseId), owner) ?: read(file(owner, browseId, true), owner)
        }
    }

    suspend fun getAllRemoteSnapshots(stagingOnly: Boolean = false): Map<String, PlaylistMembershipSnapshot> = withContext(Dispatchers.IO) {
        val owner = session()
        mutex.withLock {
            if (owner != activeContext) return@withLock emptyMap()
            File(snapshotDir, owner).listFiles { f ->
                f.extension == "json" && (!stagingOnly || f.name.startsWith("staging_"))
            }
                .orEmpty().mapNotNull { read(it, owner) }
                .sortedBy { it.isComplete }
                .associateBy { it.key }
        }
    }

    suspend fun saveRemoteSnapshot(snapshot: PlaylistMembershipSnapshot): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val owner = activate(contextKey(cookieProvider()))
            currentCoroutineContext().ensureActive()
            if (snapshot.accountContext != owner) return@withLock false
            val target = file(owner, snapshot.browseId, !snapshot.isComplete)
            target.parentFile?.mkdirs()
            val temp = File(target.path + ".tmp")
            temp.outputStream().use { it.write(json.encodeToString(PlaylistMembershipSnapshot.serializer(), snapshot).toByteArray()) }
            check(temp.renameTo(target)) { "Cannot save playlist membership" }
            if (snapshot.isComplete) file(owner, snapshot.browseId, true).delete()
            changes.update { it + 1 }
            true
        }
    }

    suspend fun clearRemoteSnapshots() = withContext(Dispatchers.IO) {
        mutex.withLock {
            jobs.keys.forEach { it.cancel() }
            snapshotDir.deleteRecursively()
            changes.update { it + 1 }
        }
    }

    suspend fun syncRemotePlaylist(
        browseId: String,
        fallbackTitle: String? = null,
        fallbackThumb: String? = null,
    ): Result<PlaylistMembershipSnapshot> = withContext(Dispatchers.IO) {
        val owner = session()
        val job = currentCoroutineContext().job
        jobs[job] = owner
        try {
            syncSlots.withPermit {
                val staged = mutex.withLock {
                    read(file(owner, browseId, true), owner)
                        ?.takeIf { System.currentTimeMillis() - it.updatedAtEpochMs < 24 * 60 * 60 * 1000L }
                }
                var current = staged ?: fetchPage(browseId, null).let { page ->
                    PlaylistMembershipSnapshot(
                        key = "remote:$browseId", browseId = browseId,
                        name = page.name?.ifBlank { null } ?: fallbackTitle ?: "Playlist",
                        thumbnailUrl = page.thumbnailUrl ?: fallbackThumb,
                        songIds = page.songIds.distinct(), isComplete = page.continuation == null,
                        accountContext = owner, continuation = page.continuation,
                    )
                }
                check(saveRemoteSnapshot(current)) { "Account changed" }
                repeat(2) {
                    val token = current.continuation ?: return@repeat
                    currentCoroutineContext().ensureActive()
                    try {
                        val page = fetchPage(browseId, token)
                        current = current.copy(
                            songIds = (current.songIds + page.songIds).distinct(),
                            continuation = page.continuation, isComplete = page.continuation == null,
                            updatedAtEpochMs = System.currentTimeMillis(),
                        )
                        check(saveRemoteSnapshot(current)) { "Account changed" }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (e.message?.contains("INVALID_ARGUMENT", true) == true ||
                            e.message?.contains("continuation expired", true) == true) {
                            mutex.withLock { file(owner, browseId, true).delete() }
                        }
                        return@withPermit Result.failure(e)
                    }
                }
                Result.success(current)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            jobs.remove(job)
        }
    }
}

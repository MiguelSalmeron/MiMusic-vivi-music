package com.music.vivi.db.daos

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.music.vivi.db.entities.ArtworkEntity
import kotlinx.coroutines.flow.Flow

data class ArtworkCandidate(
    val ownerId: String,
    val sourceUrl: String,
)

data class ArtworkStorageStats(
    val remoteBytes: Long,
    val userBytes: Long,
    val readyCount: Int,
    val pendingCount: Int,
)

@Dao
interface ArtworkDao {
    @Upsert
    suspend fun upsert(entity: ArtworkEntity)

    @Query("SELECT * FROM artwork WHERE ownerType = :ownerType AND ownerId = :ownerId LIMIT 1")
    suspend fun get(ownerType: String, ownerId: String): ArtworkEntity?

    @Query(
        """
        SELECT * FROM artwork
        WHERE origin = 'REMOTE'
          AND (state IN ('PENDING', 'STALE') OR (state = 'FAILED' AND (nextRefreshAt IS NULL OR nextRefreshAt <= :now)))
        ORDER BY CASE state WHEN 'PENDING' THEN 0 WHEN 'STALE' THEN 1 ELSE 2 END,
                 COALESCE(nextRefreshAt, 0), lastAccessedAt DESC
        LIMIT :limit
        """,
    )
    suspend fun pending(now: Long, limit: Int): List<ArtworkEntity>

    @Query(
        """
        SELECT COUNT(*) FROM artwork
        WHERE origin = 'REMOTE'
          AND (state IN ('PENDING', 'STALE') OR (state = 'FAILED' AND (nextRefreshAt IS NULL OR nextRefreshAt <= :now)))
        """,
    )
    suspend fun pendingCount(now: Long): Int

    @Query("UPDATE artwork SET state = 'STALE' WHERE origin = 'REMOTE' AND state = 'READY' AND nextRefreshAt IS NOT NULL AND nextRefreshAt <= :now")
    suspend fun markDueStale(now: Long)

    @Query("UPDATE artwork SET state = 'EVICTED', relativePath = NULL, byteSize = 0, nextRefreshAt = NULL WHERE resourceKey = :resourceKey AND origin = 'REMOTE'")
    suspend fun markResourceEvicted(resourceKey: String)

    @Query("UPDATE artwork SET state = 'PENDING' WHERE origin = 'REMOTE' AND state = 'EVICTED'")
    suspend fun requeueEvicted()

    @Query("UPDATE artwork SET state = 'PENDING', relativePath = NULL, byteSize = 0 WHERE resourceKey = :resourceKey AND origin = 'REMOTE'")
    suspend fun markResourcePending(resourceKey: String)

    @Query(
        """
        UPDATE artwork SET
            state = 'READY',
            relativePath = :relativePath,
            mimeType = :mimeType,
            byteSize = :byteSize,
            etag = :etag,
            lastModified = :lastModified,
            fetchedAt = :fetchedAt,
            nextRefreshAt = :nextRefreshAt,
            lastAccessedAt = :lastAccessedAt,
            failureCount = 0
        WHERE resourceKey = :resourceKey AND origin = 'REMOTE'
        """,
    )
    suspend fun markResourceReady(
        resourceKey: String,
        relativePath: String,
        mimeType: String?,
        byteSize: Long,
        etag: String?,
        lastModified: String?,
        fetchedAt: Long,
        nextRefreshAt: Long,
        lastAccessedAt: Long,
    )

    @Query(
        """
        UPDATE artwork SET
            state = 'FAILED',
            nextRefreshAt = :nextRefreshAt,
            failureCount = :failureCount
        WHERE resourceKey = :resourceKey AND origin = 'REMOTE'
        """,
    )
    suspend fun markResourceFailed(resourceKey: String, nextRefreshAt: Long, failureCount: Int)

    @Query("SELECT COUNT(*) FROM artwork WHERE resourceKey = :resourceKey")
    suspend fun referenceCount(resourceKey: String): Int

    @Query("SELECT DISTINCT resourceKey FROM artwork WHERE origin = 'REMOTE' AND resourceKey IS NOT NULL")
    suspend fun referencedRemoteKeys(): List<String>

    @Query("DELETE FROM artwork WHERE ownerType = :ownerType AND ownerId = :ownerId")
    suspend fun deleteOwner(ownerType: String, ownerId: String)

    @Query("DELETE FROM artwork WHERE origin = 'REMOTE'")
    suspend fun deleteRemoteRows()

    @Query("SELECT * FROM artwork")
    suspend fun all(): List<ArtworkEntity>

    @Query(
        """
        SELECT artwork.* FROM artwork
        LEFT JOIN playlist ON playlist.id = artwork.ownerId
        WHERE artwork.origin = 'USER'
          AND artwork.ownerType = 'PLAYLIST'
          AND playlist.id IS NULL
        """,
    )
    suspend fun orphanedUserPlaylistArtwork(): List<ArtworkEntity>

    @Query(
        """
        SELECT
            (SELECT COALESCE(SUM(byteSize), 0) FROM (
                SELECT MAX(byteSize) AS byteSize FROM artwork
                WHERE origin = 'REMOTE' AND state = 'READY' AND resourceKey IS NOT NULL
                GROUP BY resourceKey
            )) AS remoteBytes,
            (SELECT COALESCE(SUM(byteSize), 0) FROM artwork
                WHERE origin = 'USER' AND state = 'READY') AS userBytes,
            (SELECT COUNT(*) FROM artwork WHERE state = 'READY') AS readyCount,
            (SELECT COUNT(*) FROM artwork
                WHERE state IN ('PENDING', 'STALE', 'FAILED', 'EVICTED')) AS pendingCount
        """,
    )
    fun observeStorageStats(): Flow<ArtworkStorageStats>

    @Query("SELECT id AS ownerId, thumbnailUrl AS sourceUrl FROM playlist WHERE bookmarkedAt IS NOT NULL AND thumbnailUrl LIKE 'http%'")
    suspend fun eligiblePlaylists(): List<ArtworkCandidate>

    @Query("SELECT id AS ownerId, thumbnailUrl AS sourceUrl FROM playlist WHERE bookmarkedAt IS NOT NULL AND thumbnailUrl LIKE 'http%'")
    fun observeEligiblePlaylists(): Flow<List<ArtworkCandidate>>

    @Query(
        """
        SELECT id AS ownerId, thumbnailUrl AS sourceUrl FROM album
        WHERE thumbnailUrl LIKE 'http%'
          AND (
              bookmarkedAt IS NOT NULL
              OR inLibrary IS NOT NULL
              OR EXISTS (
                  SELECT 1 FROM song
                  WHERE song.albumId = album.id AND song.isDownloaded = 1
              )
          )
        """,
    )
    suspend fun eligibleAlbums(): List<ArtworkCandidate>

    @Query(
        """
        SELECT id AS ownerId, thumbnailUrl AS sourceUrl FROM album
        WHERE thumbnailUrl LIKE 'http%'
          AND (
              bookmarkedAt IS NOT NULL
              OR inLibrary IS NOT NULL
              OR EXISTS (
                  SELECT 1 FROM song
                  WHERE song.albumId = album.id AND song.isDownloaded = 1
              )
          )
        """,
    )
    fun observeEligibleAlbums(): Flow<List<ArtworkCandidate>>

    @Query("SELECT id AS ownerId, thumbnailUrl AS sourceUrl FROM song WHERE isDownloaded = 1 AND thumbnailUrl LIKE 'http%'")
    suspend fun eligibleSongs(): List<ArtworkCandidate>

    @Query("SELECT id AS ownerId, thumbnailUrl AS sourceUrl FROM song WHERE isDownloaded = 1 AND thumbnailUrl LIKE 'http%'")
    fun observeEligibleSongs(): Flow<List<ArtworkCandidate>>

    @Query("SELECT id AS ownerId, thumbnailUrl AS sourceUrl FROM playlist WHERE thumbnailUrl LIKE 'content://%.FileProvider/cache/%'")
    suspend fun legacyCustomPlaylists(): List<ArtworkCandidate>

    @Query("UPDATE playlist SET thumbnailUrl = :thumbnailUrl WHERE id = :playlistId")
    suspend fun updatePlaylistThumbnail(playlistId: String, thumbnailUrl: String?)
}

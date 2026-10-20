package com.music.vivi.db.entities

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "artwork",
    primaryKeys = ["ownerType", "ownerId"],
    indices = [
        Index(value = ["state", "nextRefreshAt"]),
        Index(value = ["resourceKey"]),
    ],
)
data class ArtworkEntity(
    val ownerType: String,
    val ownerId: String,
    val origin: String,
    val state: String,
    val sourceUrl: String?,
    val resourceKey: String?,
    val relativePath: String?,
    val mimeType: String?,
    val byteSize: Long,
    val etag: String?,
    val lastModified: String?,
    val fetchedAt: Long?,
    val nextRefreshAt: Long?,
    val lastAccessedAt: Long,
    val failureCount: Int,
)

enum class ArtworkOwnerType {
    PLAYLIST,
    ALBUM,
    SONG,
}

enum class ArtworkOrigin {
    REMOTE,
    USER,
}

enum class ArtworkState {
    PENDING,
    READY,
    STALE,
    FAILED,
    EVICTED,
}

package com.music.vivi.playback

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata

internal fun cachedRequestLength(
    position: Long,
    requestLength: Long,
    contentLength: Long?,
): Long? {
    val remaining = contentLength?.takeIf { it >= 0 }?.minus(position)
    if (remaining != null && remaining < 0) return null

    return when {
        requestLength >= 0 -> remaining?.let { minOf(requestLength, it) } ?: requestLength
        else -> remaining
    }
}

internal fun Cache.isRequestCached(
    key: String,
    position: Long,
    requestLength: Long,
): Boolean {
    val requiredLength = cachedRequestLength(
        position,
        requestLength,
        ContentMetadata.getContentLength(getContentMetadata(key)),
    ) ?: return false

    return requiredLength == 0L || isCached(key, position, requiredLength)
}

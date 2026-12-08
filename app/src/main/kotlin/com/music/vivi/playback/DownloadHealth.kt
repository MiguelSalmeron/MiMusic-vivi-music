package com.music.vivi.playback

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.exoplayer.offline.Download
import timber.log.Timber
import java.security.MessageDigest

enum class DownloadHealthStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    NEEDS_VERIFICATION,
    READY_OFFLINE,
    NEEDS_REPAIR,
    REPAIRING,
    WAITING_FOR_WIFI,
    CHECK_FAILED,
    UNAVAILABLE;

    val isPlayableOffline: Boolean
        get() = this == READY_OFFLINE

    val needsAttention: Boolean
        get() = this == NEEDS_REPAIR || this == WAITING_FOR_WIFI
}

enum class DownloadHealthReason {
    NONE,
    MISSING_FILES,
    SPAN_FILE_MISSING,
    SPAN_FILE_TRUNCATED,
    GAP_IN_SPANS,
    TRUNCATED_END,
    UNKNOWN_LENGTH,
    KEY_MISMATCH,
    NETWORK_ERROR,
    SOURCE_UNAVAILABLE,
    NOT_REQUESTED,
    QUEUED_OR_ACTIVE,
    CACHE_READ_ERROR,
    STORAGE_LOW,
}

data class DownloadHealthResult(
    val songId: String,
    val status: DownloadHealthStatus,
    val reason: DownloadHealthReason = DownloadHealthReason.NONE,
    val bytesCached: Long = 0L,
    val contentLength: Long = -1L,
    val generation: String? = null,
    val checkedAtEpochMs: Long = System.currentTimeMillis(),
)

object DownloadHealthDiagnostics {

    fun resolveEffectiveKey(songId: String, download: Download?, customCacheKey: String?): String {
        return download?.request?.customCacheKey
            ?: customCacheKey
            ?: songId
    }

    /**
     * Executes a fast, non-blocking physical cache diagnosis for a song.
     * Evaluates Media3 Cache spans, declared content length, and filesystem integrity
     * without reading or decoding entire media bytes into memory.
     */
    fun diagnoseDownloadHealth(
        songId: String,
        cache: Cache,
        download: Download?,
        isDownloadedFlag: Boolean,
        customCacheKey: String? = null,
        isRepairActive: Boolean = false,
        isWaitingWifi: Boolean = false,
    ): DownloadHealthResult {
        if (download == null && !isDownloadedFlag) {
            return DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.NOT_DOWNLOADED,
                reason = DownloadHealthReason.NOT_REQUESTED,
            )
        }

        if (download != null) {
            when (download.state) {
                Download.STATE_DOWNLOADING -> {
                    return DownloadHealthResult(
                        songId = songId,
                        status = if (isRepairActive) DownloadHealthStatus.REPAIRING else DownloadHealthStatus.DOWNLOADING,
                        reason = DownloadHealthReason.QUEUED_OR_ACTIVE,
                        bytesCached = download.bytesDownloaded,
                        contentLength = download.contentLength,
                    )
                }
                Download.STATE_QUEUED,
                Download.STATE_RESTARTING -> {
                    return DownloadHealthResult(
                        songId = songId,
                        status = if (isRepairActive) DownloadHealthStatus.REPAIRING else DownloadHealthStatus.DOWNLOADING,
                        reason = DownloadHealthReason.QUEUED_OR_ACTIVE,
                        bytesCached = download.bytesDownloaded,
                        contentLength = download.contentLength,
                    )
                }
                Download.STATE_STOPPED -> {
                    return DownloadHealthResult(
                        songId = songId,
                        status = if (isWaitingWifi) DownloadHealthStatus.WAITING_FOR_WIFI else DownloadHealthStatus.NEEDS_REPAIR,
                        reason = DownloadHealthReason.QUEUED_OR_ACTIVE,
                        bytesCached = download.bytesDownloaded,
                        contentLength = download.contentLength,
                    )
                }
                Download.STATE_FAILED -> {
                    return DownloadHealthResult(
                        songId = songId,
                        status = DownloadHealthStatus.NEEDS_REPAIR,
                        reason = DownloadHealthReason.NETWORK_ERROR,
                        bytesCached = download.bytesDownloaded,
                        contentLength = download.contentLength,
                    )
                }
                Download.STATE_REMOVING -> {
                    return DownloadHealthResult(
                        songId = songId,
                        status = DownloadHealthStatus.NOT_DOWNLOADED,
                        reason = DownloadHealthReason.NOT_REQUESTED,
                    )
                }
                Download.STATE_COMPLETED -> {
                    // Fall through to physical validation against cache spans below
                }
            }
        }

        val effectiveKey = resolveEffectiveKey(songId, download, customCacheKey)
        if (effectiveKey.isBlank()) {
            return DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.CHECK_FAILED,
                reason = DownloadHealthReason.KEY_MISMATCH,
            )
        }

        val metaLength = try {
            ContentMetadata.getContentLength(cache.getContentMetadata(effectiveKey))
        } catch (_: Exception) {
            return DownloadHealthResult(songId, DownloadHealthStatus.CHECK_FAILED, DownloadHealthReason.CACHE_READ_ERROR)
        }

        val declaredLength = if (metaLength > 0L) {
            metaLength
        } else if ((download?.contentLength ?: -1L) > 0L) {
            download!!.contentLength
        } else {
            -1L
        }

        val spans = try {
            cache.getCachedSpans(effectiveKey)
        } catch (_: Exception) {
            return DownloadHealthResult(songId, DownloadHealthStatus.CHECK_FAILED, DownloadHealthReason.CACHE_READ_ERROR)
        }
        if (spans.isEmpty()) {
            return DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.NEEDS_REPAIR,
                reason = DownloadHealthReason.MISSING_FILES,
                bytesCached = 0L,
                contentLength = declaredLength,
            )
        }

        if (declaredLength <= 0L) {
            val totalCachedBytes = spans.sumOf { it.length }
            return DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.NEEDS_VERIFICATION,
                reason = DownloadHealthReason.UNKNOWN_LENGTH,
                bytesCached = totalCachedBytes,
                contentLength = declaredLength,
            )
        }

        var expectedPosition = 0L
        var totalValidBytes = 0L

        for (span in spans) {
            if (span.position > expectedPosition) {
                return DownloadHealthResult(
                    songId = songId,
                    status = DownloadHealthStatus.NEEDS_REPAIR,
                    reason = DownloadHealthReason.GAP_IN_SPANS,
                    bytesCached = totalValidBytes,
                    contentLength = declaredLength,
                )
            }

            val file = span.file
            if (file == null || !file.exists()) {
                return DownloadHealthResult(
                    songId = songId,
                    status = DownloadHealthStatus.NEEDS_REPAIR,
                    reason = DownloadHealthReason.SPAN_FILE_MISSING,
                    bytesCached = totalValidBytes,
                    contentLength = declaredLength,
                )
            }

            val diskFileSize = file.length()
            if (diskFileSize < span.length) {
                return DownloadHealthResult(
                    songId = songId,
                    status = DownloadHealthStatus.NEEDS_REPAIR,
                    reason = DownloadHealthReason.SPAN_FILE_TRUNCATED,
                    bytesCached = totalValidBytes,
                    contentLength = declaredLength,
                )
            }

            val spanEnd = span.position + span.length
            if (spanEnd > expectedPosition) {
                val newBytes = spanEnd - maxOf(expectedPosition, span.position)
                totalValidBytes += newBytes
                expectedPosition = spanEnd
            }
        }

        if (expectedPosition < declaredLength) {
            return DownloadHealthResult(
                songId = songId,
                status = DownloadHealthStatus.NEEDS_REPAIR,
                reason = DownloadHealthReason.TRUNCATED_END,
                bytesCached = totalValidBytes,
                contentLength = declaredLength,
            )
        }

        return DownloadHealthResult(
            songId = songId,
            status = DownloadHealthStatus.READY_OFFLINE,
            reason = DownloadHealthReason.NONE,
            bytesCached = totalValidBytes,
            contentLength = declaredLength,
            generation = MessageDigest.getInstance("SHA-256").digest(
                buildString {
                    append(effectiveKey).append(':').append(declaredLength)
                    spans.forEach { span ->
                        append('|').append(span.position).append(':').append(span.length)
                        append(':').append(span.file?.absolutePath)
                        append(':').append(span.file?.length()).append(':').append(span.file?.lastModified())
                    }
                }.toByteArray()
            ).joinToString("") { "%02x".format(it) },
        )
    }

    /**
     * Purges damaged or physically missing spans from the Media3 cache.
     * Leaves valid spans untouched to allow resume/differential repair.
     */
    fun purgeInvalidSpans(
        cache: Cache,
        songId: String,
        customCacheKey: String? = null,
    ): Int {
        val effectiveKey = customCacheKey ?: songId
        val spans = runCatching { cache.getCachedSpans(effectiveKey) }.getOrNull() ?: return 0
        var removedCount = 0

        for (span in spans) {
            val file = span.file
            val isBroken = file == null || !file.exists() || file.length() < span.length
            if (isBroken) {
                try {
                    cache.removeSpan(span)
                    removedCount++
                } catch (e: Exception) {
                    Timber.w(e, "Failed to remove broken span for %s at %d", songId, span.position)
                }
            }
        }
        return removedCount
    }
}

internal class RepairFormatChangedException : IOException("Repair format changed; restart with an empty cache")

internal class RepairDataSource(
    private val upstream: DataSource,
    private val mayTransfer: () -> Boolean,
) : DataSource by upstream {
    private fun checkNetwork() {
        if (!mayTransfer()) throw IOException("Repair requires unmetered Wi-Fi")
    }

    override fun open(dataSpec: DataSpec): Long {
        checkNetwork()
        return upstream.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        checkNetwork()
        return upstream.read(buffer, offset, length)
    }
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import com.music.vivi.constants.CloudRecapsKey
import com.music.vivi.mimusic.MimusicCloud
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Picks the cloud or the Room data source for a period.
 *
 * - Cloud recaps off: Room, flagged [Selection.localOnly].
 * - Cloud on: tries the cloud for at most [CLOUD_TIMEOUT_MS]; any failure falls back to Room (also local-only).
 * - Cloud on but the old Room history was never uploaded and the period starts before the cloud's
 *   first event: Room, flagged [Selection.needsBackfill].
 *
 * Summaries of closed periods are cached for the process lifetime. After a cloud failure the cloud is
 * skipped for [COOLDOWN_MS], so a screen that loads many periods never waits 5 s for each of them.
 */
class SelectingRecapDataSource(
    private val context: Context,
    private val room: RecapDataSource,
    private val cloudProvider: () -> MimusicCloud,
) : RecapDataSource {

    /** The source chosen for a period plus its summary and the flags the UI should show. */
    data class Selection(
        val source: RecapDataSource,
        val summary: RecapSummary,
        val localOnly: Boolean,
        val needsBackfill: Boolean,
    ) {
        val isCloud: Boolean get() = source is CloudRecapDataSource
    }

    private val cache = ConcurrentHashMap<String, Selection>()
    private val cloudDownUntilMs = AtomicLong(0)
    private val cachedCloudBounds = AtomicReference<Pair<Long, RecapBounds>?>(null)

    fun clearCache() {
        cache.clear()
        cachedCloudBounds.set(null)
        cloudDownUntilMs.set(0)
    }

    /**
     * Resolves the source and summary of [period]. Never throws except on cancellation: when
     * nothing else works the Room summary is returned.
     */
    suspend fun select(
        period: RecapPeriod,
        hideVideos: Boolean,
        detailed: Boolean = true,
        useCache: Boolean = true,
    ): Selection {
        val cloudOn = cloudRecapsEnabled()
        val key = cacheKey(period, hideVideos, cloudOn, detailed)
        if (useCache && period.isClosed) {
            (cache[key] ?: if (!detailed) cache[cacheKey(period, hideVideos, cloudOn, true)] else null)
                ?.let { return it }
        }
        if (!cloudOn) {
            // Flag off = today's Room-only behavior; no "this device only" banner.
            return roomSelection(period, hideVideos, detailed, localOnly = false).also {
                if (period.isClosed) cache[key] = it
            }
        }
        val cloudSelection = trySelectCloud(period, hideVideos, detailed)
        if (cloudSelection != null) {
            if (period.isClosed) cache[key] = cloudSelection
            return cloudSelection
        }
        // Cloud failed: answer from Room but do not cache, so a later call can retry the cloud.
        return roomSelection(period, hideVideos, detailed, localOnly = true)
    }

    /** Room-backed selection, used as the last resort when the cloud fails after being chosen. */
    suspend fun roomSelection(
        period: RecapPeriod,
        hideVideos: Boolean,
        detailed: Boolean = true,
        localOnly: Boolean = true,
        needsBackfill: Boolean = false,
    ): Selection = Selection(
        source = room,
        summary = room.summary(period, hideVideos, detailed),
        localOnly = localOnly,
        needsBackfill = needsBackfill,
    )

    private suspend fun trySelectCloud(period: RecapPeriod, hideVideos: Boolean, detailed: Boolean): Selection? {
        if (System.currentTimeMillis() < cloudDownUntilMs.get()) return null
        val cloud = CloudRecapDataSource(cloudProvider())
        val outcome: CloudOutcome = try {
            withTimeout(CLOUD_TIMEOUT_MS) {
                val cloudBounds = cloudBounds(cloud) ?: error("stats_bounds unavailable")
                if (hasBackfillGap(period, cloudBounds)) {
                    CloudOutcome.Gap
                } else {
                    CloudOutcome.Ok(cloud.summary(period, hideVideos, detailed))
                }
            }
        } catch (e: TimeoutCancellationException) {
            Timber.tag(TAG).w("Cloud recap timed out for ${period.key}; using local data")
            cloudDownUntilMs.set(System.currentTimeMillis() + COOLDOWN_MS)
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Cloud recap failed for ${period.key}; using local data")
            cloudDownUntilMs.set(System.currentTimeMillis() + COOLDOWN_MS)
            return null
        }
        return when (outcome) {
            is CloudOutcome.Ok -> Selection(cloud, outcome.summary, localOnly = false, needsBackfill = false)
            CloudOutcome.Gap -> roomSelection(period, hideVideos, detailed, localOnly = false, needsBackfill = true)
        }
    }

    private suspend fun cloudBounds(cloud: CloudRecapDataSource): RecapBounds? {
        val now = System.currentTimeMillis()
        cachedCloudBounds.get()?.let { (at, bounds) -> if (now - at < BOUNDS_TTL_MS) return bounds }
        val fresh = cloud.bounds() ?: return null
        cachedCloudBounds.set(System.currentTimeMillis() to fresh)
        return fresh
    }

    /**
     * True when Room holds events older than anything in the cloud and [period] starts before the
     * cloud's first event, so the cloud numbers would be incomplete.
     */
    private suspend fun hasBackfillGap(period: RecapPeriod, cloudBounds: RecapBounds): Boolean {
        val roomFirst = room.bounds()?.firstAtMs ?: return false
        val cloudFirst = cloudBounds.firstAtMs ?: Long.MAX_VALUE
        val periodFrom = com.music.vivi.mimusic.MimusicTime.roomWallClockToUtcMillis(period.start)
        return roomFirst < cloudFirst - GAP_TOLERANCE_MS && periodFrom < cloudFirst
    }

    private suspend fun cloudRecapsEnabled(): Boolean = withContext(Dispatchers.IO) {
        context.dataStore.get(CloudRecapsKey, false)
    }

    private fun cacheKey(period: RecapPeriod, hideVideos: Boolean, cloudOn: Boolean, detailed: Boolean) =
        "${period.key}|$hideVideos|$cloudOn|$detailed"

    override suspend fun summary(period: RecapPeriod, hideVideos: Boolean, detailed: Boolean): RecapSummary =
        select(period, hideVideos, detailed).summary

    override suspend fun top(
        kind: RecapTopKind,
        period: RecapPeriod,
        limit: Int,
        offset: Int,
        hideVideos: Boolean,
    ): List<RecapTopItem> {
        val selection = select(period, hideVideos, detailed = false)
        return try {
            selection.source.top(kind, period, limit, offset, hideVideos)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!selection.isCloud) throw e
            room.top(kind, period, limit, offset, hideVideos)
        }
    }

    override suspend fun bounds(): RecapBounds? {
        if (cloudRecapsEnabled() && System.currentTimeMillis() >= cloudDownUntilMs.get()) {
            try {
                withTimeout(CLOUD_TIMEOUT_MS) { cloudBounds(CloudRecapDataSource(cloudProvider())) }
                    ?.let { return it }
            } catch (e: TimeoutCancellationException) {
                cloudDownUntilMs.set(System.currentTimeMillis() + COOLDOWN_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cloudDownUntilMs.set(System.currentTimeMillis() + COOLDOWN_MS)
            }
        }
        return room.bounds()
    }

    private sealed interface CloudOutcome {
        data class Ok(val summary: RecapSummary) : CloudOutcome
        data object Gap : CloudOutcome
    }

    private companion object {
        const val TAG = "RecapDataSource"
        const val CLOUD_TIMEOUT_MS = 5_000L
        const val COOLDOWN_MS = 60_000L
        const val BOUNDS_TTL_MS = 60_000L
        const val GAP_TOLERANCE_MS = 60_000L
    }
}

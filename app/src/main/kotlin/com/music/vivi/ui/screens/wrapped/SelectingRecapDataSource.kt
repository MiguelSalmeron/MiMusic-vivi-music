/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import com.music.vivi.constants.CloudRecapsKey
import com.music.vivi.mimusic.MimusicCloud
import com.music.vivi.mimusic.MimusicSync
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

class SelectingRecapDataSource internal constructor(
    private val room: RecapDataSource,
    private val cloudDataSourceProvider: () -> RecapDataSource,
    private val cloudRecapsEnabledProvider: suspend () -> Boolean,
    private val currentUserIdProvider: () -> String?,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : RecapDataSource {

    constructor(
        context: Context,
        room: RecapDataSource,
        cloudProvider: () -> MimusicCloud,
    ) : this(
        room = room,
        cloudDataSourceProvider = { CloudRecapDataSource(cloudProvider()) },
        cloudRecapsEnabledProvider = {
            withContext(Dispatchers.IO) {
                context.dataStore.get(CloudRecapsKey, false)
            }
        },
        currentUserIdProvider = {
            val cloud = cloudProvider()
            cloud.tokens()?.let { tok -> tok.userId ?: MimusicCloud.jwtSub(tok.accessToken) }
        },
    ) {
        repository = com.music.vivi.mimusic.stats.ListeningStatsRepository(context, cloudProvider)
        MimusicSync.addRecapInvalidationListener { clearCache() }
    }

    internal var repository: com.music.vivi.mimusic.stats.ListeningStatsRepository? = null
        private set

    /** The source chosen for a period plus its summary and the flags the UI should show. */
    data class Selection(
        val source: RecapDataSource,
        val summary: RecapSummary,
        val localOnly: Boolean,
        val needsBackfill: Boolean,
    ) {
        val isCloud: Boolean get() = source is CloudRecapDataSource || source is com.music.vivi.mimusic.stats.StatsSnapshot
    }

    private data class CachedBounds(
        val userId: String?,
        val fetchedAtMs: Long,
        val bounds: RecapBounds,
    )

    private val cache = ConcurrentHashMap<String, Selection>()
    private val cloudDownUntilMs = AtomicLong(0)
    private val cachedCloudBounds = AtomicReference<CachedBounds?>(null)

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
        val cloudOn = cloudRecapsEnabledProvider()
        val userId = if (cloudOn) currentUserIdProvider() else null
        repository?.let { repo ->
            if (userId == null) return roomSelection(period, hideVideos, detailed, localOnly = cloudOn)
            val snapshot = repo.snapshot(period, hideVideos, null)
            if (snapshot != null) return Selection(snapshot, snapshot.summary, false, false)
            return roomSelection(period, hideVideos, detailed, needsBackfill = repo.pendingLegacy(userId))
        }
        val key = cacheKey(period, hideVideos, cloudOn, detailed, userId)
        if (useCache && period.isClosed) {
            (cache[key] ?: if (!detailed) cache[cacheKey(period, hideVideos, cloudOn, true, userId)] else null)
                ?.let { return it }
        }
        if (!cloudOn) {
            // Flag off = today's Room-only behavior; no "this device only" banner.
            return roomSelection(period, hideVideos, detailed, localOnly = false).also {
                if (period.isClosed) cache[key] = it
            }
        }
        val cloudSelection = trySelectCloud(period, hideVideos, detailed, userId)
        if (cloudSelection != null) {
            // Never pin needsBackfill=true in cache so completing backfill takes effect immediately.
            if (period.isClosed && !cloudSelection.needsBackfill) {
                cache[key] = cloudSelection
            }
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

    private suspend fun trySelectCloud(
        period: RecapPeriod,
        hideVideos: Boolean,
        detailed: Boolean,
        userId: String?,
    ): Selection? {
        if (nowMs() < cloudDownUntilMs.get()) return null
        val cloud = cloudDataSourceProvider()
        val outcome: CloudOutcome = try {
            withTimeout(CLOUD_TIMEOUT_MS) {
                val cloudBounds = cloudBounds(cloud, userId) ?: error("stats_bounds unavailable")
                if (hasBackfillGap(period, cloudBounds)) {
                    CloudOutcome.Gap
                } else {
                    CloudOutcome.Ok(cloud.summary(period, hideVideos, detailed))
                }
            }
        } catch (e: TimeoutCancellationException) {
            Timber.tag(TAG).w("Cloud recap timed out for ${period.key}; using local data")
            cloudDownUntilMs.set(nowMs() + COOLDOWN_MS)
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Cloud recap failed for ${period.key}; using local data")
            cloudDownUntilMs.set(nowMs() + COOLDOWN_MS)
            return null
        }
        return when (outcome) {
            is CloudOutcome.Ok -> Selection(cloud, outcome.summary, localOnly = false, needsBackfill = false)
            CloudOutcome.Gap -> roomSelection(period, hideVideos, detailed, localOnly = false, needsBackfill = true)
        }
    }

    private suspend fun cloudBounds(cloud: RecapDataSource, userId: String?): RecapBounds? {
        val now = nowMs()
        cachedCloudBounds.get()?.let { cached ->
            if (cached.userId == userId && now - cached.fetchedAtMs < BOUNDS_TTL_MS) {
                return cached.bounds
            }
        }
        val fresh = cloud.bounds() ?: return null
        cachedCloudBounds.set(CachedBounds(userId = userId, fetchedAtMs = nowMs(), bounds = fresh))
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

    private fun cacheKey(
        period: RecapPeriod,
        hideVideos: Boolean,
        cloudOn: Boolean,
        detailed: Boolean,
        userId: String?,
    ) = "${period.key}|$hideVideos|$cloudOn|$detailed|${userId.orEmpty()}"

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
            if (selection.source === room) throw e
            room.top(kind, period, limit, offset, hideVideos)
        }
    }

    override suspend fun bounds(): RecapBounds? = bounds(false)

    suspend fun bounds(exclude: Boolean): RecapBounds? {
        repository?.let {
            return if (cloudRecapsEnabledProvider()) it.bounds(exclude) ?: room.bounds() else room.bounds()
        }
        if (cloudRecapsEnabledProvider() && nowMs() >= cloudDownUntilMs.get()) {
            val userId = currentUserIdProvider()
            try {
                withTimeout(CLOUD_TIMEOUT_MS) { cloudBounds(cloudDataSourceProvider(), userId) }
                    ?.let { return it }
            } catch (e: TimeoutCancellationException) {
                cloudDownUntilMs.set(nowMs() + COOLDOWN_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cloudDownUntilMs.set(nowMs() + COOLDOWN_MS)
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

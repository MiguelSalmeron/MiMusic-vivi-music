package com.music.vivi.mimusic.stats

import com.music.vivi.ui.screens.wrapped.*
import kotlinx.serialization.Serializable

@Serializable
data class StatsKey(val uid: String, val from: String, val to: String, val zone: String,
    val device: String?, val exclude: Boolean, val contract: String = "1.1")

@Serializable
data class StatsSnapshot(
    val key: StatsKey,
    val saved: Long,
    val summary: RecapSummary,
    val rankings: Map<RecapTopKind, List<RecapTopItem>>,
    val bounds: RecapBounds,
) : RecapDataSource {
    fun fresh(now: Long, closed: Boolean) = now - saved in 0L until (if (closed) 86400000L else 300000L)
    override suspend fun bounds() = bounds
    override suspend fun summary(period: RecapPeriod, hideVideos: Boolean, detailed: Boolean) = summary
    override suspend fun top(kind: RecapTopKind, period: RecapPeriod, limit: Int, offset: Int, hideVideos: Boolean) =
        rankings.getValue(kind).drop(offset).take(limit)
}

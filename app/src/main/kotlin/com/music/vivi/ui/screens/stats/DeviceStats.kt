package com.music.vivi.ui.screens.stats

import com.music.vivi.ui.screens.wrapped.RecapSummary
import com.music.vivi.ui.screens.wrapped.RecapTopItem
import com.music.vivi.mimusic.MissingDeviceRpc
import com.music.vivi.ui.screens.wrapped.RecapTopKind
import timber.log.Timber
import kotlin.math.roundToInt

sealed interface DeviceStatsState {
    data object Local : DeviceStatsState
    data object Loading : DeviceStatsState
    data object Fallback : DeviceStatsState
    data class Ready(
        val summary: RecapSummary,
        val snapshot: com.music.vivi.mimusic.stats.StatsSnapshot,
        val stale: Boolean,
    ) : DeviceStatsState
}

data class DeviceRanking(val songs: List<RecapTopItem>, val artists: List<RecapTopItem>)

internal suspend fun deviceRankings(
    summary: RecapSummary,
    remote: suspend (RecapTopKind, String?) -> List<RecapTopItem>,
    legacy: suspend (RecapTopKind, Int) -> List<RecapTopItem>,
): Map<String?, DeviceRanking> {
    if (summary.totalPlayTimeMs == 0L) return emptyMap()
    val filters = listOf(null, "phone", "desktop")
    return try {
        filters.associateWith { label ->
            DeviceRanking(remote(RecapTopKind.SONG, label), remote(RecapTopKind.ARTIST, label))
        }
    } catch (_: MissingDeviceRpc) {
        val songs = loadDeviceRanking(summary) { legacy(RecapTopKind.SONG, it) }
        val artists = loadDeviceRanking(summary) { legacy(RecapTopKind.ARTIST, it) }
        filters.associateWith { label -> DeviceRanking(songs.rankFor(label), artists.rankFor(label)) }
    }
}

internal fun RecapSummary.percent(device: String): Int {
    val global = byDevice.sumOf { it.second }
    if (global <= 0) return 0
    val ms = byDevice.firstOrNull { it.first == device }?.second ?: 0L
    return (100.0 * ms / global).roundToInt().coerceIn(0, 100)
}

internal fun List<RecapTopItem>.rankFor(device: String?): List<RecapTopItem> {
    if (device == null) return take(20)
    return mapNotNull { item ->
        item.devices[device]?.takeIf { it > 0 }?.let { item.copy(playMs = it) }
    }.sortedByDescending { it.playMs }.take(20)
}

internal suspend fun loadDeviceRanking(
    summary: RecapSummary,
    onLimit: () -> Unit = { Timber.tag("MIMUSIC").w("stats_top reached 10 pages, ranking may be partial") },
    page: suspend (Int) -> List<RecapTopItem>,
): List<RecapTopItem> {
    val rows = mutableListOf<RecapTopItem>()
    val active = summary.byDevice.filter { it.second > 0 && it.first in listOf("phone", "desktop") }
    for (pageNumber in 1..10) {
        val batch = page(rows.size)
        rows.addAll(batch)
        if (batch.size < 100) break
        if (pageNumber == 10) onLimit()
        val ceiling = batch.last().playMs
        if (active.all { (device, _) -> rows.count { (it.devices[device] ?: 0) >= ceiling } >= 20 }) break
    }
    return rows.distinctBy { it.key }
}

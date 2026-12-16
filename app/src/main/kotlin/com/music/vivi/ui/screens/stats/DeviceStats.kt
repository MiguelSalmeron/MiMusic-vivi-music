package com.music.vivi.ui.screens.stats

import com.music.vivi.ui.screens.wrapped.RecapSummary
import com.music.vivi.ui.screens.wrapped.RecapTopItem
import kotlin.math.roundToInt

data class DeviceStats(
    val summary: RecapSummary,
    val songs: List<RecapTopItem>,
    val artists: List<RecapTopItem>,
)

internal fun RecapSummary.percent(device: String): Int {
    if (totalPlayTimeMs <= 0) return 0
    val ms = byDevice.firstOrNull { it.first == device }?.second ?: 0L
    return (100.0 * ms / totalPlayTimeMs).roundToInt().coerceIn(0, 100)
}

internal fun List<RecapTopItem>.rankFor(device: String?): List<RecapTopItem> {
    if (device == null) return take(20)
    return mapNotNull { item ->
        item.devices[device]?.takeIf { it > 0 }?.let { item.copy(playMs = it) }
    }.sortedByDescending { it.playMs }.take(20)
}

internal suspend fun loadDeviceRanking(
    summary: RecapSummary,
    page: suspend (Int) -> List<RecapTopItem>,
): List<RecapTopItem> {
    val rows = mutableListOf<RecapTopItem>()
    val active = summary.byDevice.filter { it.second > 0 && it.first in listOf("phone", "desktop") }
    while (true) {
        val batch = page(rows.size)
        rows.addAll(batch)
        if (batch.size < 100) break
        val ceiling = batch.last().playMs
        if (active.all { (device, _) -> rows.count { (it.devices[device] ?: 0) >= ceiling } >= 20 }) break
    }
    return rows.distinctBy { it.key }
}

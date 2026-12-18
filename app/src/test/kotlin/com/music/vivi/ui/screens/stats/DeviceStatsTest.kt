package com.music.vivi.ui.screens.stats

import com.music.vivi.ui.screens.wrapped.mapCloudSummary
import com.music.vivi.ui.screens.wrapped.mapCloudTop
import com.music.vivi.mimusic.MissingDeviceRpc
import com.music.vivi.mimusic.missingDeviceRpc
import com.music.vivi.ui.screens.wrapped.RecapPeriod
import com.music.vivi.ui.screens.wrapped.cloudRange
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceStatsTest {
    private val summary = mapCloudSummary(Json.parseToJsonElement(
        """{"total_ms":1000000,"unique_songs":2,"by_device":[null,{"device":"phone","ms":600000},
            {"device":"desktop","ms":300000},{"device":"tv","ms":100000}]}"""
    ).jsonObject)

    private val rows = mapCloudTop(Json.parseToJsonElement(
        """[{"key":"a","thumbnail_url":null,"play_ms":600000,"devices":{"phone":500000,"tv":100000}},
            {"key":"b","play_ms":400000,"devices":{"desktop":300000,"phone":100000}},
            {"key":null},null,{"key":"c","devices":null}]"""
    ).jsonArray)

    @Test fun mapsSummaryAndNulls() {
        assertEquals(2, summary.uniqueSongs)
        assertEquals(listOf(60, 30, 10), listOf("phone", "desktop", "tv").map(summary::percent))
        assertEquals(60, summary.copy(totalPlayTimeMs = 0).percent("phone"))
        assertNull(rows.first().thumbnailUrl)
        assertEquals(3, rows.size)
    }

    @Test fun ranksByDeviceAndPreservesTotals() {
        assertEquals("b", rows.rankFor("desktop").single().key)
        assertEquals(listOf(500000L, 100000L), rows.rankFor("phone").map { it.playMs })
        assertEquals(600000L, rows.rankFor(null).first().playMs)
    }

    @Test fun includesDeviceWinnerBeyondFirstPage() = runBlocking {
        val result = loadDeviceRanking(summary) { offset ->
            if (offset == 0) List(100) { rows.first().copy(key = it.toString()) }
            else listOf(rows[1])
        }
        assertEquals("b", result.rankFor("desktop").single().key)
        assertEquals(20, result.rankFor(null).size)
    }

    @Test fun stopsWhenRemainingRowsCannotEnterEitherTop() = runBlocking {
        val result = loadDeviceRanking(summary) { offset ->
            check(offset == 0)
            List(100) { index ->
                when {
                    index < 20 -> rows.first()
                    index < 40 -> rows[1]
                    else -> rows.last().copy(playMs = 30000)
                }.copy(key = index.toString())
            }
        }
        assertEquals(20, result.rankFor("desktop").size)
        assertEquals(20, result.rankFor("phone").size)
    }

    @Test fun sortsByDeviceTimeInsteadOfGlobalTime() {
        val mixed = listOf(rows[0].copy(devices = mapOf("phone" to 30000L)), rows[1])
        assertEquals(listOf("b", "a"), mixed.rankFor("phone").map { it.key })
        assertEquals(emptyList<String>(), mixed.rankFor("tv").map { it.key })
    }

    @Test fun managuaEveningBelongsToLocalDay() {
        val zone = ZoneId.of("America/Managua")
        val midnight = LocalDateTime.parse("2026-12-15T00:00")
        val range = RecapPeriod.AllTime(midnight, midnight.plusDays(1)).cloudRange(zone)
        val event = midnight.plusHours(19).atZone(zone).toInstant()
        assertEquals(Instant.parse("2026-12-16T01:00:00Z"), event)
        assertEquals(Instant.parse("2026-12-15T06:00:00Z"), range.startUtc)
        assertEquals(Instant.parse("2026-12-16T06:00:00Z"), range.endUtc)
        assertTrue(event >= range.startUtc && event < range.endUtc)
        assertEquals("2026-12-15", range.from)
        assertEquals("2026-12-16", range.to)
        assertEquals("America/Managua", range.tz)
    }

    @Test fun recognizesOnlyMissingFunctions() {
        assertTrue(missingDeviceRpc("""{"code":"PGRST202"}"""))
        assertTrue(missingDeviceRpc("""{"code":"42883","message":"stats_top_by_device missing"}"""))
        assertFalse(missingDeviceRpc("""{"code":"42501"}"""))
        assertFalse(missingDeviceRpc("Not Found"))
    }

    @Test fun fallsBackToLegacyOnlyForMissingRpc() = runBlocking {
        val result = deviceRankings(summary, { _, _ -> throw MissingDeviceRpc() }, { _, _ -> rows })
        assertEquals("b", result["desktop"]?.artists?.single()?.key)
        assertEquals(500000L, result["phone"]?.songs?.first()?.playMs)
        assertEquals(600000L, result[null]?.songs?.first()?.playMs)
    }

    @Test fun serverRankingAndEmptyPeriodSkipLegacy() = runBlocking {
        val result = deviceRankings(summary, { _, label -> rows.rankFor(label) }, { _, _ -> error("legacy") })
        assertEquals("b", result["desktop"]?.songs?.single()?.key)
        val empty = deviceRankings(summary.copy(totalPlayTimeMs = 0), { _, _ -> error("remote") }, { _, _ -> error("legacy") })
        assertTrue(empty.isEmpty())
    }

    @Test fun capsLegacyPagesAndReportsLimit() = runBlocking {
        var warnings = 0
        var calls = 0
        loadDeviceRanking(summary, onLimit = { warnings++ }) { offset ->
            calls++
            List(100) { rows.first().copy(key = (offset + it).toString()) }
        }
        assertEquals(10, calls)
        assertEquals(1, warnings)
    }
}

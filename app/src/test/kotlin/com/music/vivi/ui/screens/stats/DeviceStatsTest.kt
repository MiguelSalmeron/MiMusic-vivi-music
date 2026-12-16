package com.music.vivi.ui.screens.stats

import com.music.vivi.ui.screens.wrapped.mapCloudSummary
import com.music.vivi.ui.screens.wrapped.mapCloudTop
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
        assertEquals(0, summary.copy(totalPlayTimeMs = 0).percent("phone"))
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
}

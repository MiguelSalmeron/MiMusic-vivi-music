package com.music.vivi.mimusic.stats

import com.music.vivi.mimusic.MimusicCloud
import com.music.vivi.ui.screens.wrapped.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StatsRpcTest {
    @Test fun oneFilteredSummaryAndMatchingRankings() = runBlocking {
        val dir = Files.createTempDirectory("stats-rpc").toFile()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        server.createContext("/rest/v1/rpc/") { exchange ->
            val name = exchange.requestURI.path.substringAfterLast('/')
            requests.add(name to Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject)
            val response = when (name) {
                "stats_summary" -> """{"total_ms":30001,"plays":1,"unique_songs":1,"unique_artists":1,"unique_albums":0,
                    "daily":[{"day":"2026-12-17","ms":30001}],"hourly":[{"hour":9,"ms":30001}],
                    "by_device":[{"device":"phone","ms":30001},{"device":"desktop","ms":90003}]}"""
                "stats_bounds" -> """{"first_at":"2026-12-17T15:00:00Z","last_at":"2026-12-17T15:00:00Z","plays":1}"""
                else -> """[{"key":"song","play_ms":30001,"plays":1}]"""
            }.toByteArray()
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        val store = object : MimusicCloud.Store {
            private val values = mutableMapOf<String, String>()
            override val outboxFile = dir.resolve("unused")
            override fun getString(key: String) = values[key]
            override fun putString(key: String, value: String) { values[key] = value }
            override fun remove(key: String) { values.remove(key) }
        }
        val cloud = MimusicCloud(store)
        try {
            cloud.saveConfig("http://127.0.0.1:${server.address.port}", "anon", "client")
            store.putString("tokens", Json.encodeToString(MimusicCloud.Tokens("access", "refresh", "A", 4000000000L)))
            val source = CloudRecapDataSource(cloud, "phone", true)
            val start = LocalDate.of(2026, 12, 17).atStartOfDay()
            val period = RecapPeriod.AllTime(start, start.plusDays(1))
            assertEquals(30001L, source.summary(period, true).totalPlayTimeMs)
            assertEquals(1, source.bounds()?.plays)
            assertEquals(30001L, source.fetchTop(RecapTopKind.SONG, period, 20, 0, true, true, "phone").single().playMs)
            assertEquals(listOf("stats_summary", "stats_bounds", "stats_top_by_device"), requests.map { it.first })
            for ((name, params) in requests) {
                assertEquals(JsonPrimitive("phone"), params["p_device_label"])
                assertEquals(JsonPrimitive(true), params["p_exclude_videos"])
                if (name != "stats_bounds") {
                    assertEquals(JsonPrimitive(ZoneId.systemDefault().id), params["p_tz"])
                    assertEquals(JsonPrimitive("2026-12-18"), params["p_to"])
                }
            }
        } finally {
            cloud.closeHttp()
            server.stop(0)
            dir.deleteRecursively()
        }
    }
}

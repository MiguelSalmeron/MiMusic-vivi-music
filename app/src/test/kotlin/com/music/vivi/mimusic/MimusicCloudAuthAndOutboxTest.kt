package com.music.vivi.mimusic

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MimusicCloudAuthAndOutboxTest {

    private lateinit var tempDir: File
    private lateinit var server: HttpServer
    private lateinit var store: InMemoryStore
    private lateinit var cloud: MimusicCloud
    private val clockMs = AtomicLong(1_800_000_000_000L)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private class InMemoryStore(override val outboxFile: File) : MimusicCloud.Store {
        private val map = ConcurrentHashMap<String, String>()

        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("mimusic-cloud-test").toFile()
        store = InMemoryStore(File(tempDir, MimusicCloud.OUTBOX))
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.start()
        cloud = MimusicCloud(store = store, nowMs = { clockMs.get() })
        cloud.saveConfig(
            url = "http://127.0.0.1:${server.address.port}",
            anon = "anon-key",
            googleClientId = "google-client-id",
        )
    }

    @After
    fun tearDown() {
        cloud.closeHttp()
        server.stop(0)
        tempDir.deleteRecursively()
    }

    private fun fakeJwt(sub: String, expSec: Long): String {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"$sub","exp":$expSec}""".toByteArray())
        return "$header.$payload.sig"
    }

    private fun seedTokens(access: String, refresh: String, userId: String, expiresAtSec: Long) {
        val tok = MimusicCloud.Tokens(
            accessToken = access,
            refreshToken = refresh,
            userId = userId,
            expiresAt = expiresAtSec,
        )
        store.putString("tokens", json.encodeToString(tok))
    }

    private fun HttpExchange.respond(code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(code, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    @Test
    fun concurrent401TriggersSingleFlightRefreshAndRetriesAllAuthenticatedCalls() = runBlocking(Dispatchers.IO) {
        val nowSec = clockMs.get() / 1000
        val staleJwt = fakeJwt("user-A", nowSec + 3600) // appears fresh locally (e.g., clock skew)
        val freshJwt = fakeJwt("user-A", nowSec + 7200)
        seedTokens(staleJwt, "refresh-1", "user-A", nowSec + 3600)

        val refreshCalls = AtomicInteger(0)
        val retriedEndpoints = CopyOnWriteArrayList<String>()

        server.createContext("/auth/v1/token") { ex ->
            val count = refreshCalls.incrementAndGet()
            // Hold briefly so concurrent 401 callers collide on refreshMutex.
            Thread.sleep(100)
            if (count > 1) {
                ex.respond(400, """{"error":"refresh_token_already_used"}""")
            } else {
                ex.respond(
                    200,
                    """{"access_token":"$freshJwt","refresh_token":"refresh-2","expires_in":3600,"user":{"id":"user-A"}}""",
                )
            }
        }

        fun registerAuthedEndpoint(path: String, okBody: String) {
            server.createContext(path) { ex ->
                val auth = ex.requestHeaders.getFirst("Authorization")
                if (auth != "Bearer $freshJwt") {
                    ex.respond(401, """{"message":"JWT expired"}""")
                } else {
                    retriedEndpoints += path
                    ex.respond(200, okBody)
                }
            }
        }

        registerAuthedEndpoint("/rest/v1/rpc/stats_bounds", """{"first_at":"2026-01-01T00:00:00Z","last_at":"2026-12-16T00:00:00Z","plays":10}""")
        registerAuthedEndpoint("/rest/v1/rpc/stats_summary", """{"total_ms":60000,"plays":1,"unique_songs":1}""")
        registerAuthedEndpoint("/rest/v1/rpc/stats_top", """[{"key":"v1","title":"Song","play_ms":60000,"plays":1}]""")
        registerAuthedEndpoint("/rest/v1/rpc/upsert_device_presence", "true")
        registerAuthedEndpoint("/rest/v1/rpc/request_pause", "true")
        registerAuthedEndpoint("/rest/v1/rpc/ingest_listen_events", "1")
        registerAuthedEndpoint("/rest/v1/device_presence", """[{"device_id":"d2","device_label":"PC","is_playing":false}]""")
        registerAuthedEndpoint("/rest/v1/last_session", """[{"video_id":"v1","title":"Song"}]""")

        val results = listOf(
            async { cloud.statsBounds() != null },
            async { cloud.statsSummary("2026-01-01", "2026-01-08", "UTC", false) != null },
            async { cloud.statsTop("song", "2026-01-01", "2026-01-08", "UTC", 5, 0, false) != null },
            async {
                cloud.pushPresence(
                    MimusicCloud.PresenceDraft(
                        deviceId = "d1",
                        videoId = "v1",
                        title = "Song",
                        isPlaying = true,
                        clientUpdatedAtMs = clockMs.get(),
                    ),
                )
            },
            async { cloud.requestPause("d2") },
            async { cloud.ingestListenEvents(buildJsonArray { add(buildJsonObject { put("video_id", "v1") }) }) == 1 },
            async { cloud.fetchPresence().size == 1 },
            async { cloud.fetchLastSession()?.videoId == "v1" },
        ).awaitAll()

        assertTrue("Expected all 8 calls to succeed after 401 retry: $results", results.all { it })
        assertEquals("Single-flight refresh must hit /auth/v1/token exactly once", 1, refreshCalls.get())
        assertEquals(8, retriedEndpoints.size)
        assertEquals(freshJwt, cloud.tokens()?.accessToken)
        assertEquals("refresh-2", cloud.tokens()?.refreshToken)
    }

    @Test
    fun legacyDrainPreservesSessionAndAccount() = runBlocking {
        val exp = clockMs.get() / 1000 + 3600
        seedTokens(fakeJwt("A", exp), "ref", "A", exp)
        val draft = MimusicCloud.ListenEventDraft(MimusicCloud.newEventId(), "abcdefghijk", "t", "a", 31000, clockMs.get())
        val session = MimusicCloud.PendingSession("abcdefghijk", "t", "a", 420, clientUpdatedAtMs = 9)
        store.outboxFile.writeText("""{"session":${json.encodeToString(session)},"events":[${json.encodeToString(draft)}]}""")
        cloud.prepareLegacy()
        assertEquals(session, cloud.legacy.readSession("A"))
        assertTrue(runCatching { cloud.legacy.drain("A") { error("offline") } }.isFailure)
        cloud.signOut()
        seedTokens(fakeJwt("B", exp), "ref", "B", exp)
        cloud.legacy.drain("B") { error("cross-account") }
        assertEquals(null, cloud.legacy.readSession("B"))
        assertFalse(ListenDelivery.owns(cloud.accountId(), "A"))
        assertEquals(listOf(draft), cloud.legacy.readDrafts("A"))
        seedTokens(fakeJwt("A", exp), "ref", "A", exp)
        cloud.legacy.drain("A") {
            assertEquals(draft.id, it.single().draft.id)
            MimusicCloud.IngestReceipt(1, 0, 1, 0, listOf(MimusicCloud.IngestResult(0, draft.id, "duplicate", draft.id, null, false)))
        }
        assertTrue(cloud.legacy.readDrafts("A").isEmpty())
        cloud.legacy.preserve("A", session.copy(clientUpdatedAtMs = 12))
        cloud.legacy.acknowledged("A", session)
        assertEquals(12L, cloud.legacy.readSession("A")?.clientUpdatedAtMs)
    }

    @Test
    fun unknownOwnerAndCorruptionArchived() {
        store.outboxFile.writeText("""{"events":[]}""")
        cloud.prepareLegacy()
        val exp = clockMs.get() / 1000 + 3600
        seedTokens(fakeJwt("A", exp), "ref", "A", exp)
        store.outboxFile.writeText("{")
        cloud.prepareLegacy()
        assertEquals(2, store.privateSyncDir.listFiles()!!.count { it.name.startsWith("archive-") })
        assertTrue(cloud.legacy.readDrafts("A").isEmpty())
    }

    @Test
    fun receiptConfirmsOnlyDefinitiveResults() = runBlocking {
        val seen = mutableMapOf<String, String?>()
        val results = listOf(
            MimusicCloud.IngestResult(0, "a", "inserted", "a", null, false),
            MimusicCloud.IngestResult(1, "b", "duplicate", "z", null, false),
            MimusicCloud.IngestResult(2, "c", "rejected", null, "invalid", false),
            MimusicCloud.IngestResult(3, "d", "rejected", null, "40001", false),
            MimusicCloud.IngestResult(4, "e", "rejected", null, "busy", true),
        )
        assertTrue(ListenDelivery.apply(MimusicCloud.IngestReceipt(5, 1, 1, 3, results)) { id, reason -> seen[id] = reason })
        assertEquals(mapOf("a" to null, "b" to null, "c" to "invalid"), seen)
    }

    @Test
    fun unconfirmedTransportDoesNotAcknowledge() = runBlocking {
        val exp = clockMs.get() / 1000 + 3600
        seedTokens(fakeJwt("A", exp), "ref", "A", exp)
        val code = AtomicInteger()
        val calls = AtomicInteger()
        server.createContext("/rest/v1/rpc/ingest_listen_events_v2") {
            it.requestBody.readBytes()
            calls.incrementAndGet()
            it.respond(code.get(), """{"code":"40001"}""")
        }
        val draft = MimusicCloud.ListenEventDraft(MimusicCloud.newEventId(), "abcdefghijk", "t", "a", 31000, clockMs.get())
        for (status in listOf(409, 429, 500, 503, 200)) {
            code.set(status)
            assertTrue(runCatching { cloud.ingestListenEventsV2("A", listOf(MimusicCloud.ListenUpload(draft, false))) }.isFailure)
        }
        assertTrue(calls.get() >= 5)
    }

    @Test
    fun canonicalMetadataOnly() {
        for (value in listOf(null, "", "  ", "LA12345678", "local:234", "UCshort")) {
            assertEquals(null, ListenMetadataSanitizer.artistId(value))
            assertEquals(null, ListenMetadataSanitizer.albumId(value))
        }
        val id = "UC" + "a".repeat(22)
        assertEquals(id, ListenMetadataSanitizer.artistId(" $id "))
        assertEquals("MPREabc", ListenMetadataSanitizer.albumId(" MPREabc "))
    }

    @Test
    fun drainRefreshesOnceAndKeepsOriginalUuid() = runBlocking {
        val exp = clockMs.get() / 1000 + 3600
        val fresh = fakeJwt("A", exp + 5000)
        seedTokens(fakeJwt("A", exp), "ref", "A", exp)
        val draft = MimusicCloud.ListenEventDraft(MimusicCloud.newEventId(), "abcdefghijk", "t", "a", 31000, clockMs.get())
        store.outboxFile.writeText("""{"events":[${json.encodeToString(draft)}]}""")
        cloud.prepareLegacy()
        val refresh = AtomicInteger()
        server.createContext("/auth/v1/token") {
            refresh.incrementAndGet()
            it.respond(200, """{"access_token":"$fresh","refresh_token":"next","expires_in":3600,"user":{"id":"A"}}""")
        }
        server.createContext("/rest/v1/rpc/ingest_listen_events_v2") {
            val body = it.requestBody.readBytes().decodeToString()
            when {
                draft.id !in body -> it.respond(400, "{}")
                it.requestHeaders.getFirst("Authorization") != "Bearer $fresh" -> it.respond(401, "{}")
                else -> it.respond(200, """{"received":1,"inserted":1,"duplicates":0,"rejected":0,
                    "results":[{"position":0,"id":"${draft.id}","status":"inserted","remote_id":"${draft.id}","reason":null,"retryable":false}]}""")
            }
        }
        cloud.legacy.drain("A") { cloud.ingestListenEventsV2("A", it) }
        assertEquals(1, refresh.get())
        assertTrue(cloud.legacy.readDrafts("A").isEmpty())
    }
}

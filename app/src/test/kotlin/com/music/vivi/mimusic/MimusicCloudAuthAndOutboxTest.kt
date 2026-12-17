package com.music.vivi.mimusic

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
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
import org.junit.Assert.assertNotNull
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
        @Volatile var cloudRecaps = false

        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
        override fun cloudRecapsEnabled(): Boolean = cloudRecaps
        override suspend fun disableCloudRecaps() {
            cloudRecaps = false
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
    fun signOutClearsOutboxFileAndPreventsCrossAccountUpload() = runBlocking(Dispatchers.IO) {
        val nowSec = clockMs.get() / 1000
        val jwtA = fakeJwt("user-A", nowSec + 3600)
        val jwtB = fakeJwt("user-B", nowSec + 3600)
        seedTokens(jwtA, "ref-A", "user-A", nowSec + 3600)

        val failRequests = AtomicReference(true)
        val uploadedBodies = CopyOnWriteArrayList<String>()

        server.createContext("/rest/v1/listen_events") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            if (failRequests.get()) {
                ex.respond(503, """{"error":"offline"}""")
            } else {
                uploadedBodies += body
                ex.respond(201, "")
            }
        }
        server.createContext("/rest/v1/rpc/upsert_last_session") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            if (failRequests.get()) {
                ex.respond(503, """{"error":"offline"}""")
            } else {
                uploadedBodies += body
                ex.respond(200, "true")
            }
        }

        // Offline while signed in as Account A → persisted in mimusic_outbox.json
        cloud.enqueueOrSendEvent(
            MimusicCloud.ListenEventDraft(
                id = "ev-account-a",
                videoId = "vidA",
                title = "Secret A",
                artist = "Artist A",
                playedMs = 45_000,
                listenedAtMs = clockMs.get(),
            ),
        )
        cloud.pushSession(
            MimusicCloud.PendingSession(
                videoId = "vidA",
                title = "Secret A",
                artist = "Artist A",
                positionMs = 10_000,
                clientUpdatedAtMs = clockMs.get(),
            ),
        )
        assertTrue("Outbox file must exist after offline enqueue", store.outboxFile.exists())
        assertFalse("No leftover .tmp file after atomic write", File(tempDir, "${MimusicCloud.OUTBOX}.tmp").exists())

        // Sign out must delete tokens AND outbox file
        cloud.signOut()
        assertFalse(cloud.signedIn())
        assertFalse("signOut() must remove mimusic_outbox.json", store.outboxFile.exists())

        // Sign in as Account B and flush online → nothing from Account A may be uploaded
        failRequests.set(false)
        seedTokens(jwtB, "ref-B", "user-B", nowSec + 3600)
        cloud.flush()

        assertTrue("Account B flush must not upload Account A outbox entries: $uploadedBodies", uploadedBodies.isEmpty())
    }

    @Test
    fun flushUsesAtomicWriteAndPreservesEventsEnqueuedConcurrently() = runBlocking(Dispatchers.IO) {
        val nowSec = clockMs.get() / 1000
        val jwt = fakeJwt("user-A", nowSec + 3600)
        seedTokens(jwt, "ref-A", "user-A", nowSec + 3600)

        val offline = AtomicReference(true)
        val ev1InFlight = CountDownLatch(1)
        val allowEv1Finish = CountDownLatch(1)
        val postedEventIds = CopyOnWriteArrayList<String>()

        server.createContext("/rest/v1/listen_events") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            if (offline.get()) {
                ex.respond(503, """{"error":"offline"}""")
                return@createContext
            }
            if ("\"ev-1\"" in body) {
                ev1InFlight.countDown()
                allowEv1Finish.await(3, TimeUnit.SECONDS)
                postedEventIds += "ev-1"
                ex.respond(201, "")
            } else {
                // Simulate ev-2 failing online so it stays queued in outbox while ev-1 flushes.
                ex.respond(503, """{"error":"transient"}""")
            }
        }

        // Queue ev-1 offline
        cloud.enqueueOrSendEvent(
            MimusicCloud.ListenEventDraft(
                id = "ev-1",
                videoId = "vid1",
                title = "Track 1",
                artist = "Artist 1",
                playedMs = 60_000,
                listenedAtMs = clockMs.get(),
            ),
        )
        assertTrue(store.outboxFile.exists())

        // Start flush online; pause server while handling ev-1
        offline.set(false)
        val flushJob = async { cloud.flush() }
        assertTrue("ev-1 should enter flush", ev1InFlight.await(3, TimeUnit.SECONDS))

        // Concurrently enqueue ev-2 while flush is mid-flight
        cloud.enqueueOrSendEvent(
            MimusicCloud.ListenEventDraft(
                id = "ev-2",
                videoId = "vid2",
                title = "Track 2",
                artist = "Artist 2",
                playedMs = 90_000,
                listenedAtMs = clockMs.get() + 1_000,
            ),
        )

        allowEv1Finish.countDown()
        flushJob.await()

        assertEquals(listOf("ev-1"), postedEventIds)
        assertTrue(store.outboxFile.exists())
        assertFalse("Atomic write must not leave .tmp file behind", File(tempDir, "${MimusicCloud.OUTBOX}.tmp").exists())

        val persisted = store.outboxFile.readText()
        assertNotNull(json.parseToJsonElement(persisted))
        assertFalse("Flushed ev-1 should be removed from outbox", "\"ev-1\"" in persisted)
        assertTrue("Concurrently queued ev-2 must be preserved in outbox", "\"ev-2\"" in persisted)
    }

    @Test
    fun flushRetries401OnceAndReusesRefreshedTokenAcrossAllRemainingEvents() = runBlocking(Dispatchers.IO) {
        val nowSec = clockMs.get() / 1000
        val staleJwt = fakeJwt("user-A", nowSec + 3600)
        val freshJwt = fakeJwt("user-A", nowSec + 7200)
        seedTokens(staleJwt, "ref-1", "user-A", nowSec + 3600)

        val offline = AtomicReference(true)
        val refreshCalls = AtomicInteger(0)
        val unauthorizedCalls = AtomicInteger(0)
        val uploadedCount = AtomicInteger(0)

        server.createContext("/auth/v1/token") { ex ->
            refreshCalls.incrementAndGet()
            ex.respond(
                200,
                """{"access_token":"$freshJwt","refresh_token":"ref-2","expires_in":3600,"user":{"id":"user-A"}}""",
            )
        }
        server.createContext("/rest/v1/listen_events") { ex ->
            if (offline.get()) {
                ex.respond(503, """{"error":"offline"}""")
                return@createContext
            }
            if (ex.requestHeaders.getFirst("Authorization") != "Bearer $freshJwt") {
                unauthorizedCalls.incrementAndGet()
                ex.respond(401, """{"message":"JWT expired"}""")
            } else {
                uploadedCount.incrementAndGet()
                ex.respond(201, "")
            }
        }

        // Enqueue 3 events offline
        repeat(3) { i ->
            cloud.enqueueOrSendEvent(
                MimusicCloud.ListenEventDraft(
                    id = "flush-ev-$i",
                    videoId = "vid-$i",
                    title = "Song $i",
                    artist = "Artist",
                    playedMs = 40_000,
                    listenedAtMs = clockMs.get() + i * 1_000L,
                ),
            )
        }

        // Reconnect: first event gets 401 → refreshes once → remaining 2 events use freshJwt directly.
        offline.set(false)
        cloud.flush()

        assertEquals(1, refreshCalls.get())
        assertEquals("Only the first item should see 401 before fresh token is reused", 1, unauthorizedCalls.get())
        assertEquals(3, uploadedCount.get())
    }
}

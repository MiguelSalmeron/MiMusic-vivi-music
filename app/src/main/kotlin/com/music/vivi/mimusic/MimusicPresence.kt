package com.music.vivi.mimusic

import android.content.Context
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

/**
 * Live device_presence: upserts, Realtime listen, and the in-app card state.
 * Spec: mimusic-presencia-en-vivo.md
 */
object MimusicPresence {
    private const val TAG = "MIMUSIC"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val rows = AtomicReference<List<MimusicCloud.DevicePresence>>(emptyList())
    private val _card = MutableStateFlow<MimusicCloud.DevicePresence?>(null)
    val cardFlow: StateFlow<MimusicCloud.DevicePresence?> = _card.asStateFlow()
    val card: MimusicCloud.DevicePresence? get() = _card.value

    private val dismissed = ConcurrentHashMap.newKeySet<String>()
    private val lastLocalPlayMs = AtomicLong(0)
    private val lastPushMs = AtomicLong(0)
    private val realtimeStarted = AtomicBoolean(false)
    private var wsJob: Job? = null
    private var socket: WebSocket? = null
    private var pauseCallback: (() -> Unit)? = null

    private val FLEXIBLE_OFFSET_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
        .append(DateTimeFormatter.ISO_LOCAL_DATE)
        .optionalStart().appendLiteral('T').optionalEnd()
        .optionalStart().appendLiteral(' ').optionalEnd()
        .append(DateTimeFormatter.ISO_LOCAL_TIME)
        .appendPattern("[XXX][XX][X]")
        .toFormatter()

    fun setPauseHandler(handler: (() -> Unit)?) {
        pauseCallback = handler
    }

    fun markLocalPlay() {
        lastLocalPlayMs.set(System.currentTimeMillis())
    }

    fun dismiss() {
        card?.let { dismissed += key(it) }
        _card.value = null
    }

    fun isLive(p: MimusicCloud.DevicePresence, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!p.isPlaying) return false
        val updated = parseInstantMs(p.updatedAt) ?: return false
        return nowMs - updated < 45_000
    }

    /** Stops Realtime and clears all cached remote presence state on sign-out. */
    fun reset() {
        stopRealtime()
        rows.set(emptyList())
        dismissed.clear()
        _card.value = null
        lastLocalPlayMs.set(0)
        lastPushMs.set(0)
    }

    fun pullAndStart(context: Context) {
        val c = MimusicSync.cloud(context)
        if (!c.signedIn()) return
        scope.launch {
            val list = c.fetchPresence()
            rows.set(list)
            recomputeCard(c.deviceId())
            Timber.tag(TAG).i(
                "device_id=%s label=%s pull_presence rows=%d",
                c.deviceId(),
                MimusicCloud.DEVICE_LABEL,
                list.size,
            )
        }
        startRealtime(context)
    }

    fun startRealtime(context: Context) {
        if (!realtimeStarted.compareAndSet(false, true)) return
        wsJob?.cancel()
        wsJob = scope.launch {
            var backoff = 1_000L
            while (isActive) {
                val c = MimusicSync.cloud(context)
                if (!c.signedIn()) {
                    delay(5.seconds)
                    continue
                }
                val ok = connectOnce(c)
                if (ok) backoff = 1_000L else {
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(30_000L)
                }
            }
        }
    }

    fun stopRealtime() {
        realtimeStarted.set(false)
        wsJob?.cancel()
        wsJob = null
        socket?.close(1000, "stop")
        socket = null
    }

    fun push(
        context: Context,
        videoId: String?,
        title: String?,
        artist: String?,
        positionMs: Long,
        durationMs: Long?,
        isPlaying: Boolean,
        playlistKey: String?,
        force: Boolean,
    ) {
        val c = MimusicSync.cloud(context)
        if (!c.signedIn()) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPushMs.get() < 15_000L) return
        if (!force && !isPlaying) return
        lastPushMs.set(now)
        val (ctxType, ctxId) = playlistContext(playlistKey)
        scope.launch {
            c.pushPresence(
                MimusicCloud.PresenceDraft(
                    deviceId = c.deviceId(),
                    deviceLabel = MimusicCloud.DEVICE_LABEL,
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    positionMs = positionMs.toInt().coerceAtLeast(0),
                    durationMs = durationMs?.toInt()?.takeIf { it > 0 },
                    isPlaying = isPlaying,
                    contextType = ctxType,
                    contextId = ctxId,
                    clientUpdatedAtMs = now,
                ),
            )
        }
    }

    fun listenHere(
        context: Context,
        onPlay: (videoId: String, title: String, artist: String, positionMs: Long, durationMs: Long?) -> Unit,
    ) {
        val p = card ?: return
        dismiss()
        val videoId = p.videoId?.takeIf { it.isNotBlank() } ?: return
        val at = computeListenHerePositionMs(p)
        onPlay(videoId, p.title.orEmpty(), p.artist.orEmpty(), at, p.durationMs?.toLong())
        markLocalPlay()
        scope.launch {
            MimusicSync.cloud(context).requestPause(p.deviceId)
        }
    }

    internal fun computeListenHerePositionMs(
        p: MimusicCloud.DevicePresence,
        nowMs: Long = System.currentTimeMillis(),
    ): Long {
        var at = p.positionMs.toLong().coerceAtLeast(0)
        if (isLive(p, nowMs)) {
            val client = parseInstantMs(p.clientUpdatedAt)
            if (client != null) {
                at += (nowMs - client).coerceAtLeast(0)
            }
        }
        p.durationMs?.takeIf { it > 0 }?.let { at = at.coerceAtMost(it.toLong()) }
        return at
    }

    private fun key(p: MimusicCloud.DevicePresence) =
        "${p.deviceId}|${p.videoId.orEmpty()}|${p.clientUpdatedAt}"

    private fun recomputeCard(myId: String) {
        val others = rows.get().filter { it.deviceId != myId && !it.videoId.isNullOrBlank() }
        // Obey pause on our row.
        rows.get().find { it.deviceId == myId }?.pauseRequestedAt?.let { req ->
            val reqMs = parseInstantMs(req)
            if (reqMs != null && reqMs > lastLocalPlayMs.get()) {
                Timber.tag(TAG).i("request_pause received; pausing local playback")
                pauseCallback?.invoke()
            }
        }
        val pick = others
            .filter { key(it) !in dismissed }
            .maxWithOrNull(
                compareBy<MimusicCloud.DevicePresence> { isLive(it) }
                    .thenBy { parseInstantMs(it.updatedAt) ?: 0L },
            )
        _card.value = pick
    }

    private fun upsertRow(row: MimusicCloud.DevicePresence, myId: String) {
        val cur = rows.get().toMutableList()
        val i = cur.indexOfFirst { it.deviceId == row.deviceId }
        if (i >= 0) cur[i] = row else cur += row
        rows.set(cur)
        recomputeCard(myId)
    }

    private suspend fun connectOnce(c: MimusicCloud): Boolean {
        val urlBase = c.supabaseUrl() ?: return false
        val anon = c.anonKey() ?: return false
        val access = c.accessTokenForRealtime() ?: return false
        val host = urlBase.removePrefix("https://").removePrefix("http://").trimEnd('/')
        val wsUrl = "wss://$host/realtime/v1/websocket?apikey=${encode(anon)}&vsn=1.0.0"
        val client = OkHttpClient.Builder().build()
        val req = Request.Builder().url(wsUrl).build()
        val myId = c.deviceId()
        val joined = AtomicBoolean(false)
        val closed = AtomicBoolean(false)
        val latch = kotlinx.coroutines.CompletableDeferred<Boolean>()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val join = buildJsonObject {
                    put("topic", "realtime:mimusic-device-presence")
                    put("event", "phx_join")
                    put("ref", "1")
                    put("join_ref", "1")
                    putJsonObject("payload") {
                        putJsonObject("config") {
                            putJsonObject("broadcast") {
                                put("ack", false)
                                put("self", false)
                            }
                            putJsonObject("presence") {
                                put("key", "")
                                put("enabled", false)
                            }
                            putJsonArray("postgres_changes") {
                                add(buildJsonObject {
                                    put("event", "*")
                                    put("schema", "public")
                                    put("table", "device_presence")
                                })
                            }
                            put("private", false)
                        }
                        put("access_token", access)
                    }
                }
                webSocket.send(join.toString())
                joined.set(true)
                Timber.tag(TAG).i("realtime joined table=device_presence")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleMessage(text, myId)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Timber.tag(TAG).i("realtime closing code=%d", code)
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Timber.tag(TAG).i("realtime disconnected")
                closed.set(true)
                if (!latch.isCompleted) latch.complete(false)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Timber.tag(TAG).w(t, "realtime failure")
                closed.set(true)
                if (!latch.isCompleted) latch.complete(false)
            }
        }

        val ws = client.newWebSocket(req, listener)
        socket = ws
        try {
            // Heartbeat loop until closed or cancelled.
            var ref = 2
            while (!closed.get()) {
                delay(25.seconds)
                if (closed.get()) break
                val hb = buildJsonObject {
                    put("topic", "phoenix")
                    put("event", "heartbeat")
                    putJsonObject("payload") {}
                    put("ref", (ref++).toString())
                }
                if (!ws.send(hb.toString())) break
            }
        } finally {
            ws.close(1000, "stop")
            if (socket === ws) socket = null
        }
        return joined.get()
    }

    private fun handleMessage(text: String, myId: String) {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
        if (root["event"]?.jsonPrimitive?.contentOrNull != "postgres_changes") return
        val payload = root["payload"]?.jsonObject ?: return
        val data = payload["data"]?.jsonObject ?: payload
        val record = data["record"]?.jsonObject
            ?: data["new"]?.jsonObject
            ?: return
        val row = runCatching {
            json.decodeFromJsonElement<MimusicCloud.DevicePresence>(record)
        }.getOrNull() ?: run {
            Timber.tag(TAG).w("realtime event: could not parse device_presence row")
            return
        }
        Timber.tag(TAG).i(
            "realtime event device_id=%s label=%s playing=%s video=%s pause_req=%s",
            row.deviceId,
            row.deviceLabel,
            row.isPlaying,
            row.videoId,
            row.pauseRequestedAt != null,
        )
        upsertRow(row, myId)
    }

    /**
     * Parses RFC 3339 / Postgres `timestamptz` strings (`+00:00`, `-06:00`, `Z`, `+00`, with or
     * without fractional seconds) compatibly across Android API 26–33 where `Instant.parse`
     * rejects explicit offsets like `+00:00`.
     */
    internal fun parseInstantMs(s: String): Long? {
        val trimmed = s.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
        }.recoverCatching {
            OffsetDateTime.parse(trimmed, FLEXIBLE_OFFSET_FORMATTER).toInstant().toEpochMilli()
        }.recoverCatching {
            Instant.parse(trimmed).toEpochMilli()
        }.getOrNull()
    }

    private fun encode(s: String): String = java.net.URLEncoder.encode(s, Charsets.UTF_8.name())

    private fun playlistContext(playlistKey: String?): Pair<String?, String?> {
        val ctxType = when {
            playlistKey == null -> null
            playlistKey.startsWith("remote:") -> "playlist"
            playlistKey.startsWith("local:") -> "playlist"
            else -> null
        }
        val ctxId = playlistKey?.substringAfter(':', missingDelimiterValue = playlistKey)
        return ctxType to ctxId
    }
}

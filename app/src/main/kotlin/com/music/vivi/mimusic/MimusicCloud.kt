package com.music.vivi.mimusic

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.datastore.preferences.core.edit
import com.music.vivi.constants.CloudRecapsKey
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import timber.log.Timber

/**
 * MIMUSIC Fase 1 cloud client (Supabase REST). YouTube cookies never leave the device.
 */
class MimusicCloud(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val http = HttpClient(OkHttp) {
        install(ContentNegotiation) { json(json) }
    }
    private val mutex = Mutex()
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val outboxFile get() = File(context.filesDir, OUTBOX)

    data class Config(
        val supabaseUrl: String,
        val anonKey: String,
        val googleClientId: String,
    )

    @Serializable
    data class Tokens(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String = "",
        @SerialName("user_id") val userId: String? = null,
        /** Unix seconds when access_token expires; null → derive from JWT `exp` when present. */
        @SerialName("expires_at") val expiresAt: Long? = null,
    )

    @Serializable
    data class PendingSession(
        val videoId: String,
        val title: String,
        val artist: String,
        val positionMs: Int,
        val durationMs: Int? = null,
        val contextType: String? = null,
        val contextId: String? = null,
        val deviceLabel: String = "phone",
        val clientUpdatedAtMs: Long,
    )

    @Serializable
    data class ListenEventDraft(
        val id: String,
        val videoId: String,
        val title: String,
        val artist: String,
        val playedMs: Int,
        val listenedAtMs: Long,
        val contextType: String? = null,
        val contextId: String? = null,
        val deviceLabel: String = "phone",
        /** Present when cloudRecaps is on; defaults keep old outbox JSON deserializable. */
        val deviceId: String? = null,
        val artistId: String? = null,
        val albumId: String? = null,
        val albumTitle: String? = null,
        val thumbnailUrl: String? = null,
        val contextName: String? = null,
        val isVideo: Boolean = false,
    )

    /** Permanent insert failure (e.g. unknown column before migration); do not re-queue. */
    class PermanentListenInsertException(message: String) : Exception(message)

    @Serializable
    data class LastSession(
        @SerialName("user_id") val userId: String = "",
        @SerialName("video_id") val videoId: String,
        val title: String,
        val artist: String = "",
        @SerialName("position_ms") val positionMs: Int = 0,
        @SerialName("duration_ms") val durationMs: Int? = null,
        @SerialName("context_type") val contextType: String? = null,
        @SerialName("context_id") val contextId: String? = null,
        @SerialName("device_label") val deviceLabel: String = "",
        @SerialName("client_updated_at") val clientUpdatedAt: String = "",
        @SerialName("updated_at") val updatedAt: String = "",
    )

    @Serializable
    data class DevicePresence(
        @SerialName("user_id") val userId: String = "",
        @SerialName("device_id") val deviceId: String = "",
        @SerialName("device_label") val deviceLabel: String = "",
        @SerialName("video_id") val videoId: String? = null,
        val title: String? = null,
        val artist: String? = null,
        @SerialName("position_ms") val positionMs: Int = 0,
        @SerialName("duration_ms") val durationMs: Int? = null,
        @SerialName("is_playing") val isPlaying: Boolean = false,
        @SerialName("context_type") val contextType: String? = null,
        @SerialName("context_id") val contextId: String? = null,
        @SerialName("client_updated_at") val clientUpdatedAt: String = "",
        @SerialName("pause_requested_at") val pauseRequestedAt: String? = null,
        @SerialName("updated_at") val updatedAt: String = "",
    )

    @Serializable
    data class PresenceDraft(
        val deviceId: String,
        val deviceLabel: String = DEVICE_LABEL,
        val videoId: String? = null,
        val title: String? = null,
        val artist: String? = null,
        val positionMs: Int = 0,
        val durationMs: Int? = null,
        val isPlaying: Boolean = false,
        val contextType: String? = null,
        val contextId: String? = null,
        val clientUpdatedAtMs: Long,
    )

    @Serializable
    private data class Outbox(
        val session: PendingSession? = null,
        val events: List<ListenEventDraft> = emptyList(),
    )

    fun config(): Config? {
        val url = prefs.getString(KEY_URL, null)?.trim()?.trimEnd('/') ?: return null
        val anon = prefs.getString(KEY_ANON, null)?.trim().orEmpty()
        if (url.isEmpty() || anon.isEmpty()) return null
        return Config(url, anon, prefs.getString(KEY_GOOGLE, "")!!.trim())
    }

    fun saveConfig(url: String, anon: String, googleClientId: String) {
        prefs.edit()
            .putString(KEY_URL, url.trim().trimEnd('/'))
            .putString(KEY_ANON, anon.trim())
            .putString(KEY_GOOGLE, googleClientId.trim())
            .apply()
    }

    fun tokens(): Tokens? {
        val raw = prefs.getString(KEY_TOKENS, null) ?: return null
        return runCatching { json.decodeFromString<Tokens>(raw) }.getOrNull()
    }

    fun signedIn(): Boolean = tokens() != null

    fun deviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        Timber.tag(TAG).i("device_id created=%s label=%s", id, DEVICE_LABEL)
        return id
    }

    fun signOut() {
        prefs.edit().remove(KEY_TOKENS).apply()
    }

    suspend fun completeGoogleIdToken(idToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cfg = config() ?: error("MIMUSIC config missing")
            val body = buildJsonObject {
                put("provider", "google")
                put("id_token", idToken)
                if (cfg.googleClientId.isNotEmpty()) put("client_id", cfg.googleClientId)
            }
            val res = http.post("${cfg.supabaseUrl}/auth/v1/token?grant_type=id_token") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer ${cfg.anonKey}")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val text = res.bodyAsText()
            if (!res.status.isSuccess()) error("auth ${res.status}: $text")
            storeTokenResponse(text)
            Timber.tag(TAG).i("signed in; flushing outbox")
            flushUnlocked()
        }
    }

    suspend fun pushSession(session: PendingSession): Boolean = mutex.withLock {
        val cfg = config()
        if (cfg == null || tokens() == null) {
            Timber.tag(TAG).w("session push queued (not signed in or config missing)")
            queueSession(session)
            return false
        }
        return runCatching {
            val access = ensureFreshAccess(cfg)
            val accepted = rpcUpsert(cfg, access, session)
            if (!accepted) dropSessionIfNotNewer(session)
            else Timber.tag(TAG).d("session upsert ok video=%s pos=%d", session.videoId, session.positionMs)
            accepted
        }.getOrElse {
            Timber.tag(TAG).w(it, "session push failed; queued")
            queueSession(session)
            false
        }
    }

    suspend fun enqueueOrSendEvent(draft: ListenEventDraft): Unit {
        mutex.withLock {
            val cfg = config()
            if (cfg == null || tokens() == null) {
                Timber.tag(TAG).w("event queued (not signed in)")
                queueEvent(draft)
                return
            }
            runCatching {
                val access = ensureFreshAccess(cfg)
                insertEvent(cfg, access, draft)
                Timber.tag(TAG).d("listen_event ok id=%s playedMs=%d", draft.id, draft.playedMs)
            }.onFailure {
                if (it is PermanentListenInsertException) {
                    Timber.tag(TAG).e(it, "listen_event permanent failure; not queued")
                } else {
                    Timber.tag(TAG).w(it, "event push failed; queued")
                    queueEvent(draft)
                }
            }
        }
    }

    suspend fun flush(): Unit = mutex.withLock { flushUnlocked() }

    private suspend fun flushUnlocked() {
        val cfg = config() ?: run {
            Timber.tag(TAG).w("flush skipped: no config")
            return
        }
        if (tokens() == null) {
            Timber.tag(TAG).w("flush skipped: not signed in")
            return
        }
        val access = runCatching { ensureFreshAccess(cfg) }.getOrElse {
            Timber.tag(TAG).w(it, "flush aborted: cannot refresh token")
            return
        }
        val box = readOutbox()
        Timber.tag(TAG).i(
            "flush start session=%s events=%d",
            box.session != null,
            box.events.size,
        )
        var session = box.session
        session?.let { s ->
            runCatching { rpcUpsert(cfg, access, s) }
                .onSuccess {
                    session = null
                    Timber.tag(TAG).i("flush session ok")
                }
                .onFailure { Timber.tag(TAG).w(it, "flush session failed") }
        }
        val kept = mutableListOf<ListenEventDraft>()
        for (ev in box.events) {
            runCatching { insertEvent(cfg, access, ev) }
                .onFailure {
                    if (it is PermanentListenInsertException) {
                        Timber.tag(TAG).e(it, "flush event permanent failure id=%s; dropping", ev.id)
                    } else {
                        Timber.tag(TAG).w(it, "flush event failed id=%s", ev.id)
                        kept += ev
                    }
                }
        }
        writeOutbox(Outbox(session = session, events = kept))
    }

    suspend fun fetchLastSession(): LastSession? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cfg = config() ?: return@withLock null
            if (tokens() == null) return@withLock null
            runCatching {
                val access = ensureFreshAccess(cfg)
                val res = http.get("${cfg.supabaseUrl}/rest/v1/last_session?select=*&limit=1") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $access")
                }
                val text = res.bodyAsText()
                if (!res.status.isSuccess()) error("fetch last_session ${res.status}: $text")
                val arr = json.parseToJsonElement(text) as? JsonArray ?: return@runCatching null
                if (arr.isEmpty()) null else json.decodeFromJsonElement<LastSession>(arr.first())
            }.onFailure { Timber.tag(TAG).w(it, "fetchLastSession failed") }.getOrNull()
        }
    }

    /** Refresh when JWT is within 60s of expiry (or already expired). */
    private suspend fun ensureFreshAccess(cfg: Config): String {
        val tok = tokens() ?: error("not signed in")
        val exp = tok.expiresAt ?: jwtExp(tok.accessToken)
        val now = System.currentTimeMillis() / 1000
        if (exp == null || exp > now + 60) {
            return tok.accessToken
        }
        if (tok.refreshToken.isEmpty()) {
            Timber.tag(TAG).e("access token expired and no refresh_token; sign in again")
            error("token expired; re-sign in")
        }
        Timber.tag(TAG).i("refreshing access token (exp=%s now=%s)", exp, now)
        refreshNow(cfg, tok.refreshToken)
        return tokens()?.accessToken ?: error("refresh cleared tokens")
    }

    private suspend fun refreshNow(cfg: Config, refresh: String) {
        val body = buildJsonObject { put("refresh_token", refresh) }
        val res = http.post("${cfg.supabaseUrl}/auth/v1/token?grant_type=refresh_token") {
            header("apikey", cfg.anonKey)
            header("Authorization", "Bearer ${cfg.anonKey}")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val text = res.bodyAsText()
        if (!res.status.isSuccess()) {
            Timber.tag(TAG).e("refresh failed status=%s", res.status)
            error("refresh ${res.status}: $text")
        }
        storeTokenResponse(text, previousRefresh = refresh)
        Timber.tag(TAG).i("token refreshed")
    }

    private fun storeTokenResponse(text: String, previousRefresh: String? = null) {
        val obj = json.parseToJsonElement(text) as JsonObject
        val access = obj["access_token"]!!.jsonPrimitive.content
        val refresh = obj["refresh_token"]?.jsonPrimitive?.content
            ?.takeIf { it.isNotEmpty() }
            ?: previousRefresh.orEmpty()
        val userId = (obj["user"] as? JsonObject)?.get("id")?.jsonPrimitive?.content
            ?: jwtSub(access)
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.content?.toLongOrNull()
        val expiresAt = expiresIn?.let { (System.currentTimeMillis() / 1000) + it }
            ?: jwtExp(access)
        prefs.edit()
            .putString(KEY_TOKENS, json.encodeToString(Tokens(access, refresh, userId, expiresAt)))
            .apply()
        if (refresh.isEmpty()) {
            Timber.tag(TAG).w("session stored without refresh_token")
        }
    }

    private suspend fun rpcUpsert(cfg: Config, access: String, s: PendingSession): Boolean {
        val body = buildJsonObject {
            put("p_video_id", s.videoId)
            put("p_title", s.title)
            put("p_artist", s.artist)
            put("p_position_ms", s.positionMs)
            put("p_duration_ms", s.durationMs?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_context_type", s.contextType?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_context_id", s.contextId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_device_label", s.deviceLabel)
            put("p_client_updated_at", Instant.ofEpochMilli(s.clientUpdatedAtMs).toString())
        }
        suspend fun once(token: String) = http.post("${cfg.supabaseUrl}/rest/v1/rpc/upsert_last_session") {
            header("apikey", cfg.anonKey)
            header("Authorization", "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        var res = once(access)
        var text = res.bodyAsText()
        if (res.status == HttpStatusCode.Unauthorized) {
            Timber.tag(TAG).w("upsert_last_session 401; refreshing and retrying")
            val refresh = tokens()?.refreshToken.orEmpty()
            if (refresh.isEmpty()) error("rpc 401: $text")
            refreshNow(cfg, refresh)
            res = once(tokens()?.accessToken ?: error("no access after refresh"))
            text = res.bodyAsText()
        }
        if (!res.status.isSuccess()) {
            Timber.tag(TAG).e("upsert_last_session status=%s", res.status)
            error("rpc ${res.status}: $text")
        }
        return text.trim() == "true"
    }

    private suspend fun insertEvent(cfg: Config, access: String, d: ListenEventDraft) {
        val userId = jwtSub(access) ?: error("no sub in JWT")
        val includeMeta = cloudRecapsEnabled()

        suspend fun postOnce(token: String, withMeta: Boolean): Pair<HttpStatusCode, String> {
            val row = buildListenEventRow(userId, d, withMeta)
            var res = http.post("${cfg.supabaseUrl}/rest/v1/listen_events") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $token")
                header("Prefer", "resolution=ignore-duplicates,return=minimal")
                contentType(ContentType.Application.Json)
                setBody(listOf(row))
            }
            var text = res.bodyAsText()
            if (res.status == HttpStatusCode.Unauthorized) {
                Timber.tag(TAG).w("listen_events 401; refreshing and retrying")
                val refresh = tokens()?.refreshToken.orEmpty()
                if (refresh.isEmpty()) error("insert 401: $text")
                refreshNow(cfg, refresh)
                res = http.post("${cfg.supabaseUrl}/rest/v1/listen_events") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer ${tokens()?.accessToken ?: error("no access after refresh")}")
                    header("Prefer", "resolution=ignore-duplicates,return=minimal")
                    contentType(ContentType.Application.Json)
                    setBody(listOf(row))
                }
                text = res.bodyAsText()
            }
            return res.status to text
        }

        var token = access
        val (status, text) = postOnce(token, includeMeta)
        if (status == HttpStatusCode.Conflict || status.isSuccess()) {
            return
        }
        // Flag on + schema still old: retry once with legacy JSON, then disable cloudRecaps.
        if (includeMeta && status == HttpStatusCode.BadRequest && isUnknownColumnError(text)) {
            Timber.tag(TAG).e(
                "listen_events unknown column; retrying once without new fields: %s",
                text.take(200),
            )
            token = tokens()?.accessToken ?: access
            val (retryStatus, retryText) = postOnce(token, withMeta = false)
            if (retryStatus == HttpStatusCode.Conflict || retryStatus.isSuccess()) {
                Timber.tag(TAG).i("schema viejo, desactivo cloudRecaps")
                disableCloudRecaps()
                return
            }
            Timber.tag(TAG).e("listen_events legacy retry failed status=%s", retryStatus)
            error("insert ${retryStatus}: $retryText")
        }
        if (status == HttpStatusCode.BadRequest && isUnknownColumnError(text)) {
            Timber.tag(TAG).e("listen_events unknown column: %s", text.take(200))
            throw PermanentListenInsertException("unknown column: ${text.take(120)}")
        }
        Timber.tag(TAG).e("listen_events status=%s", status)
        error("insert $status: $text")
    }

    fun cloudRecapsEnabled(): Boolean =
        context.dataStore.get(CloudRecapsKey, false)

    private suspend fun disableCloudRecaps() {
        context.dataStore.edit { prefs -> prefs[CloudRecapsKey] = false }
    }

    private fun isUnknownColumnError(body: String): Boolean {
        val lower = body.lowercase()
        return "column" in lower && (
            "does not exist" in lower ||
                "could not find" in lower ||
                "unknown" in lower ||
                "schema cache" in lower
            )
    }

    suspend fun pushPresence(draft: PresenceDraft): Boolean = mutex.withLock {
        val cfg = config() ?: return false
        if (tokens() == null) return false
        return runCatching {
            val access = ensureFreshAccess(cfg)
            val body = buildJsonObject {
                put("p_device_id", draft.deviceId.ifEmpty { deviceId() })
                put("p_device_label", draft.deviceLabel)
                put("p_video_id", draft.videoId?.let { JsonPrimitive(it) } ?: JsonNull)
                put("p_title", draft.title?.let { JsonPrimitive(it) } ?: JsonNull)
                put("p_artist", draft.artist?.let { JsonPrimitive(it) } ?: JsonNull)
                put("p_position_ms", draft.positionMs)
                put("p_duration_ms", draft.durationMs?.let { JsonPrimitive(it) } ?: JsonNull)
                put("p_is_playing", draft.isPlaying)
                put("p_context_type", draft.contextType?.let { JsonPrimitive(it) } ?: JsonNull)
                put("p_context_id", draft.contextId?.let { JsonPrimitive(it) } ?: JsonNull)
                put("p_client_updated_at", Instant.ofEpochMilli(draft.clientUpdatedAtMs).toString())
            }
            val res = http.post("${cfg.supabaseUrl}/rest/v1/rpc/upsert_device_presence") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val text = res.bodyAsText()
            if (!res.status.isSuccess()) {
                Timber.tag(TAG).e("upsert_device_presence status=%s", res.status)
                error("presence ${res.status}: $text")
            }
            val accepted = text.trim() == "true"
            Timber.tag(TAG).i(
                "upsert_device_presence accepted=%s device_id=%s playing=%s video=%s pos=%d",
                accepted,
                draft.deviceId.ifEmpty { deviceId() },
                draft.isPlaying,
                draft.videoId,
                draft.positionMs,
            )
            accepted
        }.getOrElse {
            Timber.tag(TAG).w(it, "upsert_device_presence failed")
            false
        }
    }

    suspend fun fetchPresence(): List<DevicePresence> = mutex.withLock {
        val cfg = config() ?: return emptyList()
        if (tokens() == null) return emptyList()
        runCatching {
            val access = ensureFreshAccess(cfg)
            val res = http.get("${cfg.supabaseUrl}/rest/v1/device_presence?select=*") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $access")
            }
            val text = res.bodyAsText()
            if (!res.status.isSuccess()) error("fetch presence ${res.status}: $text")
            val arr = json.parseToJsonElement(text) as? JsonArray ?: return@runCatching emptyList()
            arr.map { json.decodeFromJsonElement<DevicePresence>(it) }
        }.onFailure { Timber.tag(TAG).w(it, "fetchPresence failed") }.getOrDefault(emptyList())
    }

    suspend fun requestPause(otherDeviceId: String): Boolean = mutex.withLock {
        val cfg = config() ?: return false
        if (tokens() == null) return false
        runCatching {
            val access = ensureFreshAccess(cfg)
            val body = buildJsonObject { put("p_device_id", otherDeviceId) }
            val res = http.post("${cfg.supabaseUrl}/rest/v1/rpc/request_pause") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val text = res.bodyAsText()
            if (!res.status.isSuccess()) error("request_pause ${res.status}: $text")
            val accepted = text.trim() == "true"
            Timber.tag(TAG).i("request_pause sent target_device_id=%s accepted=%s", otherDeviceId, accepted)
            accepted
        }.onFailure { Timber.tag(TAG).w(it, "request_pause failed") }.getOrDefault(false)
    }

    /**
     * Batch ingest for backfill. [events] JSON array items use snake_case keys matching the RPC.
     * Returns number of newly inserted rows.
     */
    suspend fun ingestListenEvents(events: kotlinx.serialization.json.JsonArray): Int = mutex.withLock {
        val cfg = config() ?: error("no config")
        if (tokens() == null) error("not signed in")
        val access = ensureFreshAccess(cfg)
        val body = buildJsonObject { put("p_events", events) }
        val res = http.post("${cfg.supabaseUrl}/rest/v1/rpc/ingest_listen_events") {
            header("apikey", cfg.anonKey)
            header("Authorization", "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val text = res.bodyAsText()
        if (!res.status.isSuccess()) {
            if (res.status == HttpStatusCode.BadRequest && isUnknownColumnError(text)) {
                throw PermanentListenInsertException("ingest unknown column: ${text.take(120)}")
            }
            error("ingest_listen_events ${res.status}: $text")
        }
        text.trim().toIntOrNull() ?: 0
    }

    suspend fun statsBounds(): JsonObject? = mutex.withLock {
        val cfg = config() ?: return null
        if (tokens() == null) return null
        runCatching {
            val access = ensureFreshAccess(cfg)
            val res = http.post("${cfg.supabaseUrl}/rest/v1/rpc/stats_bounds") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { })
            }
            val text = res.bodyAsText()
            if (!res.status.isSuccess()) error("stats_bounds ${res.status}: $text")
            json.parseToJsonElement(text) as? JsonObject
        }.onFailure { Timber.tag(TAG).w(it, "stats_bounds failed") }.getOrNull()
    }

    suspend fun statsSummary(
        fromDate: String,
        toDate: String,
        tz: String,
        excludeVideos: Boolean,
    ): JsonObject? = mutex.withLock {
        val cfg = config() ?: return null
        if (tokens() == null) return null
        runCatching {
            val access = ensureFreshAccess(cfg)
            val body = buildJsonObject {
                put("p_from", fromDate)
                put("p_to", toDate)
                put("p_tz", tz)
                put("p_exclude_videos", excludeVideos)
            }
            val res = http.post("${cfg.supabaseUrl}/rest/v1/rpc/stats_summary") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val text = res.bodyAsText()
            if (!res.status.isSuccess()) error("stats_summary ${res.status}: $text")
            json.parseToJsonElement(text) as? JsonObject
        }.onFailure { Timber.tag(TAG).w(it, "stats_summary failed") }.getOrNull()
    }

    suspend fun statsTop(
        kind: String,
        fromDate: String,
        toDate: String,
        tz: String,
        limit: Int,
        offset: Int,
        excludeVideos: Boolean,
        useDeviceRpc: Boolean = false,
        deviceLabel: String? = null,
    ): JsonArray? = mutex.withLock {
        val cfg = config() ?: return null
        if (tokens() == null) return null
        val rpc = if (useDeviceRpc) "stats_top_by_device" else "stats_top"
        try {
            val access = ensureFreshAccess(cfg)
            val body = buildJsonObject {
                if (useDeviceRpc) put("p_device_label", deviceLabel?.let { JsonPrimitive(it) } ?: JsonNull)
                put("p_kind", kind)
                put("p_from", fromDate)
                put("p_to", toDate)
                put("p_tz", tz)
                put("p_limit", limit)
                put("p_offset", offset)
                put("p_exclude_videos", excludeVideos)
            }
            val res = http.post("${cfg.supabaseUrl}/rest/v1/rpc/$rpc") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val text = res.bodyAsText()
            if (!res.status.isSuccess()) {
                if (useDeviceRpc && missingDeviceRpc(text)) throw MissingDeviceRpc()
                error("$rpc ${res.status}")
            }
            json.parseToJsonElement(text) as? JsonArray
        } catch (e: MissingDeviceRpc) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "$rpc failed")
            null
        }
    }

    /** Fresh access token for Realtime (caller must not log it). */
    suspend fun accessTokenForRealtime(): String? = mutex.withLock {
        val cfg = config() ?: return null
        if (tokens() == null) return null
        runCatching { ensureFreshAccess(cfg) }.getOrNull()
    }

    fun anonKey(): String? = config()?.anonKey
    fun supabaseUrl(): String? = config()?.supabaseUrl

    private fun queueSession(s: PendingSession) {
        val box = readOutbox()
        val next = when {
            box.session != null && box.session.clientUpdatedAtMs > s.clientUpdatedAtMs -> box
            else -> box.copy(session = s)
        }
        writeOutbox(next)
    }

    private fun dropSessionIfNotNewer(s: PendingSession) {
        val box = readOutbox()
        if (box.session?.clientUpdatedAtMs == s.clientUpdatedAtMs) {
            writeOutbox(box.copy(session = null))
        }
    }

    private fun queueEvent(d: ListenEventDraft) {
        val box = readOutbox()
        if (box.events.any { it.id == d.id }) return
        writeOutbox(box.copy(events = (box.events + d).takeLast(2000)))
    }

    private fun readOutbox(): Outbox =
        runCatching { json.decodeFromString<Outbox>(outboxFile.readText()) }.getOrDefault(Outbox())

    private fun writeOutbox(o: Outbox) {
        outboxFile.writeText(json.encodeToString(o))
    }

    companion object {
        private const val TAG = "MIMUSIC"
        private const val PREFS = "mimusic_cloud"
        private const val OUTBOX = "mimusic_outbox.json"
        private const val KEY_URL = "url"
        private const val KEY_ANON = "anon"
        private const val KEY_GOOGLE = "google_client"
        private const val KEY_TOKENS = "tokens"
        private const val KEY_DEVICE_ID = "device_id"
        const val DEVICE_LABEL = "Cel"

        /** Columns present only when cloudRecaps / fase3 schema is active. */
        val CLOUD_RECAPS_LISTEN_COLUMNS: Set<String> = setOf(
            "device_id",
            "artist_id",
            "album_id",
            "album_title",
            "thumbnail_url",
            "context_name",
            "is_video",
        )

        /** Builds the PostgREST row; [includeMeta] false = legacy JSON for old schemas. */
        fun buildListenEventRow(
            userId: String,
            d: ListenEventDraft,
            includeMeta: Boolean,
        ): JsonObject = buildJsonObject {
            put("id", d.id)
            put("user_id", userId)
            put("video_id", d.videoId)
            put("title", d.title)
            put("artist", d.artist)
            put("played_ms", d.playedMs)
            put("listened_at", Instant.ofEpochMilli(d.listenedAtMs).toString())
            put("context_type", d.contextType?.let { JsonPrimitive(it) } ?: JsonNull)
            put("context_id", d.contextId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("device_label", d.deviceLabel)
            if (includeMeta) {
                put("device_id", d.deviceId?.let { JsonPrimitive(it) } ?: JsonNull)
                put("artist_id", d.artistId?.let { JsonPrimitive(it) } ?: JsonNull)
                put("album_id", d.albumId?.let { JsonPrimitive(it) } ?: JsonNull)
                put("album_title", d.albumTitle?.let { JsonPrimitive(it) } ?: JsonNull)
                put("thumbnail_url", d.thumbnailUrl?.let { JsonPrimitive(it) } ?: JsonNull)
                put("context_name", d.contextName?.let { JsonPrimitive(it) } ?: JsonNull)
                put("is_video", d.isVideo)
            }
        }

        fun newEventId(): String = UUID.randomUUID().toString()

        fun jwtExp(access: String): Long? {
            val payload = access.split('.').getOrNull(1) ?: return null
            val pad = (4 - payload.length % 4) % 4
            val padded = payload + "=".repeat(pad)
            val raw = runCatching {
                Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP)
            }.getOrNull() ?: return null
            val obj = runCatching {
                Json.parseToJsonElement(raw.decodeToString()) as JsonObject
            }.getOrNull() ?: return null
            return obj["exp"]?.jsonPrimitive?.content?.toLongOrNull()
        }

        /**
         * Accept a raw JWT or a full redirect URL / fragment containing `id_token=…`.
         */
        fun extractIdToken(input: String): String {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return trimmed
            val hash = trimmed.substringAfter('#', missingDelimiterValue = "")
            val query = when {
                hash.isNotEmpty() -> hash
                trimmed.contains("id_token=") -> trimmed.substringAfter('?', missingDelimiterValue = trimmed)
                else -> return trimmed
            }
            for (part in query.split('&')) {
                val key = part.substringBefore('=')
                if (key == "id_token") {
                    return java.net.URLDecoder.decode(part.substringAfter('='), Charsets.UTF_8.name())
                }
            }
            return trimmed
        }

        /**
         * Google OIDC implicit flow for beta paste-login (audience = Web client ID).
         * Redirect URI is Supabase Auth callback (must be allowed on the Google Web client).
         */
        fun googleIdTokenAuthUrl(supabaseUrl: String, googleClientId: String): String? {
            val base = supabaseUrl.trim().trimEnd('/')
            val client = googleClientId.trim()
            if (base.isEmpty() || client.isEmpty()) return null
            val redirect = "$base/auth/v1/callback"
            val nonce = UUID.randomUUID().toString()
            return Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
                .appendQueryParameter("client_id", client)
                .appendQueryParameter("redirect_uri", redirect)
                .appendQueryParameter("response_type", "id_token")
                .appendQueryParameter("scope", "openid email profile")
                .appendQueryParameter("nonce", nonce)
                .appendQueryParameter("prompt", "select_account")
                .build()
                .toString()
        }

        fun jwtSub(access: String): String? {
            val payload = access.split('.').getOrNull(1) ?: return null
            val pad = (4 - payload.length % 4) % 4
            val padded = payload + "=".repeat(pad)
            val raw = runCatching {
                Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP)
            }.getOrNull() ?: return null
            val obj = runCatching {
                Json.parseToJsonElement(raw.decodeToString()) as JsonObject
            }.getOrNull() ?: return null
            return obj["sub"]?.jsonPrimitive?.content
        }
    }
}

internal class MissingDeviceRpc : java.io.IOException("stats_top_by_device unavailable")

internal fun missingDeviceRpc(body: String): Boolean {
    val error = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return false
    val code = (error["code"] as? JsonPrimitive)?.content
    return code == "PGRST202" || (code == "42883" && "stats_top_by_device" in body)
}

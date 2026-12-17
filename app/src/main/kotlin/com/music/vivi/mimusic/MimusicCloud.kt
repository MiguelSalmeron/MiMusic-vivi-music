package com.music.vivi.mimusic

import android.content.Context
import android.net.Uri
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
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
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
class MimusicCloud internal constructor(
    private val store: Store,
    private val http: HttpClient = defaultHttpClient(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context) : this(AndroidStore(context.applicationContext))

    internal interface Store {
        fun getString(key: String): String?
        fun putString(key: String, value: String)
        fun remove(key: String)
        val outboxFile: File
        fun cloudRecapsEnabled(): Boolean
        suspend fun disableCloudRecaps()
    }

    private class AndroidStore(private val context: Context) : Store {
        private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        override fun getString(key: String): String? = prefs.getString(key, null)

        override fun putString(key: String, value: String) {
            prefs.edit().putString(key, value).apply()
        }

        override fun remove(key: String) {
            prefs.edit().remove(key).apply()
        }

        override val outboxFile: File
            get() = File(context.filesDir, OUTBOX)

        override fun cloudRecapsEnabled(): Boolean =
            context.dataStore.get(CloudRecapsKey, false)

        override suspend fun disableCloudRecaps() {
            context.dataStore.edit { prefs -> prefs[CloudRecapsKey] = false }
        }
    }

    private val json = defaultJson
    private val refreshMutex = Mutex()
    private val flushMutex = Mutex()
    private val outboxMutex = Mutex()
    private val fileLock = Any()
    private val sessionEpoch = AtomicLong(0)
    private val outboxFile get() = store.outboxFile

    internal fun closeHttp() {
        runCatching { http.close() }
    }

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
        val url = store.getString(KEY_URL)?.trim()?.trimEnd('/') ?: return null
        val anon = store.getString(KEY_ANON)?.trim().orEmpty()
        if (url.isEmpty() || anon.isEmpty()) return null
        return Config(url, anon, store.getString(KEY_GOOGLE).orEmpty().trim())
    }

    fun saveConfig(url: String, anon: String, googleClientId: String) {
        store.putString(KEY_URL, url.trim().trimEnd('/'))
        store.putString(KEY_ANON, anon.trim())
        store.putString(KEY_GOOGLE, googleClientId.trim())
    }

    fun tokens(): Tokens? {
        val raw = store.getString(KEY_TOKENS) ?: return null
        return runCatching { json.decodeFromString<Tokens>(raw) }.getOrNull()
    }

    fun signedIn(): Boolean = tokens() != null

    fun deviceId(): String {
        val existing = store.getString(KEY_DEVICE_ID)?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val id = UUID.randomUUID().toString()
        store.putString(KEY_DEVICE_ID, id)
        Timber.tag(TAG).i("device_id created=%s label=%s", id, DEVICE_LABEL)
        return id
    }

    fun signOut() {
        synchronized(fileLock) {
            sessionEpoch.incrementAndGet()
            store.remove(KEY_TOKENS)
            deleteOutboxFilesLocked()
        }
    }

    suspend fun completeGoogleIdToken(idToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cfg = config() ?: error("MIMUSIC config missing")
            val previousUserId = tokens()?.userId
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
            refreshMutex.withLock {
                val stored = storeTokenResponse(text)
                if (previousUserId != null && stored.userId != null && previousUserId != stored.userId) {
                    synchronized(fileLock) {
                        sessionEpoch.incrementAndGet()
                        deleteOutboxFilesLocked()
                    }
                }
            }
            Timber.tag(TAG).i("signed in; flushing outbox")
            flush()
        }
    }

    suspend fun pushSession(session: PendingSession): Boolean {
        val epoch = sessionEpoch.get()
        val cfg = config()
        if (cfg == null || tokens() == null) {
            Timber.tag(TAG).w("session push queued (not signed in or config missing)")
            queueSession(session, expectedEpoch = epoch)
            return false
        }
        return try {
            val accepted = rpcUpsert(cfg, session)
            if (!accepted) dropSessionIfNotNewer(session, expectedEpoch = epoch)
            else Timber.tag(TAG).d("session upsert ok video=%s pos=%d", session.videoId, session.positionMs)
            accepted
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "session push failed; queued")
            queueSession(session, expectedEpoch = epoch)
            false
        }
    }

    suspend fun enqueueOrSendEvent(draft: ListenEventDraft) {
        val epoch = sessionEpoch.get()
        val cfg = config()
        if (cfg == null || tokens() == null) {
            Timber.tag(TAG).w("event queued (not signed in)")
            queueEvent(draft, expectedEpoch = epoch)
            return
        }
        try {
            insertEvent(cfg, draft)
            Timber.tag(TAG).d("listen_event ok id=%s playedMs=%d", draft.id, draft.playedMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PermanentListenInsertException) {
            Timber.tag(TAG).e(e, "listen_event permanent failure; not queued")
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "event push failed; queued")
            queueEvent(draft, expectedEpoch = epoch)
        }
    }

    suspend fun flush(): Unit = flushMutex.withLock { flushLocked() }

    private suspend fun flushLocked() {
        val epoch = sessionEpoch.get()
        val cfg = config() ?: run {
            Timber.tag(TAG).w("flush skipped: no config")
            return
        }
        if (tokens() == null) {
            Timber.tag(TAG).w("flush skipped: not signed in")
            return
        }
        try {
            ensureFreshAccess(cfg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "flush aborted: cannot refresh token")
            return
        }
        val box = outboxMutex.withLock {
            if (sessionEpoch.get() != epoch) return
            readOutboxUnlocked()
        }
        if (box.session == null && box.events.isEmpty()) return
        Timber.tag(TAG).i(
            "flush start session=%s events=%d",
            box.session != null,
            box.events.size,
        )

        var sessionDone = false
        val flushedSession = box.session
        flushedSession?.let { s ->
            if (sessionEpoch.get() != epoch) return
            try {
                rpcUpsert(cfg, s)
                sessionDone = true
                Timber.tag(TAG).i("flush session ok")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Timber.tag(TAG).w(e, "flush session failed")
            }
        }

        val removedEventIds = HashSet<String>(box.events.size)
        for (ev in box.events) {
            if (sessionEpoch.get() != epoch) return
            try {
                insertEvent(cfg, ev)
                removedEventIds += ev.id
            } catch (e: CancellationException) {
                throw e
            } catch (e: PermanentListenInsertException) {
                Timber.tag(TAG).e(e, "flush event permanent failure id=%s; dropping", ev.id)
                removedEventIds += ev.id
            } catch (e: Throwable) {
                Timber.tag(TAG).w(e, "flush event failed id=%s", ev.id)
            }
        }

        // Merge under outboxMutex so events/sessions enqueued concurrently during flush are preserved.
        outboxMutex.withLock {
            if (sessionEpoch.get() != epoch) return
            val current = readOutboxUnlocked()
            val nextSession = if (
                sessionDone &&
                flushedSession != null &&
                current.session?.clientUpdatedAtMs == flushedSession.clientUpdatedAtMs
            ) {
                null
            } else {
                current.session
            }
            val nextEvents = if (removedEventIds.isEmpty()) {
                current.events
            } else {
                current.events.filterNot { it.id in removedEventIds }
            }
            writeOutboxUnlocked(Outbox(session = nextSession, events = nextEvents), expectedEpoch = epoch)
        }
    }

    suspend fun fetchLastSession(): LastSession? = withContext(Dispatchers.IO) {
        val cfg = config() ?: return@withContext null
        if (tokens() == null) return@withContext null
        try {
            val (status, text) = authedRequest(cfg, "fetch last_session") { access ->
                http.get("${cfg.supabaseUrl}/rest/v1/last_session?select=*&limit=1") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $access")
                }
            }
            if (!status.isSuccess()) error("fetch last_session $status: $text")
            val arr = json.parseToJsonElement(text) as? JsonArray ?: return@withContext null
            if (arr.isEmpty()) null else json.decodeFromJsonElement<LastSession>(arr.first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "fetchLastSession failed")
            null
        }
    }

    private data class AuthedHttpResult(
        val status: HttpStatusCode,
        val body: String,
    )

    /**
     * Runs an authenticated REST/RPC call with proactive expiry refresh and 1 automatic retry
     * after a single-flight refresh when Supabase returns HTTP 401.
     */
    private suspend fun authedRequest(
        cfg: Config,
        label: String,
        call: suspend (accessToken: String) -> HttpResponse,
    ): AuthedHttpResult {
        val initialAccess = ensureFreshAccess(cfg)
        var res = call(initialAccess)
        var text = res.bodyAsText()
        if (res.status == HttpStatusCode.Unauthorized) {
            Timber.tag(TAG).w("%s 401; refreshing and retrying", label)
            val refreshed = try {
                refreshAccessSingleFlight(cfg, failedOrStaleAccess = initialAccess)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error("$label 401 (refresh failed: ${e.message}): $text")
            }
            res = call(refreshed)
            text = res.bodyAsText()
        }
        return AuthedHttpResult(res.status, text)
    }

    /** Refresh when JWT is within 60s of expiry (or already expired). */
    private suspend fun ensureFreshAccess(cfg: Config): String {
        val tok = tokens() ?: error("not signed in")
        val exp = tok.expiresAt ?: jwtExp(tok.accessToken)
        val now = nowMs() / 1000
        if (exp == null || exp > now + 60) {
            return tok.accessToken
        }
        Timber.tag(TAG).i("access token near/past expiry (exp=%s now=%s); refreshing", exp, now)
        return refreshAccessSingleFlight(cfg, failedOrStaleAccess = tok.accessToken)
    }

    /**
     * Single-flight token refresh serialized by [refreshMutex]: if another caller already rotated
     * the access token while we waited for the lock, reuse the new token without refreshing again.
     */
    private suspend fun refreshAccessSingleFlight(cfg: Config, failedOrStaleAccess: String): String =
        refreshMutex.withLock {
            val current = tokens() ?: error("not signed in")
            if (current.accessToken != failedOrStaleAccess && current.accessToken.isNotEmpty()) {
                return@withLock current.accessToken
            }
            if (current.refreshToken.isEmpty()) {
                Timber.tag(TAG).e("access token expired and no refresh_token; sign in again")
                error("token expired; re-sign in")
            }
            refreshNowUnlocked(cfg, current.refreshToken)
            tokens()?.accessToken ?: error("refresh cleared tokens")
        }

    private suspend fun refreshNowUnlocked(cfg: Config, refresh: String) {
        val epoch = sessionEpoch.get()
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
        if (sessionEpoch.get() != epoch) {
            Timber.tag(TAG).i("discarding refresh response after signOut/account change")
            error("signed out during refresh")
        }
        storeTokenResponse(text, previousRefresh = refresh)
        Timber.tag(TAG).i("token refreshed")
    }

    private fun storeTokenResponse(text: String, previousRefresh: String? = null): Tokens {
        val obj = json.parseToJsonElement(text) as JsonObject
        val access = obj["access_token"]!!.jsonPrimitive.content
        val refresh = obj["refresh_token"]?.jsonPrimitive?.content
            ?.takeIf { it.isNotEmpty() }
            ?: previousRefresh.orEmpty()
        val userId = (obj["user"] as? JsonObject)?.get("id")?.jsonPrimitive?.content
            ?: jwtSub(access)
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.content?.toLongOrNull()
        val expiresAt = expiresIn?.let { (nowMs() / 1000) + it }
            ?: jwtExp(access)
        val stored = Tokens(access, refresh, userId, expiresAt)
        store.putString(KEY_TOKENS, json.encodeToString(stored))
        if (refresh.isEmpty()) {
            Timber.tag(TAG).w("session stored without refresh_token")
        }
        return stored
    }

    private suspend fun rpcUpsert(cfg: Config, s: PendingSession): Boolean {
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
        val (status, text) = authedRequest(cfg, "upsert_last_session") { token ->
            http.post("${cfg.supabaseUrl}/rest/v1/rpc/upsert_last_session") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        if (!status.isSuccess()) {
            Timber.tag(TAG).e("upsert_last_session status=%s", status)
            error("rpc $status: $text")
        }
        return text.trim() == "true"
    }

    private suspend fun insertEvent(cfg: Config, d: ListenEventDraft) {
        val includeMeta = cloudRecapsEnabled()

        suspend fun postOnce(withMeta: Boolean): AuthedHttpResult =
            authedRequest(cfg, "listen_events") { token ->
                val userId = jwtSub(token) ?: tokens()?.userId ?: error("no sub in JWT")
                val row = buildListenEventRow(userId, d, withMeta)
                http.post("${cfg.supabaseUrl}/rest/v1/listen_events") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $token")
                    header("Prefer", "resolution=ignore-duplicates,return=minimal")
                    contentType(ContentType.Application.Json)
                    setBody(listOf(row))
                }
            }

        val (status, text) = postOnce(includeMeta)
        if (status == HttpStatusCode.Conflict || status.isSuccess()) {
            return
        }
        // Flag on + schema still old: retry once with legacy JSON, then disable cloudRecaps.
        if (includeMeta && status == HttpStatusCode.BadRequest && isUnknownColumnError(text)) {
            Timber.tag(TAG).e(
                "listen_events unknown column; retrying once without new fields: %s",
                text.take(200),
            )
            val (retryStatus, retryText) = postOnce(withMeta = false)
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

    fun cloudRecapsEnabled(): Boolean = store.cloudRecapsEnabled()

    private suspend fun disableCloudRecaps() {
        store.disableCloudRecaps()
        MimusicSync.invalidateRecapCaches()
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

    suspend fun pushPresence(draft: PresenceDraft): Boolean {
        val cfg = config() ?: return false
        if (tokens() == null) return false
        return try {
            val resolvedDeviceId = draft.deviceId.ifEmpty { deviceId() }
            val body = buildJsonObject {
                put("p_device_id", resolvedDeviceId)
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
            val (status, text) = authedRequest(cfg, "upsert_device_presence") { access ->
                http.post("${cfg.supabaseUrl}/rest/v1/rpc/upsert_device_presence") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            if (!status.isSuccess()) {
                Timber.tag(TAG).e("upsert_device_presence status=%s", status)
                error("presence $status: $text")
            }
            val accepted = text.trim() == "true"
            Timber.tag(TAG).i(
                "upsert_device_presence accepted=%s device_id=%s playing=%s video=%s pos=%d",
                accepted,
                resolvedDeviceId,
                draft.isPlaying,
                draft.videoId,
                draft.positionMs,
            )
            accepted
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "upsert_device_presence failed")
            false
        }
    }

    suspend fun fetchPresence(): List<DevicePresence> {
        val cfg = config() ?: return emptyList()
        if (tokens() == null) return emptyList()
        return try {
            val (status, text) = authedRequest(cfg, "fetch presence") { access ->
                http.get("${cfg.supabaseUrl}/rest/v1/device_presence?select=*") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $access")
                }
            }
            if (!status.isSuccess()) error("fetch presence $status: $text")
            val arr = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
            arr.map { json.decodeFromJsonElement<DevicePresence>(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "fetchPresence failed")
            emptyList()
        }
    }

    suspend fun requestPause(otherDeviceId: String): Boolean {
        val cfg = config() ?: return false
        if (tokens() == null) return false
        return try {
            val body = buildJsonObject { put("p_device_id", otherDeviceId) }
            val (status, text) = authedRequest(cfg, "request_pause") { access ->
                http.post("${cfg.supabaseUrl}/rest/v1/rpc/request_pause") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            if (!status.isSuccess()) error("request_pause $status: $text")
            val accepted = text.trim() == "true"
            Timber.tag(TAG).i("request_pause sent target_device_id=%s accepted=%s", otherDeviceId, accepted)
            accepted
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "request_pause failed")
            false
        }
    }

    /**
     * Batch ingest for backfill. [events] JSON array items use snake_case keys matching the RPC.
     * Returns number of newly inserted rows.
     */
    suspend fun ingestListenEvents(events: kotlinx.serialization.json.JsonArray): Int {
        val cfg = config() ?: error("no config")
        if (tokens() == null) error("not signed in")
        val body = buildJsonObject { put("p_events", events) }
        val (status, text) = authedRequest(cfg, "ingest_listen_events") { access ->
            http.post("${cfg.supabaseUrl}/rest/v1/rpc/ingest_listen_events") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        if (!status.isSuccess()) {
            if (status == HttpStatusCode.BadRequest && isUnknownColumnError(text)) {
                throw PermanentListenInsertException("ingest unknown column: ${text.take(120)}")
            }
            error("ingest_listen_events $status: $text")
        }
        return text.trim().toIntOrNull() ?: 0
    }

    data class ListenUpload(val draft: ListenEventDraft, val isLegacy: Boolean)

    @Serializable
    data class IngestResult(
        val position: Int,
        val id: String,
        val status: String,
        @SerialName("remote_id") val remoteId: String?,
        val reason: String?,
        val retryable: Boolean,
    )

    @Serializable
    data class IngestReceipt(
        val received: Int,
        val inserted: Int,
        val duplicates: Int,
        val rejected: Int,
        val results: List<IngestResult>,
    )

    suspend fun ingestListenEventsV2(userId: String, batch: List<ListenUpload>): IngestReceipt {
        val cfg = config() ?: error("no config")
        val payload = buildIngestPayload(batch)
        val (status, text) = authedRequest(cfg, "ingest_listen_events_v2") { access ->
            check(jwtSub(access) == userId) { "Listen upload account changed" }
            http.post("${cfg.supabaseUrl}/rest/v1/rpc/ingest_listen_events_v2") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
        }
        check(status.isSuccess()) { "ingest_listen_events_v2 $status" }
        return parseIngestReceipt(text, batch)
    }

    suspend fun statsBounds(): JsonObject? {
        val cfg = config() ?: return null
        if (tokens() == null) return null
        return try {
            val (status, text) = authedRequest(cfg, "stats_bounds") { access ->
                http.post("${cfg.supabaseUrl}/rest/v1/rpc/stats_bounds") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody(buildJsonObject { })
                }
            }
            if (!status.isSuccess()) error("stats_bounds $status: $text")
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "stats_bounds failed")
            null
        }
    }

    suspend fun statsSummary(
        fromDate: String,
        toDate: String,
        tz: String,
        excludeVideos: Boolean,
    ): JsonObject? {
        val cfg = config() ?: return null
        if (tokens() == null) return null
        return try {
            val body = buildJsonObject {
                put("p_from", fromDate)
                put("p_to", toDate)
                put("p_tz", tz)
                put("p_exclude_videos", excludeVideos)
            }
            val (status, text) = authedRequest(cfg, "stats_summary") { access ->
                http.post("${cfg.supabaseUrl}/rest/v1/rpc/stats_summary") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            if (!status.isSuccess()) error("stats_summary $status: $text")
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.tag(TAG).w(e, "stats_summary failed")
            null
        }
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
    ): JsonArray? {
        val cfg = config() ?: return null
        if (tokens() == null) return null
        val rpc = if (useDeviceRpc) "stats_top_by_device" else "stats_top"
        return try {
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
            val (status, text) = authedRequest(cfg, rpc) { access ->
                http.post("${cfg.supabaseUrl}/rest/v1/rpc/$rpc") {
                    header("apikey", cfg.anonKey)
                    header("Authorization", "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            if (!status.isSuccess()) {
                if (useDeviceRpc && missingDeviceRpc(text)) throw MissingDeviceRpc()
                error("$rpc $status")
            }
            json.parseToJsonElement(text) as? JsonArray
        } catch (e: MissingDeviceRpc) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "$rpc failed")
            null
        }
    }

    /** Fresh access token for Realtime (caller must not log it). */
    suspend fun accessTokenForRealtime(): String? {
        val cfg = config() ?: return null
        if (tokens() == null) return null
        return try {
            ensureFreshAccess(cfg)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    fun anonKey(): String? = config()?.anonKey
    fun supabaseUrl(): String? = config()?.supabaseUrl

    private suspend fun queueSession(s: PendingSession, expectedEpoch: Long? = null) = outboxMutex.withLock {
        if (expectedEpoch != null && sessionEpoch.get() != expectedEpoch) return@withLock
        val box = readOutboxUnlocked()
        val next = when {
            box.session != null && box.session.clientUpdatedAtMs > s.clientUpdatedAtMs -> box
            else -> box.copy(session = s)
        }
        writeOutboxUnlocked(next, expectedEpoch = expectedEpoch)
    }

    private suspend fun dropSessionIfNotNewer(s: PendingSession, expectedEpoch: Long? = null) = outboxMutex.withLock {
        if (expectedEpoch != null && sessionEpoch.get() != expectedEpoch) return@withLock
        val box = readOutboxUnlocked()
        if (box.session?.clientUpdatedAtMs == s.clientUpdatedAtMs) {
            writeOutboxUnlocked(box.copy(session = null), expectedEpoch = expectedEpoch)
        }
    }

    private suspend fun queueEvent(d: ListenEventDraft, expectedEpoch: Long? = null) = outboxMutex.withLock {
        if (expectedEpoch != null && sessionEpoch.get() != expectedEpoch) return@withLock
        val box = readOutboxUnlocked()
        if (box.events.any { it.id == d.id }) return@withLock
        writeOutboxUnlocked(box.copy(events = (box.events + d).takeLast(2000)), expectedEpoch = expectedEpoch)
    }

    private fun readOutboxUnlocked(): Outbox = synchronized(fileLock) {
        val target = outboxFile
        if (!target.exists()) return Outbox()
        runCatching { json.decodeFromString<Outbox>(target.readText()) }.getOrDefault(Outbox())
    }

    private fun writeOutboxUnlocked(o: Outbox, expectedEpoch: Long? = null) {
        synchronized(fileLock) {
            if (expectedEpoch != null && sessionEpoch.get() != expectedEpoch) return
            val target = outboxFile
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            val bytes = json.encodeToString(o).toByteArray(Charsets.UTF_8)
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                try {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            } catch (e: Throwable) {
                runCatching { tmp.delete() }
                throw e
            }
        }
    }

    private fun deleteOutboxFilesLocked() {
        val target = outboxFile
        runCatching { target.delete() }
        runCatching { File(target.parentFile, "${target.name}.tmp").delete() }
    }

    companion object {
        private const val TAG = "MIMUSIC"
        private const val PREFS = "mimusic_cloud"
        const val OUTBOX = "mimusic_outbox.json"
        private const val KEY_URL = "url"
        private const val KEY_ANON = "anon"
        private const val KEY_GOOGLE = "google_client"
        private const val KEY_TOKENS = "tokens"
        private const val KEY_DEVICE_ID = "device_id"
        const val DEVICE_LABEL = "Cel"

        private val defaultJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        private fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(ContentNegotiation) { json(defaultJson) }
        }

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
                put("artist_id", d.artistId?.trim()?.takeIf(artistPattern::matches)?.let { JsonPrimitive(it) } ?: JsonNull)
                put("album_id", d.albumId?.trim()?.takeIf(albumPattern::matches)?.let { JsonPrimitive(it) } ?: JsonNull)
                put("album_title", d.albumTitle?.let { JsonPrimitive(it) } ?: JsonNull)
                put("thumbnail_url", d.thumbnailUrl?.let { JsonPrimitive(it) } ?: JsonNull)
                put("context_name", d.contextName?.let { JsonPrimitive(it) } ?: JsonNull)
                put("is_video", d.isVideo)
            }
        }

        private val artistPattern = Regex("UC[A-Za-z0-9_-]{22}")
        private val albumPattern = Regex("MPRE[A-Za-z0-9_-]+")

        internal fun buildIngestPayload(batch: List<ListenUpload>): JsonObject {
            require(batch.size in 1..500)
            val events = batch.map { (draft, legacy) ->
                require(draft.playedMs > 0)
                require(UUID.fromString(draft.id).toString() == draft.id)
                val row = buildListenEventRow("", draft, true)
                JsonObject((row - "user_id") + ("is_legacy" to JsonPrimitive(legacy)))
            }
            return buildJsonObject { put("p_events", JsonArray(events)) }
        }

        internal fun parseIngestReceipt(text: String, batch: List<ListenUpload>): IngestReceipt {
            val receipt = defaultJson.decodeFromString<IngestReceipt>(text)
            val results = receipt.results
            require(receipt.received == batch.size && results.size == batch.size)
            results.forEachIndexed { index, result ->
                require(result.position == index && result.id == batch[index].draft.id)
                when (result.status) {
                    "inserted" -> require(result.remoteId == result.id && !result.retryable)
                    "duplicate" -> require(!result.retryable && UUID.fromString(result.remoteId).toString() == result.remoteId)
                    "rejected" -> require(result.remoteId == null && !result.reason.isNullOrBlank())
                    else -> error("Unknown listen receipt status")
                }
            }
            require(results.count { it.status == "inserted" } == receipt.inserted)
            require(results.count { it.status == "duplicate" } == receipt.duplicates)
            require(results.count { it.status == "rejected" } == receipt.rejected)
            return receipt
        }

        fun newEventId(): String = UUID.randomUUID().toString()

        fun jwtExp(access: String): Long? {
            val payload = access.split('.').getOrNull(1) ?: return null
            val pad = (4 - payload.length % 4) % 4
            val padded = payload + "=".repeat(pad)
            val raw = runCatching {
                Base64.getUrlDecoder().decode(padded)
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
                Base64.getUrlDecoder().decode(padded)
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

package com.music.vivi.mimusic

import android.content.Context
import android.net.Uri
import android.util.Base64
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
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
    )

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
            val obj = json.parseToJsonElement(text) as JsonObject
            val access = obj["access_token"]!!.jsonPrimitive.content
            val refresh = obj["refresh_token"]?.jsonPrimitive?.content.orEmpty()
            val userId = (obj["user"] as? JsonObject)?.get("id")?.jsonPrimitive?.content
            prefs.edit().putString(KEY_TOKENS, json.encodeToString(Tokens(access, refresh, userId))).apply()
            flush()
        }
    }

    suspend fun pushSession(session: PendingSession): Boolean = mutex.withLock {
        val cfg = config()
        val tok = tokens()
        if (cfg == null || tok == null) {
            queueSession(session)
            return false
        }
        return runCatching {
            val accepted = rpcUpsert(cfg, tok.accessToken, session)
            if (!accepted) dropSessionIfNotNewer(session)
            accepted
        }.getOrElse {
            Timber.w(it, "MIMUSIC session push failed")
            queueSession(session)
            false
        }
    }

    suspend fun enqueueOrSendEvent(draft: ListenEventDraft): Unit {
        mutex.withLock {
            val cfg = config()
            val tok = tokens()
            if (cfg == null || tok == null) {
                queueEvent(draft)
                return
            }
            runCatching { insertEvent(cfg, tok.accessToken, draft) }
                .onFailure {
                    Timber.w(it, "MIMUSIC event push failed")
                    queueEvent(draft)
                }
        }
    }

    suspend fun flush(): Unit {
        mutex.withLock {
            val cfg = config() ?: return
            val tok = tokens() ?: return
            val box = readOutbox()
            box.session?.let { s ->
                runCatching { rpcUpsert(cfg, tok.accessToken, s) }
                    .onSuccess { writeOutbox(box.copy(session = null)) }
                    .onFailure { Timber.w(it, "flush session") }
            }
            val kept = mutableListOf<ListenEventDraft>()
            for (ev in readOutbox().events) {
                runCatching { insertEvent(cfg, tok.accessToken, ev) }
                    .onFailure {
                        Timber.w(it, "flush event")
                        kept += ev
                    }
            }
            writeOutbox(readOutbox().copy(events = kept, session = readOutbox().session))
            runCatching { deleteOld(cfg, tok.accessToken) }
        }
    }

    suspend fun fetchLastSession(): LastSession? = withContext(Dispatchers.IO) {
        val cfg = config() ?: return@withContext null
        val tok = tokens() ?: return@withContext null
        runCatching {
            val res = http.get("${cfg.supabaseUrl}/rest/v1/last_session?select=*&limit=1") {
                header("apikey", cfg.anonKey)
                header("Authorization", "Bearer ${tok.accessToken}")
            }
            val text = res.bodyAsText()
            if (!res.status.isSuccess()) error("fetch last_session ${res.status}: $text")
            val arr = json.parseToJsonElement(text) as? JsonArray ?: return@runCatching null
            if (arr.isEmpty()) null else json.decodeFromJsonElement<LastSession>(arr.first())
        }.onFailure { Timber.w(it, "MIMUSIC fetchLastSession") }.getOrNull()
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
        val res = http.post("${cfg.supabaseUrl}/rest/v1/rpc/upsert_last_session") {
            header("apikey", cfg.anonKey)
            header("Authorization", "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val text = res.bodyAsText()
        if (!res.status.isSuccess()) error("rpc ${res.status}: $text")
        return text.trim() == "true"
    }

    private suspend fun insertEvent(cfg: Config, access: String, d: ListenEventDraft) {
        val userId = jwtSub(access) ?: error("no sub in JWT")
        val row = buildJsonObject {
            put("id", d.id)
            put("user_id", userId)
            put("video_id", d.videoId)
            put("title", d.title)
            put("artist", d.artist)
            put("played_ms", d.playedMs)
            put("listened_at", Instant.ofEpochMilli(d.listenedAtMs).toString())
            put("context_type", d.contextType)
            put("context_id", d.contextId)
            put("device_label", d.deviceLabel)
        }
        val res = http.post("${cfg.supabaseUrl}/rest/v1/listen_events") {
            header("apikey", cfg.anonKey)
            header("Authorization", "Bearer $access")
            header("Prefer", "resolution=ignore-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(listOf(row))
        }
        if (!res.status.isSuccess() && res.status != HttpStatusCode.Conflict) {
            error("insert ${res.status}: ${res.bodyAsText()}")
        }
    }

    private suspend fun deleteOld(cfg: Config, access: String) {
        val cutoff = Instant.now().minusSeconds(90L * 24 * 3600).toString()
        http.delete("${cfg.supabaseUrl}/rest/v1/listen_events?listened_at=lt.${cutoff.replace(":", "%3A")}") {
            header("apikey", cfg.anonKey)
            header("Authorization", "Bearer $access")
        }
    }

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
        private const val PREFS = "mimusic_cloud"
        private const val OUTBOX = "mimusic_outbox.json"
        private const val KEY_URL = "url"
        private const val KEY_ANON = "anon"
        private const val KEY_GOOGLE = "google_client"
        private const val KEY_TOKENS = "tokens"

        fun newEventId(): String = UUID.randomUUID().toString()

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

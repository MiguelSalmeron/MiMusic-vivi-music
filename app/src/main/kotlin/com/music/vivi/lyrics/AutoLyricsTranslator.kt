/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.lyrics

import com.music.vivi.db.entities.LyricsEntity
import com.music.vivi.utils.SharedNetwork
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.contentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import timber.log.Timber
import java.util.Locale

/**
 * Keyless automatic lyrics translator and romanizer, ported from `ytm-rs/src/translate.rs`:
 * 1. Deduplicates chorus/repeated lines before network calls.
 * 2. Calls `POST https://unison.betterlyrics.org/translate` (returns translation + romanization together).
 * 3. Falls back to keyless Google Translate (`gtx` -> `dict-chrome-ex`) with `\n\n;\n\n` batch separator
 *    and recursive split fallback if the server alters delimiters.
 */
object AutoLyricsTranslator {

    private const val UNISON_TRANSLATE_URL = "https://unison.betterlyrics.org/translate"
    private val GOOGLE_ENDPOINTS = listOf(
        "https://translate.googleapis.com/translate_a/single" to "gtx",
        "https://clients5.google.com/translate_a/single" to "dict-chrome-ex",
    )
    internal const val BATCH_SEPARATOR = "\n\n;\n\n"
    private const val MAX_GOOGLE_CHUNK_CHARS = 1400

    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    private val client by lazy {
        HttpClient(OkHttp) {
            engine {
                preconfigured = SharedNetwork.baseClient
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 12_000
                connectTimeoutMillis = 8_000
                socketTimeoutMillis = 12_000
            }
            expectSuccess = false
        }
    }

    data class TranslationPair(
        val translation: String?,
        val romanization: String? = null,
    )

    internal fun deduplicateLines(lines: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        for (raw in lines) {
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty() && trimmed != "♪") {
                seen.add(trimmed)
            }
        }
        return seen.toList()
    }

    internal fun normalizeForCompare(text: String): String =
        text.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[\\p{Punct}\\p{IsPunctuation}\\s]+"), " ")
            .trim()

    internal fun isMeaningfulTranslation(original: String, candidate: String?): Boolean {
        val trimmed = candidate?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        return normalizeForCompare(original) != normalizeForCompare(trimmed)
    }

    internal fun containsNonLatinScript(text: String): Boolean {
        for (ch in text) {
            if (!ch.isLetter()) continue
            val code = ch.code
            val isLatinRange = code in 0..0x024F ||
                code in 0x1E00..0x1EFF ||
                code in 0x2C60..0x2C7F ||
                code in 0xA720..0xA7FF ||
                code in 0xFF21..0xFF5A
            if (!isLatinRange) return true
        }
        return false
    }

    internal fun buildGoogleChunks(lines: List<String>, maxChars: Int = MAX_GOOGLE_CHUNK_CHARS): List<List<String>> {
        if (lines.isEmpty()) return emptyList()
        val chunks = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        var currentLen = 0
        for (line in lines) {
            val added = (if (current.isEmpty()) 0 else BATCH_SEPARATOR.length) + line.length
            if (current.isNotEmpty() && currentLen + added > maxChars) {
                chunks.add(current)
                current = mutableListOf(line)
                currentLen = line.length
            } else {
                current.add(line)
                currentLen += added
            }
        }
        if (current.isNotEmpty()) chunks.add(current)
        return chunks
    }

    internal fun parseGoogleTranslateJson(rawJson: String): String? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return null
        val sentences = root.getOrNull(0) as? JsonArray ?: return null
        val sb = StringBuilder()
        for (item in sentences) {
            val row = item as? JsonArray ?: continue
            val piece = row.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: continue
            sb.append(piece)
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }

    internal fun splitGoogleJoinedResponse(joined: String, expectedCount: Int): List<String>? {
        if (expectedCount <= 0) return emptyList()
        if (expectedCount == 1) return listOf(joined.trim())

        val exact = joined.split(BATCH_SEPARATOR)
        if (exact.size == expectedCount) {
            return exact.map { it.trim() }
        }

        // Tolerate whitespace normalization around ';'
        val relaxed = joined.split(Regex("""\n+\s*;\s*\n+"""))
        if (relaxed.size == expectedCount) {
            return relaxed.map { it.trim() }
        }

        val semi = joined.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (semi.size == expectedCount) {
            return semi
        }

        val byLines = joined.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (byLines.size == expectedCount) {
            return byLines
        }

        return null
    }

    internal fun parseUnisonTranslateResponse(rawJson: String, expectedSize: Int): List<TranslationPair>? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val rows = root["lines"] as? JsonArray ?: return null
        if (rows.size != expectedSize) return null
        return rows.map { el ->
            val obj = el as? JsonObject ?: return@map TranslationPair(null, null)
            val needsTrans = obj["needsTranslation"]?.jsonPrimitive?.booleanOrNull ?: true
            val trans = if (needsTrans) {
                obj["translation"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            val roman = obj["romanization"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            TranslationPair(translation = trans, romanization = roman)
        }
    }

    private suspend fun callUnisonTranslate(
        lines: List<String>,
        targetLang: String,
    ): List<TranslationPair>? {
        val payload = buildJsonObject {
            put("lines", JsonArray(lines.map { JsonPrimitive(it) }))
            put("to", targetLang)
        }.toString()
        val response = runCatching {
            client.post(UNISON_TRANSLATE_URL) {
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
        }.getOrNull() ?: return null
        if (response.status != HttpStatusCode.OK) return null
        return parseUnisonTranslateResponse(response.bodyAsText(), lines.size)
    }

    private suspend fun callGoogleEndpoint(text: String, targetLang: String): String? {
        for ((url, clientId) in GOOGLE_ENDPOINTS) {
            val resp = runCatching {
                client.submitForm(
                    url = url,
                    formParameters = Parameters.build {
                        append("q", text)
                    },
                ) {
                    parameter("client", clientId)
                    parameter("sl", "auto")
                    parameter("tl", targetLang)
                    parameter("dt", "t")
                }
            }.getOrNull() ?: continue
            if (resp.status == HttpStatusCode.OK) {
                val parsed = parseGoogleTranslateJson(resp.bodyAsText())
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private suspend fun translateChunkWithGoogle(
        chunk: List<String>,
        targetLang: String,
    ): List<String?> {
        if (chunk.isEmpty()) return emptyList()
        val joined = chunk.joinToString(BATCH_SEPARATOR)
        val rawTranslated = callGoogleEndpoint(joined, targetLang)
        if (rawTranslated != null) {
            val split = splitGoogleJoinedResponse(rawTranslated, chunk.size)
            if (split != null) {
                return split.mapIndexed { idx, candidate ->
                    candidate.takeIf { isMeaningfulTranslation(chunk[idx], it) }
                }
            }
        }
        if (chunk.size == 1) {
            val single = rawTranslated?.trim()
            return listOf(single?.takeIf { isMeaningfulTranslation(chunk[0], it) })
        }
        // Recursive half-split fallback when delimiter wasn't preserved
        val mid = chunk.size / 2
        val left = translateChunkWithGoogle(chunk.subList(0, mid), targetLang)
        val right = translateChunkWithGoogle(chunk.subList(mid, chunk.size), targetLang)
        return left + right
    }

    /**
     * Restores persisted Room translations onto non-instrumental [entries].
     * Returns `true` if cached translations exist for [targetLang] and were applied.
     */
    fun applySavedTranslations(
        entries: List<LyricsEntry>,
        savedEntity: LyricsEntity?,
        targetLang: String,
    ): Boolean {
        if (savedEntity == null) return false
        val savedText = savedEntity.translatedLyrics
        if (savedText.isBlank()) return false
        val savedLang = savedEntity.translationLanguage
        if (savedLang.isNotBlank() && !savedLang.equals(targetLang, ignoreCase = true)) {
            return false
        }
        if (isTargetLatinScript(targetLang) && containsNonLatinScript(savedText)) {
            return false
        }
        val lines = savedText.split("\n")
        val targetEntries = entries.filter { !it.isInstrumental && it.text.isNotBlank() }
        if (lines.size != targetEntries.size) return false

        var anyApplied = false
        targetEntries.forEachIndexed { idx, entry ->
            val t = lines[idx].trim()
            if (t.isNotEmpty() && isMeaningfulTranslation(entry.text, t)) {
                entry.translatedTextFlow.value = t
                anyApplied = true
            }
        }
        return anyApplied
    }

    private fun isTargetLatinScript(targetLang: String): Boolean {
        val base = targetLang.split('-', '_').firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
        return base in setOf("es", "en", "pt", "fr", "de", "it", "ca", "gl", "eu", "nl", "sv", "no", "da", "fi", "pl", "tr", "id", "ms", "vi", "ro", "cs")
    }

    internal fun matchesTargetLanguage(entry: LyricsEntry, targetLang: String): Boolean {
        val existing = entry.translatedTextFlow.value?.trim().orEmpty()
        if (existing.isEmpty()) return false
        val embLang = entry.embeddedTranslationLang
        if (!embLang.isNullOrBlank()) {
            val embBase = embLang.split('-', '_').firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
            val targetBase = targetLang.split('-', '_').firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
            if (embBase != targetBase) return false
        }
        if (isTargetLatinScript(targetLang) && containsNonLatinScript(existing)) {
            return false
        }
        return true
    }

    /**
     * Translates all non-instrumental [entries] into [targetLang] and writes the results
     * directly into each entry's `translatedTextFlow` (and `romanizedTextFlow` when available).
     * Returns a `List<String>` aligned with non-instrumental lines for Room persistence,
     * or empty if no lines yielded meaningful translation.
     */
    suspend fun translateEntries(
        entries: List<LyricsEntry>,
        targetLang: String = "es",
    ): List<String> = withContext(Dispatchers.IO) {
        val singableEntries = entries.filter { !it.isInstrumental && it.text.isNotBlank() }
        if (singableEntries.isEmpty()) return@withContext emptyList()

        // Preserve already-embedded translations ONLY if they match the requested target language
        val pendingTexts = singableEntries
            .filter { !matchesTargetLanguage(it, targetLang) }
            .map { it.text }
        val uniquePending = deduplicateLines(pendingTexts)

        val transMap = mutableMapOf<String, String?>()
        val romanMap = mutableMapOf<String, String?>()

        if (uniquePending.isNotEmpty()) {
            // 1. Unison /translate (returns translation + romanization together)
            val unisonRows = runCatching {
                callUnisonTranslate(uniquePending, targetLang)
            }.onFailure {
                Timber.tag("AutoTranslator").d(it, "Unison /translate failed")
            }.getOrNull()

            if (unisonRows != null) {
                Timber.tag("AutoTranslator").d("Unison /translate returned ${unisonRows.size} lines for $targetLang")
                uniquePending.forEachIndexed { idx, orig ->
                    val row = unisonRows[idx]
                    if (isMeaningfulTranslation(orig, row.translation)) {
                        transMap[orig] = row.translation
                    }
                    val r = row.romanization
                    if (!r.isNullOrBlank() && containsNonLatinScript(orig) && isMeaningfulTranslation(orig, r)) {
                        romanMap[orig] = r
                    }
                }
            }

            // 2. Google Translate keyless fallback for anything still untranslated
            val missing = uniquePending.filter { transMap[it].isNullOrBlank() }
            if (missing.isNotEmpty()) {
                Timber.tag("AutoTranslator").d("Google Translate fallback for ${missing.size} lines -> $targetLang")
                // Lead with non-Latin lines first to aid Google `sl=auto` detection
                val orderedMissing = missing.sortedBy { !containsNonLatinScript(it) }
                val chunks = buildGoogleChunks(orderedMissing)
                for (chunk in chunks) {
                    val translatedChunk = runCatching {
                        translateChunkWithGoogle(chunk, targetLang)
                    }.getOrDefault(List(chunk.size) { null })
                    chunk.forEachIndexed { idx, orig ->
                        val t = translatedChunk.getOrNull(idx)
                        if (isMeaningfulTranslation(orig, t)) {
                            transMap[orig] = t
                        }
                    }
                }
            }
        }

        var anyTranslated = false
        val alignedOutputs = singableEntries.map { entry ->
            val resolved = if (matchesTargetLanguage(entry, targetLang)) {
                entry.translatedTextFlow.value?.trim()
            } else {
                transMap[entry.text.trim()]
            }
            if (!resolved.isNullOrBlank() && isMeaningfulTranslation(entry.text, resolved)) {
                entry.translatedTextFlow.value = resolved
                anyTranslated = true
            } else if (!matchesTargetLanguage(entry, targetLang)) {
                entry.translatedTextFlow.value = null
            }
            if (entry.romanizedTextFlow.value.isNullOrBlank()) {
                val rom = romanMap[entry.text.trim()]
                if (!rom.isNullOrBlank()) {
                    entry.romanizedTextFlow.value = rom
                }
            }
            resolved.orEmpty()
        }

        if (anyTranslated) alignedOutputs else emptyList()
    }
}

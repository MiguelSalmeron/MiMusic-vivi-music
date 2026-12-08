package com.music.netease

import com.music.vivi.lyrics.LyricsNetworkConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

object NetEase {

    private const val BASE_URL = "https://music.163.com"

    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    private val client by lazy {
        HttpClient(OkHttp) {
            engine {
                LyricsNetworkConfig.okHttpClient?.let { preconfigured = it }
            }
            install(ContentNegotiation) {
                json(json)
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 5000
                connectTimeoutMillis = 4000
                socketTimeoutMillis = 5000
            }
            expectSuccess = false
        }
    }

    private val versionWords = setOf(
        "live", "remix", "mix", "edit", "slowed", "sped", "speed",
        "nightcore", "daycore", "reverb", "acoustic", "instrumental",
        "inst", "version", "ver", "cover", "demo", "karaoke",
        "remaster", "remastered",
    )

    private val cjkVersionMarkers = listOf("版", "现场", "現場", "伴奏", "翻唱")

    private val creditTags = setOf(
        "词", "詞", "作词", "作詞", "曲", "作曲", "词曲", "詞曲", "作词作曲", "作詞作曲",
        "writtenby", "lyricsby", "composedby", "lyricist", "composer",
        "编曲", "編曲", "和声", "和聲", "混音", "吉他", "制作人", "製作人",
        "演唱", "原唱", "翻唱", "后期", "後期", "和音", "录音", "錄音",
        "策划", "策劃", "伴奏", "美工", "海报", "海報", "旁白",
        "producedby", "arrangedby", "mixing", "mastering", "vocal",
        "vocals", "guitar", "bass", "drums", "producer", "arranger",
    )

    private val creditSuffixes = setOf('词', '詞', '曲', '声', '聲', '音')

    private val lrcStampRegex = Regex("""^((?:\[\d{1,3}:\d{2}(?:\.\d{1,3})?])+)(.*)$""")
    private val singleStampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?]""")
    private val yrcHeaderRegex = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val yrcWordRegex = Regex("""\((\d+),(\d+),\d+\)""")

    internal data class ParsedExtraLine(
        val timeMs: Long,
        val text: String,
    )

    internal data class YrcWord(
        val text: String,
        val startMs: Long,
        val durationMs: Long,
    )

    internal data class YrcLine(
        val startMs: Long,
        val endMs: Long,
        val text: String,
        val words: List<YrcWord>,
    )

    internal data class NetEaseBundle(
        val lrc: String,
        val isWordSynced: Boolean,
        val hasExtras: Boolean,
    )

    internal fun neteaseNorm(name: String): String {
        val nfkc = Normalizer.normalize(name, Normalizer.Form.NFKC)
        val normalized = buildString {
            for (c in nfkc) {
                if (c.isLetterOrDigit()) {
                    append(c.lowercaseChar())
                }
            }
        }
        return normalized
            .replace("sloweddown", "slowed")
            .replace("speedup", "spedup")
    }

    internal fun isLatin(s: String): Boolean =
        s.filter { it.isLetter() }.all { ch ->
            ch.code in 0..127 || ch.code in 0xC0..0x24F || ch.code in 0x1E00..0x1EFF
        }

    internal fun neteaseBaseTitle(title: String): String? {
        val t = Normalizer.normalize(title, Normalizer.Form.NFKC).trimEnd()
        val lastParen = t.lastIndexOf('(')
        val lastBracket = t.lastIndexOf('[')
        val openIdx = maxOf(lastParen, lastBracket)
        var base = ""
        var extra = ""
        var matched = false

        if (openIdx >= 0 && (t.endsWith(')') || t.endsWith(']'))) {
            base = t.substring(0, openIdx)
            extra = t.substring(openIdx)
            matched = true
        } else {
            val dashes = listOf(" - ", " – ", " — ")
            var bestDashIdx = -1
            var bestDashLen = 0
            for (dash in dashes) {
                val idx = t.lastIndexOf(dash)
                if (idx > bestDashIdx) {
                    bestDashIdx = idx
                    bestDashLen = dash.length
                }
            }
            if (bestDashIdx >= 0) {
                val candidateBase = t.substring(0, bestDashIdx)
                val candidateExtra = t.substring(bestDashIdx + bestDashLen)
                if (candidateExtra.any { it.isLetter() } && isLatin(candidateExtra)) {
                    base = candidateBase
                    extra = candidateExtra
                    matched = true
                }
            }
        }
        if (!matched) return null

        val extraLower = extra.lowercase(Locale.ROOT)
        val isVersion = extraLower.split(Regex("[^\\p{Alnum}]+")).any { it in versionWords } ||
            cjkVersionMarkers.any { extraLower.contains(it) }
        if (isVersion || !base.any { it.isLetter() } || isLatin(base)) {
            return null
        }
        val trimmedBase = base.trimEnd()
        return neteaseBaseTitle(trimmedBase) ?: trimmedBase
    }

    private fun extractNames(obj: JsonObject): List<String> {
        val keys = listOf("alia", "alias", "tns", "transNames")
        val raw = mutableListOf<String>()
        obj["name"]?.jsonPrimitive?.contentOrNull?.let { raw.add(it) }
        for (k in keys) {
            val arr = obj[k] as? JsonArray ?: continue
            for (el in arr) {
                el.jsonPrimitive.contentOrNull?.let { raw.add(it) }
            }
        }
        return raw.map { neteaseNorm(it) }.filter { it.isNotEmpty() }
    }

    internal fun selectBestSongIds(
        songs: JsonArray,
        title: String,
        artist: String,
        durationMs: Long,
    ): List<Long> {
        data class Hit(
            val shortened: Boolean,
            val aliased: Boolean,
            val delta: Long,
            val id: Long,
            val length: Long,
            val name: String,
            val firstArtist: String,
            val credits: List<String>,
        )

        val titles = buildList {
            add(neteaseNorm(title))
            neteaseBaseTitle(title)?.let { add(neteaseNorm(it)) }
        }.filter { it.isNotEmpty() }
        val artistLatin = isLatin(artist)
        val normArtist = neteaseNorm(artist)
        if (titles.isEmpty() || normArtist.isEmpty()) return emptyList()

        val allHits = mutableListOf<Hit>()
        val namedIndices = mutableListOf<Int>()
        val byLengthIndices = mutableListOf<Int>()

        for (el in songs) {
            val song = el as? JsonObject ?: continue
            val id = song["id"]?.jsonPrimitive?.longOrNull ?: continue
            val length = song["dt"]?.jsonPrimitive?.longOrNull
                ?: song["duration"]?.jsonPrimitive?.longOrNull
                ?: continue
            val delta = abs(length - durationMs)
            val artists = (song["ar"] as? JsonArray) ?: (song["artists"] as? JsonArray) ?: JsonArray(emptyList())
            val names = extractNames(song)
            if (delta > 4000L || names.none { it in titles }) continue

            val firstArtistObj = artists.firstOrNull() as? JsonObject
            val firstArtist = firstArtistObj?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            val credits = artists.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                .map { neteaseNorm(it) }
                .sorted()
            val nameNorm = neteaseNorm(song["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
            val hit = Hit(
                shortened = titles[0] !in names,
                aliased = nameNorm !in titles,
                delta = delta,
                id = id,
                length = length,
                name = nameNorm,
                firstArtist = firstArtist,
                credits = credits,
            )
            val hasNamedArtist = artists.any { aEl ->
                val aObj = aEl as? JsonObject ?: return@any false
                normArtist in extractNames(aObj)
            }
            if (hasNamedArtist) {
                namedIndices.add(allHits.size)
            } else if (firstArtist.isNotEmpty() && delta <= 1000L && isLatin(firstArtist) != artistLatin) {
                byLengthIndices.add(allHits.size)
            }
            allHits.add(hit)
        }

        val picks = if (namedIndices.isNotEmpty()) {
            namedIndices
        } else {
            val distinctFirstArtists = byLengthIndices.map { allHits[it].firstArtist }.distinct()
            if (distinctFirstArtists.size == 1) byLengthIndices else emptyList()
        }
        val best = picks.map { allHits[it] }
            .minWithOrNull(compareBy<Hit> { it.shortened }.thenBy { it.aliased }.thenBy { it.delta }.thenBy { it.id })
            ?: return emptyList()

        return allHits
            .filter { it.name == best.name && it.credits == best.credits && abs(it.length - best.length) <= 1000L }
            .sortedWith(compareBy<Hit> { it.id != best.id }.thenBy { it.delta }.thenBy { it.id })
            .map { it.id }
    }

    internal fun isNetEaseNoticeOrCredit(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.contains("纯音乐，请欣赏")) return true
        val colonIdx = trimmed.indexOfAny(charArrayOf(':', '：'))
        if (colonIdx <= 0) return false
        val label = trimmed.substring(0, colonIdx).lowercase(Locale.ROOT).replace(Regex("\\s+"), "")
        val rest = trimmed.substring(colonIdx + 1).trimStart()
        if (rest.isEmpty()) return false
        if (label.contains("版权")) return true
        if (label in creditTags) return true
        if (label.length <= 4 && label.last() in creditSuffixes) return true
        val noLatin = label.filterNot { it in 'a'..'z' }
        val pieces = noLatin.split('/', '&', '、', ',', '，', '・', '·').filter { it.isNotEmpty() }
        return pieces.isNotEmpty() && pieces.all {
            it in creditTags || (it.length <= 4 && it.last() in creditSuffixes)
        }
    }

    internal fun parseTimedLrcLines(rawText: String?): List<ParsedExtraLine> {
        if (rawText.isNullOrBlank()) return emptyList()
        val out = mutableListOf<ParsedExtraLine>()
        for (rawLine in rawText.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("{")) continue
            val match = lrcStampRegex.matchEntire(trimmed) ?: continue
            val text = match.groupValues[2].trim()
            if (text.isEmpty() || isNetEaseNoticeOrCredit(text)) continue
            for (stamp in singleStampRegex.findAll(match.groupValues[1])) {
                val min = stamp.groupValues[1].toLongOrNull() ?: continue
                val sec = stamp.groupValues[2].toLongOrNull() ?: continue
                val fracStr = stamp.groupValues[3]
                val msPart = when (fracStr.length) {
                    0 -> 0L
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    else -> (fracStr.take(3).toLongOrNull() ?: 0L)
                }
                val timeMs = min * 60_000L + sec * 1_000L + msPart
                out.add(ParsedExtraLine(timeMs, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    internal fun parseYrcLines(yrcText: String?, songMs: Long = 0L): List<YrcLine> {
        if (yrcText.isNullOrBlank()) return emptyList()
        val lines = mutableListOf<YrcLine>()
        for (rawLine in yrcText.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("{")) continue
            val header = yrcHeaderRegex.matchEntire(trimmed) ?: continue
            val lineStart = header.groupValues[1].toLongOrNull() ?: continue
            val lineDur = header.groupValues[2].toLongOrNull() ?: continue
            if (lineStart !in 0L..86_400_000L || lineDur !in 0L..86_400_000L) continue
            val rest = header.groupValues[3]

            val wordMatches = yrcWordRegex.findAll(rest).toList()
            if (wordMatches.isEmpty()) continue
            val words = mutableListOf<YrcWord>()
            for (idx in wordMatches.indices) {
                val m = wordMatches[idx]
                val wStart = m.groupValues[1].toLongOrNull() ?: continue
                val wDur = m.groupValues[2].toLongOrNull() ?: continue
                val textStart = m.range.last + 1
                val textEnd = if (idx + 1 < wordMatches.size) wordMatches[idx + 1].range.first else rest.length
                val wText = rest.substring(textStart, textEnd)
                words.add(YrcWord(text = wText, startMs = wStart, durationMs = wDur))
            }
            val joinedText = words.joinToString("") { it.text }.trim()
            if (joinedText.isEmpty() || isNetEaseNoticeOrCredit(joinedText)) continue
            val computedEnd = if (lineDur > 0L) {
                lineStart + lineDur
            } else {
                val last = words.lastOrNull()
                if (last != null) last.startMs + last.durationMs else lineStart
            }
            lines.add(
                YrcLine(
                    startMs = lineStart,
                    endMs = computedEnd,
                    text = joinedText,
                    words = words,
                )
            )
        }
        if (lines.isNotEmpty() && songMs > 0L) {
            val lastIdx = lines.lastIndex
            if (lines[lastIdx].endMs <= lines[lastIdx].startMs && songMs > lines[lastIdx].startMs) {
                lines[lastIdx] = lines[lastIdx].copy(endMs = songMs)
            }
        }
        return lines
    }

    private fun formatStampMs(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val minutes = clamped / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val centis = (clamped % 1_000L) / 10L
        return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
    }

    private fun findNearestExtra(
        lineTimeMs: Long,
        lineText: String,
        extras: List<ParsedExtraLine>,
        maxDiffMs: Long = 1000L,
    ): String? {
        if (extras.isEmpty()) return null
        val best = extras
            .filter { abs(it.timeMs - lineTimeMs) <= maxDiffMs && it.text != lineText }
            .minByOrNull { abs(it.timeMs - lineTimeMs) }
        return best?.text?.takeIf { it.isNotBlank() }
    }

    /**
     * Converts NetEase JSON payloads (`yrc`, `lrc`, `tlyric`, `romalrc`, `ytlrc`, `yromalrc`)
     * into standard LRC + optional `<word:start:end|...>`, `<end:ms>`, `<tr:...>`, `<rm:...>` lines.
     */
    fun parseYrcToLrc(
        yrcText: String?,
        lrcText: String? = null,
        tlyricText: String? = null,
        romalrcText: String? = null,
        ytlrcText: String? = null,
        yromalrcText: String? = null,
        songMs: Long = 0L,
    ): String? = parseBundle(
        yrcText = yrcText,
        lrcText = lrcText,
        tlyricText = tlyricText,
        romalrcText = romalrcText,
        ytlrcText = ytlrcText,
        yromalrcText = yromalrcText,
        songMs = songMs,
    )?.lrc

    internal fun parseBundle(
        yrcText: String?,
        lrcText: String? = null,
        tlyricText: String? = null,
        romalrcText: String? = null,
        ytlrcText: String? = null,
        yromalrcText: String? = null,
        songMs: Long = 0L,
    ): NetEaseBundle? {
        val tExtras = parseTimedLrcLines(tlyricText)
        val romaExtras = parseTimedLrcLines(romalrcText)
        val ytExtras = parseTimedLrcLines(ytlrcText)
        val yromaExtras = parseTimedLrcLines(yromalrcText)
        val parsedLrc = parseTimedLrcLines(lrcText)

        val yrcLines = parseYrcLines(yrcText, songMs)
        if (yrcLines.isNotEmpty()) {
            var hasAnyExtra = false
            val rendered = buildString {
                yrcLines.forEachIndexed { idx, line ->
                    appendLine("${formatStampMs(line.startMs)}${line.text}")
                    val cleanWords = line.words.filter { it.text.isNotEmpty() }
                    if (cleanWords.isNotEmpty()) {
                        val wordData = cleanWords.joinToString("|") { w ->
                            val startSec = w.startMs / 1000.0
                            val endSec = (w.startMs + w.durationMs.coerceAtLeast(1L)) / 1000.0
                            "${w.text.trim().ifEmpty { w.text }}:$startSec:$endSec"
                        }
                        appendLine("<$wordData>")
                    }
                    if (line.endMs > line.startMs) {
                        appendLine("<end:${line.endMs}>")
                    }
                    val trans = findNearestExtra(line.startMs, line.text, ytExtras, maxDiffMs = 1000L)
                        ?: findNearestExtra(line.startMs, line.text, tExtras, maxDiffMs = 1500L)
                        ?: parsedLrc.getOrNull(idx)?.takeIf { neteaseNorm(it.text) == neteaseNorm(line.text) }
                            ?.let { findNearestExtra(it.timeMs, it.text, tExtras, maxDiffMs = 1000L) }
                    val roman = findNearestExtra(line.startMs, line.text, yromaExtras, maxDiffMs = 1000L)
                        ?: findNearestExtra(line.startMs, line.text, romaExtras, maxDiffMs = 1500L)
                        ?: parsedLrc.getOrNull(idx)?.takeIf { neteaseNorm(it.text) == neteaseNorm(line.text) }
                            ?.let { findNearestExtra(it.timeMs, it.text, romaExtras, maxDiffMs = 1000L) }
                    if (!trans.isNullOrBlank()) {
                        hasAnyExtra = true
                        appendLine("<tr@zh-Hans:${trans.replace(Regex("\\s+"), " ").trim()}>")
                    }
                    if (!roman.isNullOrBlank()) {
                        hasAnyExtra = true
                        appendLine("<rm:${roman.replace(Regex("\\s+"), " ").trim()}>")
                    }
                }
            }.trim()
            if (rendered.isNotBlank()) {
                return NetEaseBundle(lrc = rendered, isWordSynced = true, hasExtras = hasAnyExtra)
            }
        }

        if (parsedLrc.isNotEmpty()) {
            val distinctTimes = parsedLrc.map { it.timeMs }.distinct().size
            if (distinctTimes > 1 || (parsedLrc.size == 1 && parsedLrc[0].timeMs > 0L)) {
                var hasAnyExtra = false
                val rendered = buildString {
                    for (line in parsedLrc) {
                        appendLine("${formatStampMs(line.timeMs)}${line.text}")
                        val trans = findNearestExtra(line.timeMs, line.text, tExtras, maxDiffMs = 1000L)
                        val roman = findNearestExtra(line.timeMs, line.text, romaExtras, maxDiffMs = 1000L)
                        if (!trans.isNullOrBlank()) {
                            hasAnyExtra = true
                            appendLine("<tr@zh-Hans:${trans.replace(Regex("\\s+"), " ").trim()}>")
                        }
                        if (!roman.isNullOrBlank()) {
                            hasAnyExtra = true
                            appendLine("<rm:${roman.replace(Regex("\\s+"), " ").trim()}>")
                        }
                    }
                }.trim()
                if (rendered.isNotBlank()) {
                    return NetEaseBundle(lrc = rendered, isWordSynced = false, hasExtras = hasAnyExtra)
                }
            }
        }

        // Plain fallback when untimed
        val rawPlain = lrcText.orEmpty().lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.startsWith("{") &&
                    !(line.startsWith("[") && line.endsWith("]")) &&
                    !isNetEaseNoticeOrCredit(line)
            }
        if (rawPlain.isNotEmpty()) {
            return NetEaseBundle(
                lrc = rawPlain.joinToString("\n"),
                isWordSynced = false,
                hasExtras = false,
            )
        }
        return null
    }

    private suspend fun fetchLyricJson(songId: Long): JsonObject? {
        val response = client.get("$BASE_URL/api/song/lyric/v1") {
            header("Referer", BASE_URL)
            header(HttpHeaders.UserAgent, "Mozilla/5.0")
            parameter("id", songId)
            parameter("lv", -1)
            parameter("tv", -1)
            parameter("rv", -1)
            parameter("yv", -1)
        }
        if (response.status != HttpStatusCode.OK) return null
        val body = response.bodyAsText()
        return json.parseToJsonElement(body).jsonObject
    }

    private fun extractField(obj: JsonObject, key: String): String? =
        (obj[key] as? JsonObject)?.get("lyric")?.jsonPrimitive?.contentOrNull

    suspend fun getLyrics(
        title: String,
        artist: String,
        durationSec: Int,
    ): Result<String> = runCatching {
        val primaryArtist = artist.split(
            Regex("""\s*(?:,|&|/| x | feat\.? | ft\.? | featuring )\s*""", RegexOption.IGNORE_CASE),
            limit = 2,
        ).firstOrNull()?.trim().orEmpty()
        if (durationSec <= 0 || title.isBlank() || primaryArtist.isBlank()) {
            throw IllegalStateException("Lyrics unavailable")
        }

        val queryBase = neteaseBaseTitle(title) ?: title
        val searchQuery = "$queryBase $primaryArtist"
        val searchResp = client.get("$BASE_URL/api/cloudsearch/pc") {
            header("Referer", BASE_URL)
            header(HttpHeaders.UserAgent, "Mozilla/5.0")
            parameter("s", searchQuery)
            parameter("type", 1)
            parameter("limit", 10)
        }
        if (searchResp.status != HttpStatusCode.OK) {
            throw IllegalStateException("NetEase search HTTP ${searchResp.status.value}")
        }
        val searchRoot = json.parseToJsonElement(searchResp.bodyAsText()).jsonObject
        val songs = (searchRoot["result"] as? JsonObject)?.get("songs")?.jsonArray
            ?: throw IllegalStateException("Lyrics unavailable")

        val durationMs = durationSec.toLong() * 1000L
        val candidateIds = selectBestSongIds(songs, title, primaryArtist, durationMs)
        val firstId = candidateIds.firstOrNull() ?: throw IllegalStateException("Lyrics unavailable")

        val firstJson = fetchLyricJson(firstId) ?: throw IllegalStateException("Lyrics unavailable")
        var bestBundle = parseBundle(
            yrcText = extractField(firstJson, "yrc"),
            lrcText = extractField(firstJson, "lrc"),
            tlyricText = extractField(firstJson, "tlyric"),
            romalrcText = extractField(firstJson, "romalrc"),
            ytlrcText = extractField(firstJson, "ytlrc"),
            yromalrcText = extractField(firstJson, "yromalrc"),
            songMs = durationMs,
        )

        // If first release lacked YRC word sync, check up to 2 alternate releases in parallel
        if (bestBundle?.isWordSynced != true && candidateIds.size > 1) {
            val altIds = candidateIds.drop(1).take(2)
            val altBundles = coroutineScope {
                altIds.map { altId ->
                    async {
                        runCatching { fetchLyricJson(altId) }.getOrNull()?.let { altJson ->
                            parseBundle(
                                yrcText = extractField(altJson, "yrc"),
                                lrcText = extractField(altJson, "lrc"),
                                tlyricText = extractField(altJson, "tlyric"),
                                romalrcText = extractField(altJson, "romalrc"),
                                ytlrcText = extractField(altJson, "ytlrc"),
                                yromalrcText = extractField(altJson, "yromalrc"),
                                songMs = durationMs,
                            )
                        }
                    }
                }.map { it.await() }
            }
            val wordAlt = altBundles.firstOrNull { it?.isWordSynced == true }
            if (wordAlt != null) {
                bestBundle = wordAlt
            } else if (bestBundle == null) {
                bestBundle = altBundles.firstOrNull { it != null }
            }
        }

        bestBundle?.lrc ?: throw IllegalStateException("Lyrics unavailable")
    }
}

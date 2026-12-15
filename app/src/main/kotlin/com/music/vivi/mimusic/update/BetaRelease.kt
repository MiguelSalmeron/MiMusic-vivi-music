package com.music.vivi.mimusic.update

import org.json.JSONObject
import java.time.Instant

data class BetaApkAsset(
    val name: String,
    val downloadUrl: String,
    /** Raw GitHub `digest` field, e.g. `sha256:abcd…`, or null if absent. */
    val digest: String?,
    val sizeBytes: Long,
)

data class BetaRelease(
    val tag: String,
    val commitSha: String,
    val publishedAtMs: Long,
    val publishedAtIso: String,
    val body: String?,
    val apk: BetaApkAsset?,
)

object BetaReleaseParser {
    private const val APK_NAME = "mimusic-beta.apk"
    private val commitInBody = Regex("""Commit:\s*([0-9a-fA-F]{7,40})""")

    fun parse(json: String): BetaRelease {
        val root = JSONObject(json)
        val tag = root.optString("tag_name", "beta-latest")
        val body = root.optString("body").takeIf { it.isNotBlank() }
        val publishedAtIso = root.optString("published_at")
            .ifBlank { root.optString("created_at") }
        val publishedAtMs = parseIsoMs(publishedAtIso) ?: 0L

        val target = root.optString("target_commitish").trim()
        val commitSha = when {
            target.matches(Regex("[0-9a-fA-F]{7,40}")) -> target
            else -> commitInBody.find(body.orEmpty())?.groupValues?.get(1).orEmpty()
        }

        var apk: BetaApkAsset? = null
        val assets = root.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name")
                if (name != APK_NAME && !name.endsWith(".apk")) continue
                if (name != APK_NAME && apk != null) continue
                apk = BetaApkAsset(
                    name = name,
                    downloadUrl = a.optString("browser_download_url"),
                    digest = a.optString("digest").takeIf { it.isNotBlank() && it != "null" },
                    sizeBytes = a.optLong("size"),
                )
                if (name == APK_NAME) break
            }
        }

        return BetaRelease(
            tag = tag,
            commitSha = commitSha,
            publishedAtMs = publishedAtMs,
            publishedAtIso = publishedAtIso,
            body = body,
            apk = apk,
        )
    }

    fun parseIsoMs(iso: String): Long? = runCatching {
        Instant.parse(iso.trim()).toEpochMilli()
    }.getOrNull()
}

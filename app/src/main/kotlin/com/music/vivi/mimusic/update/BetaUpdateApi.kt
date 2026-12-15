package com.music.vivi.mimusic.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object BetaUpdateApi {
    const val REPO = "MiguelSalmeron/MiMusic-vivi-music"
    const val TAG = "beta-latest"
    val RELEASE_URL = "https://api.github.com/repos/$REPO/releases/tags/$TAG"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun fetchBetaLatest(): BetaRelease = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(RELEASE_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "MIMUSIC-Android-Updater")
            .get()
            .build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                error("GitHub ${res.code}: ${body.take(200)}")
            }
            BetaReleaseParser.parse(body)
        }
    }
}

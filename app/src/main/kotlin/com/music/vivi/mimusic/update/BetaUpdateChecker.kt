package com.music.vivi.mimusic.update

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.music.vivi.BuildConfig
import com.music.vivi.constants.MimusicLastUpdateCheckKey
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

data class BetaUpdateCheckResult(
    val release: BetaRelease,
    val available: Boolean,
)

object BetaUpdateChecker {
    private const val TAG = "MIMUSIC"
    private const val MIN_INTERVAL_MS = 12L * 60L * 60L * 1000L

    /**
     * @return null when the automatic 12 h throttle skipped the network call.
     */
    suspend fun check(
        context: Context,
        automatic: Boolean,
        notify: Boolean = automatic,
    ): Result<BetaUpdateCheckResult?> = withContext(Dispatchers.IO) {
        runCatching {
            if (automatic) {
                val last = context.dataStore.get(MimusicLastUpdateCheckKey, 0L)
                val now = System.currentTimeMillis()
                if (now - last < MIN_INTERVAL_MS) {
                    Timber.tag(TAG).d("update check throttled")
                    return@runCatching null
                }
            }

            val release = BetaUpdateApi.fetchBetaLatest()
            val available = UpdateCompare.isUpdateAvailable(
                localSha = BuildConfig.GIT_SHA,
                buildTimeMs = BuildConfig.BUILD_TIME_MS,
                releaseSha = release.commitSha,
                publishedAtMs = release.publishedAtMs,
                automatic = automatic,
            )
            Timber.tag(TAG).i(
                "beta-latest sha=%s local=%s available=%s automatic=%s",
                release.commitSha.take(7),
                BuildConfig.GIT_SHA.take(7),
                available,
                automatic,
            )

            context.dataStore.edit { it[MimusicLastUpdateCheckKey] = System.currentTimeMillis() }
            if (available && notify) {
                BetaUpdateNotifier.showAvailable(context, release.commitSha)
            }
            BetaUpdateCheckResult(release, available)
        }
    }
}

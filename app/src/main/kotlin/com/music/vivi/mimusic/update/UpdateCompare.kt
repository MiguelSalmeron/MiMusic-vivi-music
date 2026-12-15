package com.music.vivi.mimusic.update

/**
 * Pure rules for whether [beta-latest] should be offered over the installed build.
 */
object UpdateCompare {
    const val LOCAL_DEV_SHA = "dev"

    /**
     * @param automatic when true, local `"dev"` builds never prompt (manual check still can).
     */
    fun isUpdateAvailable(
        localSha: String,
        buildTimeMs: Long,
        releaseSha: String,
        publishedAtMs: Long,
        automatic: Boolean,
    ): Boolean {
        val local = localSha.trim()
        val remote = releaseSha.trim()
        if (remote.isEmpty()) return false
        if (automatic && local.equals(LOCAL_DEV_SHA, ignoreCase = true)) return false
        if (shaMatches(local, remote)) return false
        // When CI stamped BUILD_TIME_MS, require the release to be strictly newer.
        if (buildTimeMs > 0L && publishedAtMs <= buildTimeMs) return false
        return true
    }

    fun shaMatches(local: String, remote: String): Boolean {
        val a = local.trim().lowercase()
        val b = remote.trim().lowercase()
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        // Full vs abbreviated.
        return (a.length >= 7 && b.length >= 7) && (a.startsWith(b) || b.startsWith(a))
    }
}

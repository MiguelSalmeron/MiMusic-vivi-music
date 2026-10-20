package com.music.vivi.artwork

import java.security.MessageDigest

object ArtworkUrlNormalizer {
    private val googleSizeSuffix = Regex("=[wshd]\\d+.*$")
    private val googlePathSize = Regex("w\\d+-h\\d+")
    private val youtubeVideoId = Regex("/vi(?:_webp)?/([^/]+)/")

    fun isRemote(url: String?): Boolean =
        url?.startsWith("https://", ignoreCase = true) == true ||
            url?.startsWith("http://", ignoreCase = true) == true

    fun canonical(url: String): String {
        val videoId = youtubeVideoId.find(url)?.groupValues?.getOrNull(1)
        if (videoId != null) return "youtube:$videoId"

        val google = url.contains("googleusercontent.com", true) ||
            url.contains("ggpht.com", true) ||
            googleSizeSuffix.containsMatchIn(url) ||
            googlePathSize.containsMatchIn(url)
        if (google) {
            return url
                .replace(googleSizeSuffix, "")
                .replace(googlePathSize, "w-h")
        }
        return url
    }

    fun resourceKey(url: String): String = sha256(canonical(url))

    fun downloadCandidates(url: String): List<String> {
        val videoId = youtubeVideoId.find(url)?.groupValues?.getOrNull(1)
        if (videoId != null) {
            return listOf(
                "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg",
                url,
                "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            ).distinct()
        }

        val google = url.contains("googleusercontent.com", true) ||
            url.contains("ggpht.com", true) ||
            googleSizeSuffix.containsMatchIn(url) ||
            googlePathSize.containsMatchIn(url)
        if (google) {
            val resized = if (googlePathSize.containsMatchIn(url)) {
                url.replace(googlePathSize, "w1024-h1024")
            } else {
                "${url.replace(googleSizeSuffix, "")}=w1024-h1024-p-l90-rj"
            }
            return listOf(resized, url).distinct()
        }
        return listOf(url)
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

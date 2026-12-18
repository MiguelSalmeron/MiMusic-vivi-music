package com.music.vivi.mimusic

object ListenMetadataSanitizer {
    private val artist = Regex("UC[A-Za-z0-9_-]{22}")
    private val album = Regex("MPRE[A-Za-z0-9_-]+")

    fun artistId(raw: String?) = raw?.trim()?.takeIf(artist::matches)
    fun albumId(raw: String?) = raw?.trim()?.takeIf(album::matches)
}

data class ListenInventory(
    val total: Long = 0,
    val minutesMs: Long = 0,
    val eligible: Long = 0,
    val eligibleMs: Long = 0,
    val oldest: Long? = null,
    val newest: Long? = null,
    val pending: Long = 0,
    val pendingMs: Long = 0,
    val confirmed: Long = 0,
    val rejected: Long = 0,
    val unowned: Long = 0,
    val atRisk: Long = 0,
    val riskMs: Long = 0,
)

data class ListenMetadata(
    val title: String,
    val artist: String?,
    val artistId: String?,
    val albumId: String?,
    val albumName: String?,
    val thumbnailUrl: String?,
    val isVideo: Boolean,
    val contextName: String?,
)

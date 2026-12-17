package com.music.vivi.mimusic

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Room [Event.timestamp] is `LocalDateTime.now()` (wall clock) persisted as if it were UTC
 * ([com.music.vivi.db.Converters]). For Supabase `listened_at` we need a real UTC Instant:
 * interpret the wall clock in the device zone, then convert to Instant.
 */
object MimusicTime {
    private val namespace = UUID.fromString("36008009-36f7-4533-a4c8-a4584c06308d")

    fun legacyUuid(id: Long, songId: String, wallMs: Long, playTime: Long): String {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(ByteBuffer.allocate(16).putLong(namespace.mostSignificantBits).putLong(namespace.leastSignificantBits).array())
        val bytes = digest.digest("v1:$id:$songId:$wallMs:$playTime".toByteArray(Charsets.UTF_8))
        bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x50).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
        val buffer = ByteBuffer.wrap(bytes)
        return UUID(buffer.long, buffer.long).toString()
    }

    fun roomWallClockToUtcInstant(
        ts: LocalDateTime,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Instant = ts.atZone(zone).toInstant()

    fun roomWallClockToUtcMillis(
        ts: LocalDateTime,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = roomWallClockToUtcInstant(ts, zone).toEpochMilli()

    /** ISO-8601 instant with `Z` (or offset) suitable for PostgREST timestamptz. */
    fun roomWallClockToUtcIso(
        ts: LocalDateTime,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = roomWallClockToUtcInstant(ts, zone).toString()
}

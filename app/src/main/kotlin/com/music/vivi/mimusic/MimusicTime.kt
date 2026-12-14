package com.music.vivi.mimusic

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Room [Event.timestamp] is `LocalDateTime.now()` (wall clock) persisted as if it were UTC
 * ([com.music.vivi.db.Converters]). For Supabase `listened_at` we need a real UTC Instant:
 * interpret the wall clock in the device zone, then convert to Instant.
 */
object MimusicTime {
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

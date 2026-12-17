package com.music.vivi.mimusic

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MimusicPresenceTimestampTest {

    @Test
    fun parsesUtcOffsetAndZuluWithAndWithoutFractions() {
        val baseMs = Instant.parse("2026-12-16T20:15:30Z").toEpochMilli()

        assertEquals(baseMs, MimusicPresence.parseInstantMs("2026-12-16T20:15:30+00:00"))
        assertEquals(baseMs, MimusicPresence.parseInstantMs("2026-12-16T20:15:30Z"))
        assertEquals(baseMs, MimusicPresence.parseInstantMs("  2026-12-16T20:15:30+00:00  "))
        assertEquals(baseMs, MimusicPresence.parseInstantMs("2026-12-16T14:15:30-06:00"))
        assertEquals(baseMs, MimusicPresence.parseInstantMs("2026-12-16 20:15:30+00"))

        assertEquals(baseMs + 123L, MimusicPresence.parseInstantMs("2026-12-16T20:15:30.123456+00:00"))
        assertEquals(baseMs + 500L, MimusicPresence.parseInstantMs("2026-12-16T20:15:30.5Z"))
        assertEquals(baseMs + 123L, MimusicPresence.parseInstantMs("2026-12-16T20:15:30.123456789Z"))
        assertEquals(baseMs + 250L, MimusicPresence.parseInstantMs("2026-12-16 20:15:30.25+00"))
    }

    @Test
    fun returnsNullOnMalformedOrOffsetlessTimestamps() {
        assertNull(MimusicPresence.parseInstantMs(""))
        assertNull(MimusicPresence.parseInstantMs("   "))
        assertNull(MimusicPresence.parseInstantMs("not-a-timestamp"))
        assertNull(MimusicPresence.parseInstantMs("2026-12-16T20:15:30"))
    }

    @Test
    fun isLiveAcceptsPlusZeroOffsetAndRejectsStaleOrPaused() {
        val nowMs = Instant.parse("2026-12-16T20:15:40Z").toEpochMilli()
        val livePlusOffset = MimusicCloud.DevicePresence(
            deviceId = "desktop-1",
            isPlaying = true,
            updatedAt = "2026-12-16T20:15:30+00:00",
        )
        val liveZuluMicros = MimusicCloud.DevicePresence(
            deviceId = "desktop-1",
            isPlaying = true,
            updatedAt = "2026-12-16T20:15:30.123456Z",
        )
        val stale = livePlusOffset.copy(updatedAt = "2026-12-16T20:14:00+00:00")
        val paused = livePlusOffset.copy(isPlaying = false)

        assertTrue(MimusicPresence.isLive(livePlusOffset, nowMs))
        assertTrue(MimusicPresence.isLive(liveZuluMicros, nowMs))
        assertFalse(MimusicPresence.isLive(stale, nowMs))
        assertFalse(MimusicPresence.isLive(paused, nowMs))
    }

    @Test
    fun listenHereExtrapolatesWithPlusZeroOffsetAndNeverJumpsOnInvalidClientTimestamp() {
        val nowMs = Instant.parse("2026-12-16T20:15:40Z").toEpochMilli()
        val live = MimusicCloud.DevicePresence(
            deviceId = "desktop-1",
            videoId = "abc123",
            positionMs = 30_000,
            durationMs = 180_000,
            isPlaying = true,
            clientUpdatedAt = "2026-12-16T20:15:30+00:00",
            updatedAt = "2026-12-16T20:15:35+00:00",
        )
        assertEquals(40_000L, MimusicPresence.computeListenHerePositionMs(live, nowMs))

        val clamped = live.copy(positionMs = 175_000)
        assertEquals(180_000L, MimusicPresence.computeListenHerePositionMs(clamped, nowMs))

        // Corrupt/unparseable clientUpdatedAt must NOT extrapolate from epoch 0 (+57 years).
        val invalidClientTs = live.copy(clientUpdatedAt = "invalid")
        assertEquals(30_000L, MimusicPresence.computeListenHerePositionMs(invalidClientTs, nowMs))
    }
}

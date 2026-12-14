package com.music.vivi.mimusic

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class MimusicTimeTest {

    @Test
    fun managuaWallClockBecomesRealUtc() {
        val roomTs = LocalDateTime.of(2026, 12, 14, 10, 0)
        val zone = ZoneId.of("America/Managua")

        val instant = MimusicTime.roomWallClockToUtcInstant(roomTs, zone)
        val iso = MimusicTime.roomWallClockToUtcIso(roomTs, zone)

        assertEquals("2026-12-14T16:00:00Z", instant.toString())
        assertEquals("2026-12-14T16:00:00Z", iso)
        assertEquals(instant.toEpochMilli(), MimusicTime.roomWallClockToUtcMillis(roomTs, zone))
    }
}

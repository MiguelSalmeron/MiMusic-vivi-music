package com.music.lrclib

import com.music.lrclib.models.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedEditRetimerTest {

    @Test
    fun detectSpeedEdit_recognizesBracketsAndDashes() {
        val m1 = SpeedEditRetimer.detectSpeedEdit("Lovers Rock (Slowed + Reverb)")
        assertEquals(SpeedEditRetimer.SpeedEditMatch("Lovers Rock", SpeedEditRetimer.SpeedEditKind.SLOWED), m1)

        val m2 = SpeedEditRetimer.detectSpeedEdit("Memory Reboot [Super Slowed]")
        assertEquals(SpeedEditRetimer.SpeedEditMatch("Memory Reboot", SpeedEditRetimer.SpeedEditKind.SLOWED), m2)

        val m3 = SpeedEditRetimer.detectSpeedEdit("Rockefeller Street - Nightcore")
        assertEquals(SpeedEditRetimer.SpeedEditMatch("Rockefeller Street", SpeedEditRetimer.SpeedEditKind.SPED_UP), m3)

        val m4 = SpeedEditRetimer.detectSpeedEdit("After Dark (Sped Up)")
        assertEquals(SpeedEditRetimer.SpeedEditMatch("After Dark", SpeedEditRetimer.SpeedEditKind.SPED_UP), m4)

        assertNull(SpeedEditRetimer.detectSpeedEdit("Lovers Rock"))
    }

    @Test
    fun scaleLrcTimestamps_scalesLineWordAndEndTags() {
        val lrc = """
            [00:10.00]Hello world
            <Hello:10.0:11.0|world:11.0:12.0>
            <end:12000>
        """.trimIndent()

        val scaled = SpeedEditRetimer.scaleLrcTimestamps(lrc, 1.25)
        assertTrue(scaled.contains("[00:12.50]Hello world"))
        assertTrue(scaled.contains("<Hello:12.5:13.75|world:13.75:15.0>"))
        assertTrue(scaled.contains("<end:15000>"))
    }

    @Test
    fun selectOriginalSyncedLyrics_validatesDurationRatioAndPicksConsensus() {
        val hits = listOf(
            Track(
                id = 1,
                trackName = "Memory Reboot",
                artistName = "VØJ",
                duration = 200.0,
                plainLyrics = null,
                syncedLyrics = "[00:20.00]First line\n[00:40.00]Second line",
            ),
            Track(
                id = 2,
                trackName = "Memory Reboot",
                artistName = "Other",
                duration = 200.0,
                plainLyrics = null,
                syncedLyrics = "[00:20.00]Wrong artist",
            ),
        )

        val validSlowed = SpeedEditRetimer.selectOriginalSyncedLyrics(
            hits = hits,
            originalTitle = "Memory Reboot",
            artist = "VØJ",
            kind = SpeedEditRetimer.SpeedEditKind.SLOWED,
            currentDurationSec = 250.0, // ratio = 1.25
        )
        assertNotNull(validSlowed)
        assertTrue(validSlowed!!.contains("[00:25.00]First line"))
        assertTrue(validSlowed.contains("[00:50.00]Second line"))

        // Ratio <= 1.02 should be rejected for SLOWED
        val invalidRatio = SpeedEditRetimer.selectOriginalSyncedLyrics(
            hits = hits,
            originalTitle = "Memory Reboot",
            artist = "VØJ",
            kind = SpeedEditRetimer.SpeedEditKind.SLOWED,
            currentDurationSec = 190.0,
        )
        assertNull(invalidRatio)
    }
}

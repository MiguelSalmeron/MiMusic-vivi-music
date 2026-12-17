package com.music.vivi.playback

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class LockScreenPolishTest {
    @Test
    fun clockPatternFollowsSystem24HourSetting() {
        assertEquals("H:mm", lockScreenClockPattern(is24Hour = true))
        assertEquals("h:mm", lockScreenClockPattern(is24Hour = false))
    }

    @Test
    fun clockFormattingMatchesSystem24HourSetting() {
        val afternoon = LocalDateTime.of(2026, 12, 17, 14, 5)
        val midnight = LocalDateTime.of(2026, 12, 17, 0, 7)
        assertEquals("14:05", formatLockScreenClock(afternoon, is24Hour = true))
        assertEquals("2:05", formatLockScreenClock(afternoon, is24Hour = false))
        assertEquals("0:07", formatLockScreenClock(midnight, is24Hour = true))
        assertEquals("12:07", formatLockScreenClock(midnight, is24Hour = false))
    }
}

package com.music.vivi.mimusic.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCompareTest {
    @Test
    fun sameShaIsNotUpdate() {
        assertFalse(
            UpdateCompare.isUpdateAvailable(
                localSha = "abc1234deadbeef",
                buildTimeMs = 1_000,
                releaseSha = "abc1234deadbeef",
                publishedAtMs = 2_000,
                automatic = true,
            ),
        )
    }

    @Test
    fun differentShaNewerReleaseIsUpdate() {
        assertTrue(
            UpdateCompare.isUpdateAvailable(
                localSha = "1111111",
                buildTimeMs = 1_000,
                releaseSha = "2222222",
                publishedAtMs = 2_000,
                automatic = true,
            ),
        )
    }

    @Test
    fun differentShaButOlderReleaseIsNotUpdate() {
        assertFalse(
            UpdateCompare.isUpdateAvailable(
                localSha = "1111111",
                buildTimeMs = 5_000,
                releaseSha = "2222222",
                publishedAtMs = 4_000,
                automatic = true,
            ),
        )
    }

    @Test
    fun automaticDevNeverPrompts() {
        assertFalse(
            UpdateCompare.isUpdateAvailable(
                localSha = "dev",
                buildTimeMs = 0,
                releaseSha = "2222222",
                publishedAtMs = 9_000,
                automatic = true,
            ),
        )
    }

    @Test
    fun manualDevCanPromptWhenShaDiffers() {
        assertTrue(
            UpdateCompare.isUpdateAvailable(
                localSha = "dev",
                buildTimeMs = 0,
                releaseSha = "2222222",
                publishedAtMs = 9_000,
                automatic = false,
            ),
        )
    }

    @Test
    fun abbreviatedShaMatchesFull() {
        assertTrue(UpdateCompare.shaMatches("abcdef0", "abcdef0123456789"))
        assertTrue(UpdateCompare.shaMatches("abcdef0123456789", "abcdef0"))
    }
}

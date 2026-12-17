package com.music.vivi.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScreenCompatTest {
    @Test
    fun showWhenLockedIsNotUsedOnApi26() {
        assertFalse(canUseShowWhenLockedApi(26))
    }

    @Test
    fun showWhenLockedIsUsedFromApi27() {
        assertTrue(canUseShowWhenLockedApi(27))
        assertTrue(canUseShowWhenLockedApi(34))
    }
}

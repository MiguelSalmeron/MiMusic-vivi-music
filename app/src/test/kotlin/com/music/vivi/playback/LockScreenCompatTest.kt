package com.music.vivi.playback

import android.app.AppOpsManager
import org.junit.Assert.assertEquals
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

    @Test
    fun miuiOpAllowedMapsToGranted() {
        assertEquals(MiuiLockOpState.GRANTED, miuiOpStateForMode(AppOpsManager.MODE_ALLOWED))
    }

    @Test
    fun miuiOpIgnoredOrErroredMapsToDenied() {
        assertEquals(MiuiLockOpState.DENIED, miuiOpStateForMode(AppOpsManager.MODE_IGNORED))
        assertEquals(MiuiLockOpState.DENIED, miuiOpStateForMode(AppOpsManager.MODE_ERRORED))
    }

    @Test
    fun miuiOpDefaultOrUnknownMapsToUnknown() {
        assertEquals(MiuiLockOpState.UNKNOWN, miuiOpStateForMode(AppOpsManager.MODE_DEFAULT))
        assertEquals(MiuiLockOpState.UNKNOWN, miuiOpStateForMode(12345))
    }

    @Test
    fun miuiOpExceptionIsUnknownAndNotGranted() {
        val state = miuiOpStateFromResult(Result.failure(RuntimeException("no such method")))
        assertEquals(MiuiLockOpState.UNKNOWN, state)
        assertFalse(state == MiuiLockOpState.GRANTED)
    }

    @Test
    fun miuiOpNullResultIsUnknown() {
        assertEquals(MiuiLockOpState.UNKNOWN, miuiOpStateFromResult(Result.success(null)))
    }

    @Test
    fun lockScreenSwitchOnlyPersistsOnWhenPermissionsGranted() {
        assertTrue(lockScreenArtworkTargetValue(requested = true, allCorePermissionsGranted = true))
        assertFalse(lockScreenArtworkTargetValue(requested = true, allCorePermissionsGranted = false))
        assertFalse(lockScreenArtworkTargetValue(requested = false, allCorePermissionsGranted = true))
        assertFalse(lockScreenArtworkTargetValue(requested = false, allCorePermissionsGranted = false))
    }

    @Test
    fun launchThrottleAllowsFirstLaunchAndBlocksRapidRetries() {
        assertTrue(lockScreenLaunchThrottleAllows(nowElapsedMs = 10_000L, lastLaunchMs = 0L))
        assertFalse(lockScreenLaunchThrottleAllows(nowElapsedMs = 10_100L, lastLaunchMs = 10_000L))
        assertFalse(lockScreenLaunchThrottleAllows(nowElapsedMs = 10_299L, lastLaunchMs = 10_000L))
        assertTrue(lockScreenLaunchThrottleAllows(nowElapsedMs = 10_300L, lastLaunchMs = 10_000L))
    }

    @Test
    fun miuiLockStateCombinesOpsFailClosed() {
        assertEquals(
            MiuiLockOpState.GRANTED,
            combineMiuiLockOpStates(
                listOf(MiuiLockOpState.GRANTED, MiuiLockOpState.GRANTED),
            ),
        )
        assertEquals(
            MiuiLockOpState.DENIED,
            combineMiuiLockOpStates(
                listOf(MiuiLockOpState.GRANTED, MiuiLockOpState.DENIED),
            ),
        )
        assertEquals(
            MiuiLockOpState.UNKNOWN,
            combineMiuiLockOpStates(
                listOf(MiuiLockOpState.UNKNOWN, MiuiLockOpState.GRANTED),
            ),
        )
        assertEquals(
            MiuiLockOpState.UNKNOWN,
            combineMiuiLockOpStates(emptyList()),
        )
    }
}

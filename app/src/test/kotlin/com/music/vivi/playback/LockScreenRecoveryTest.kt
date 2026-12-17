package com.music.vivi.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScreenRecoveryTest {
    @Test
    fun dismissAntiBounceExpiresByTime() {
        val deadline = lockScreenDismissDeadline(nowElapsedMs = 10_000L)
        assertEquals(10_000L + LOCK_SCREEN_DISMISS_TTL_MS, deadline)
        assertTrue(lockScreenDismissBlocked(nowElapsedMs = 10_000L, dismissedUntilElapsedMs = deadline))
        assertTrue(lockScreenDismissBlocked(nowElapsedMs = deadline - 1L, dismissedUntilElapsedMs = deadline))
        assertFalse(lockScreenDismissBlocked(nowElapsedMs = deadline, dismissedUntilElapsedMs = deadline))
        assertFalse(lockScreenDismissBlocked(nowElapsedMs = deadline + 1L, dismissedUntilElapsedMs = deadline))
        assertFalse(lockScreenDismissBlocked(nowElapsedMs = 10_000L, dismissedUntilElapsedMs = 0L))
    }

    @Test
    fun selfHealClosesWhenDeviceIsUnlocked() {
        val reason = lockScreenExitReason(
            nowElapsedMs = 1_000L,
            visibleSinceElapsedMs = 0L,
            isInteractive = true,
            isKeyguardLocked = false,
            userPresent = false,
            forceShow = false,
        )
        assertEquals(LockScreenExitReason.UNLOCKED, reason)
    }

    @Test
    fun selfHealClosesOnUserPresentEvenInForceShow() {
        val reason = lockScreenExitReason(
            nowElapsedMs = 1_000L,
            visibleSinceElapsedMs = 0L,
            isInteractive = true,
            isKeyguardLocked = true,
            userPresent = true,
            forceShow = true,
        )
        assertEquals(LockScreenExitReason.USER_PRESENT, reason)
    }

    @Test
    fun selfHealClosesOnScreenOffEvenInForceShow() {
        val reason = lockScreenExitReason(
            nowElapsedMs = 1_000L,
            visibleSinceElapsedMs = 0L,
            isInteractive = false,
            isKeyguardLocked = true,
            userPresent = false,
            forceShow = true,
        )
        assertEquals(LockScreenExitReason.SCREEN_OFF, reason)
    }

    @Test
    fun selfHealClosesAfterMaxVisibleLifetime() {
        val start = 5_000L
        assertEquals(
            LockScreenExitReason.NONE,
            lockScreenExitReason(
                nowElapsedMs = start + LOCK_SCREEN_MAX_VISIBLE_MS - 1L,
                visibleSinceElapsedMs = start,
                isInteractive = true,
                isKeyguardLocked = true,
                userPresent = false,
                forceShow = false,
            ),
        )
        assertEquals(
            LockScreenExitReason.MAX_LIFETIME,
            lockScreenExitReason(
                nowElapsedMs = start + LOCK_SCREEN_MAX_VISIBLE_MS,
                visibleSinceElapsedMs = start,
                isInteractive = true,
                isKeyguardLocked = true,
                userPresent = false,
                forceShow = false,
            ),
        )
        assertEquals(
            LockScreenExitReason.MAX_LIFETIME,
            lockScreenExitReason(
                nowElapsedMs = start + LOCK_SCREEN_MAX_VISIBLE_MS,
                visibleSinceElapsedMs = start,
                isInteractive = true,
                isKeyguardLocked = false,
                userPresent = false,
                forceShow = true,
            ),
        )
    }

    @Test
    fun keptVisibleWhileLockedInteractiveBeforeMaxLifetime() {
        assertEquals(
            LockScreenExitReason.NONE,
            lockScreenExitReason(
                nowElapsedMs = 6_000L,
                visibleSinceElapsedMs = 5_000L,
                isInteractive = true,
                isKeyguardLocked = true,
                userPresent = false,
                forceShow = false,
            ),
        )
    }

    @Test
    fun pauseGraceEndsAfterThreeMinutes() {
        val pausedAt = 20_000L
        assertTrue(lockScreenPauseGraceActive(pausedAt, nowElapsedMs = pausedAt + LOCK_SCREEN_PAUSE_GRACE_MS))
        assertFalse(lockScreenPauseGraceActive(pausedAt, nowElapsedMs = pausedAt + LOCK_SCREEN_PAUSE_GRACE_MS + 1L))
        assertFalse(lockScreenPauseGraceActive(0L, nowElapsedMs = pausedAt))
    }

    @Test
    fun circuitBreakerTripsAfterThreeFailuresInWindow() {
        var state = resetLockScreenGuard()
        state = registerLockScreenFailure(state, nowMs = 1_000L, reason = "first", permissionSignature = "sig")
        assertFalse(isLockScreenSafeModeActive(state, nowMs = 1_000L))
        assertTrue(lockScreenLaunchAllowed(state, nowMs = 1_000L))

        state = registerLockScreenFailure(state, nowMs = 2_000L, reason = "second", permissionSignature = "sig")
        assertFalse(isLockScreenSafeModeActive(state, nowMs = 2_000L))
        assertEquals(2, state.failureTimestampsMs.size)

        state = registerLockScreenFailure(state, nowMs = 3_000L, reason = "third", permissionSignature = "sig")
        assertTrue(isLockScreenSafeModeActive(state, nowMs = 3_000L))
        assertEquals(3_000L + LOCK_SCREEN_SAFE_MODE_DURATION_MS, state.safeModeUntilMs)
        assertTrue(state.failureTimestampsMs.isEmpty())
        assertEquals(3_000L, state.lastFailureAtMs)
        assertEquals("third", state.lastFailureReason)
        assertFalse(lockScreenLaunchAllowed(state, nowMs = 3_000L))
    }

    @Test
    fun circuitBreakerIgnoresFailuresOutsideWindow() {
        var state = resetLockScreenGuard()
        state = registerLockScreenFailure(state, nowMs = 0L, reason = "old", permissionSignature = "sig")
        state = registerLockScreenFailure(
            state,
            nowMs = LOCK_SCREEN_FAILURE_WINDOW_MS + 1L,
            reason = "second",
            permissionSignature = "sig",
        )
        state = registerLockScreenFailure(
            state,
            nowMs = LOCK_SCREEN_FAILURE_WINDOW_MS + 2L,
            reason = "third",
            permissionSignature = "sig",
        )
        assertFalse(isLockScreenSafeModeActive(state, nowMs = LOCK_SCREEN_FAILURE_WINDOW_MS + 2L))
        assertEquals(2, state.failureTimestampsMs.size)
    }

    @Test
    fun safeModeEndsByExpiryAndAllowsLaunchesAgain() {
        var state = LockScreenGuardState(
            safeModeUntilMs = 10_000L,
            failureTimestampsMs = listOf(9_000L),
            lastFailureAtMs = 9_000L,
            lastFailureReason = "error",
            permissionSignature = "sig",
        )
        assertTrue(isLockScreenSafeModeActive(state, nowMs = 9_999L))
        assertFalse(lockScreenLaunchAllowed(state, nowMs = 9_999L))

        state = expireLockScreenSafeMode(state, nowMs = 10_000L)
        assertFalse(isLockScreenSafeModeActive(state, nowMs = 10_000L))
        assertEquals(0L, state.safeModeUntilMs)
        assertTrue(state.failureTimestampsMs.isEmpty())
        assertTrue(lockScreenLaunchAllowed(state, nowMs = 10_000L))
        assertEquals(9_000L, state.lastFailureAtMs)
        assertEquals("error", state.lastFailureReason)
    }

    @Test
    fun safeModeEndsWhenPermissionStateChanges() {
        val state = LockScreenGuardState(
            safeModeUntilMs = 50_000L,
            lastFailureReason = "error",
            permissionSignature = "overlay=true;miui=GRANTED",
        )
        val unchanged = clearSafeModeOnPermissionChange(state, "overlay=true;miui=GRANTED")
        assertTrue(isLockScreenSafeModeActive(unchanged, nowMs = 0L))

        val changed = clearSafeModeOnPermissionChange(state, "overlay=false;miui=GRANTED")
        assertFalse(isLockScreenSafeModeActive(changed, nowMs = 0L))
        assertEquals(0L, changed.safeModeUntilMs)
    }

    @Test
    fun manualResetClearsCountersAndSafeMode() {
        val tripped = LockScreenGuardState(
            failureTimestampsMs = listOf(1_000L, 2_000L),
            safeModeUntilMs = 99_000L,
            lastFailureAtMs = 2_000L,
            lastFailureReason = "error",
            pendingLaunchAtMs = 3_000L,
            permissionSignature = "sig",
        )
        val reset = resetLockScreenGuard()
        assertEquals(LockScreenGuardState(), reset)
        assertFalse(isLockScreenSafeModeActive(reset, nowMs = 0L))
        assertTrue(reset.failureTimestampsMs.isEmpty())
        assertNull(reset.lastFailureReason)
        assertEquals(0L, reset.pendingLaunchAtMs)
        assertEquals(0L, reset.lastFailureAtMs)
        assertTrue(tripped.safeModeUntilMs > 0L)
    }

    @Test
    fun pendingLaunchBlocksReentryUntilTimeoutAndExpiresIntoFailure() {
        val now = 10_000L
        var state = LockScreenGuardState(pendingLaunchAtMs = now)
        assertTrue(lockScreenLaunchPending(state, nowMs = now))
        assertFalse(lockScreenLaunchAllowed(state, nowMs = now + 1_000L))
        assertNull(lockScreenExpiredPendingFailure(state, nowMs = now + 1_000L, permissionSignature = "sig"))

        assertFalse(lockScreenLaunchPending(state, nowMs = now + LOCK_SCREEN_LAUNCH_CONFIRM_TIMEOUT_MS))
        val failed = lockScreenExpiredPendingFailure(
            state,
            nowMs = now + LOCK_SCREEN_LAUNCH_CONFIRM_TIMEOUT_MS,
            permissionSignature = "sig",
        )!!
        assertEquals(0L, failed.pendingLaunchAtMs)
        assertEquals(listOf(now + LOCK_SCREEN_LAUNCH_CONFIRM_TIMEOUT_MS), failed.failureTimestampsMs)
        assertEquals(LOCK_SCREEN_FAILURE_REASON_CONFIRM_TIMEOUT, failed.lastFailureReason)
    }

    @Test
    fun failureTimestampsEncodeAndDecodeRoundTrip() {
        val timestamps = listOf(1_000L, 2_000L, 3_000L)
        assertEquals(timestamps, decodeLockScreenFailures(encodeLockScreenFailures(timestamps)))
        assertTrue(decodeLockScreenFailures(null).isEmpty())
        assertTrue(decodeLockScreenFailures("").isEmpty())
        assertTrue(decodeLockScreenFailures("bad,123").containsExactly(123L))
    }

    @Test
    fun confirmedLaunchClearsPendingAndResetsFailureCounter() {
        val state = LockScreenGuardState(
            failureTimestampsMs = listOf(1_000L, 2_000L),
            lastFailureAtMs = 2_000L,
            lastFailureReason = "second",
            pendingLaunchAtMs = 3_000L,
            permissionSignature = "sig",
        )
        val confirmed = confirmLockScreenLaunch(state)
        assertEquals(0L, confirmed.pendingLaunchAtMs)
        assertTrue(confirmed.failureTimestampsMs.isEmpty())
        assertEquals(0L, confirmed.safeModeUntilMs)
        assertEquals(2_000L, confirmed.lastFailureAtMs)
        assertEquals("second", confirmed.lastFailureReason)
        assertEquals(confirmed, confirmLockScreenLaunch(confirmed))
    }

    @Test
    fun clearingPendingLaunchDoesNotTouchFailureCounter() {
        val state = LockScreenGuardState(
            failureTimestampsMs = listOf(1_000L, 2_000L),
            lastFailureAtMs = 2_000L,
            pendingLaunchAtMs = 3_000L,
        )
        val cleared = clearLockScreenPendingLaunch(state)
        assertEquals(0L, cleared.pendingLaunchAtMs)
        assertEquals(listOf(1_000L, 2_000L), cleared.failureTimestampsMs)
        assertEquals(2_000L, cleared.lastFailureAtMs)
        assertTrue(clearLockScreenPendingLaunch(cleared) === cleared)
    }

    @Test
    fun clockRollbackResetsCircuitBreakerState() {
        val tripped = LockScreenGuardState(
            failureTimestampsMs = listOf(9_000L, 9_500L),
            safeModeUntilMs = 100_000L,
            lastFailureAtMs = 10_000L,
            lastFailureReason = "error",
            pendingLaunchAtMs = 10_000L,
            permissionSignature = "sig",
        )
        assertEquals(
            LockScreenGuardState(),
            resetLockScreenGuardOnClockRollback(tripped, nowMs = 9_999L),
        )
        assertEquals(tripped, resetLockScreenGuardOnClockRollback(tripped, nowMs = 10_000L))
        assertEquals(tripped, resetLockScreenGuardOnClockRollback(tripped, nowMs = 11_000L))

        val pendingOnly = LockScreenGuardState(
            failureTimestampsMs = listOf(1_000L),
            pendingLaunchAtMs = 5_000L,
        )
        assertEquals(
            LockScreenGuardState(),
            resetLockScreenGuardOnClockRollback(pendingOnly, nowMs = 4_000L),
        )

        val failureInFuture = LockScreenGuardState(failureTimestampsMs = listOf(8_000L))
        assertEquals(
            LockScreenGuardState(),
            resetLockScreenGuardOnClockRollback(failureInFuture, nowMs = 7_000L),
        )
        assertEquals(LockScreenGuardState(), resetLockScreenGuardOnClockRollback(LockScreenGuardState(), nowMs = 1L))
    }

    private fun List<Long>.containsExactly(value: Long): Boolean = size == 1 && first() == value
}

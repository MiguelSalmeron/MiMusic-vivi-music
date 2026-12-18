/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.playback

internal const val LOCK_SCREEN_MAX_VISIBLE_MS = 10 * 60_000L
internal const val LOCK_SCREEN_PAUSE_GRACE_MS = 180_000L
internal const val LOCK_SCREEN_LAUNCH_CONFIRM_TIMEOUT_MS = 2_500L
internal const val LOCK_SCREEN_DISMISS_TTL_MS = 120_000L
internal const val LOCK_SCREEN_FAILURE_THRESHOLD = 3
internal const val LOCK_SCREEN_FAILURE_WINDOW_MS = 10 * 60_000L
internal const val LOCK_SCREEN_SAFE_MODE_DURATION_MS = 30 * 60_000L

internal const val LOCK_SCREEN_FAILURE_REASON_START_EXCEPTION = "start_exception"
internal const val LOCK_SCREEN_FAILURE_REASON_CONFIRM_TIMEOUT = "confirm_timeout"
internal const val LOCK_SCREEN_FAILURE_REASON_DEBUG = "debug_simulated"

internal const val ACTION_LOCK_SCREEN_RESET = "com.music.vivi.action.LOCK_SCREEN_RESET"

internal enum class LockScreenExitReason {
    NONE,
    UNLOCKED,
    USER_PRESENT,
    SCREEN_OFF,
    MAX_LIFETIME,
}

internal data class LockScreenGuardState(
    val failureTimestampsMs: List<Long> = emptyList(),
    val safeModeUntilMs: Long = 0L,
    val lastFailureAtMs: Long = 0L,
    val lastFailureReason: String? = null,
    val pendingLaunchAtMs: Long = 0L,
    val permissionSignature: String = "",
)

internal fun lockScreenDismissDeadline(nowElapsedMs: Long): Long =
    nowElapsedMs + LOCK_SCREEN_DISMISS_TTL_MS

internal fun lockScreenDismissBlocked(nowElapsedMs: Long, dismissedUntilElapsedMs: Long): Boolean =
    dismissedUntilElapsedMs > 0L && nowElapsedMs < dismissedUntilElapsedMs

internal fun lockScreenExitReason(
    nowElapsedMs: Long,
    visibleSinceElapsedMs: Long,
    isInteractive: Boolean,
    isKeyguardLocked: Boolean,
    userPresent: Boolean,
    forceShow: Boolean,
    maxVisibleMs: Long = LOCK_SCREEN_MAX_VISIBLE_MS,
): LockScreenExitReason = when {
    userPresent -> LockScreenExitReason.USER_PRESENT
    !isInteractive -> LockScreenExitReason.SCREEN_OFF
    !forceShow && !isKeyguardLocked -> LockScreenExitReason.UNLOCKED
    visibleSinceElapsedMs > 0L &&
        nowElapsedMs >= visibleSinceElapsedMs &&
        nowElapsedMs - visibleSinceElapsedMs >= maxVisibleMs -> LockScreenExitReason.MAX_LIFETIME
    else -> LockScreenExitReason.NONE
}

internal fun lockScreenPauseGraceActive(
    lastPausedElapsedMs: Long,
    nowElapsedMs: Long,
    graceMs: Long = LOCK_SCREEN_PAUSE_GRACE_MS,
): Boolean = lastPausedElapsedMs > 0L && nowElapsedMs - lastPausedElapsedMs <= graceMs

internal fun encodeLockScreenFailures(timestamps: List<Long>): String =
    timestamps.joinToString(",")

internal fun decodeLockScreenFailures(raw: String?): List<Long> =
    raw.orEmpty().split(',').mapNotNull { part -> part.trim().toLongOrNull() }

internal fun isLockScreenSafeModeActive(state: LockScreenGuardState, nowMs: Long): Boolean =
    state.safeModeUntilMs > nowMs

internal fun expireLockScreenSafeMode(state: LockScreenGuardState, nowMs: Long): LockScreenGuardState =
    if (state.safeModeUntilMs > 0L && nowMs >= state.safeModeUntilMs) {
        state.copy(safeModeUntilMs = 0L, failureTimestampsMs = emptyList())
    } else {
        state
    }

internal fun clearSafeModeOnPermissionChange(
    state: LockScreenGuardState,
    currentPermissionSignature: String,
): LockScreenGuardState =
    if (state.safeModeUntilMs > 0L &&
        state.permissionSignature.isNotBlank() &&
        currentPermissionSignature.isNotBlank() &&
        state.permissionSignature != currentPermissionSignature
    ) {
        state.copy(safeModeUntilMs = 0L, failureTimestampsMs = emptyList())
    } else {
        state
    }

internal fun lockScreenLaunchPending(state: LockScreenGuardState, nowMs: Long): Boolean =
    state.pendingLaunchAtMs > 0L &&
        nowMs >= state.pendingLaunchAtMs &&
        nowMs - state.pendingLaunchAtMs < LOCK_SCREEN_LAUNCH_CONFIRM_TIMEOUT_MS

internal fun lockScreenLaunchAllowed(state: LockScreenGuardState, nowMs: Long): Boolean =
    !isLockScreenSafeModeActive(state, nowMs) && !lockScreenLaunchPending(state, nowMs)

internal fun registerLockScreenFailure(
    state: LockScreenGuardState,
    nowMs: Long,
    reason: String,
    permissionSignature: String,
): LockScreenGuardState {
    val recent = state.failureTimestampsMs
        .filter { timestamp -> nowMs - timestamp in 0L..LOCK_SCREEN_FAILURE_WINDOW_MS } + nowMs
    val triggerSafeMode = recent.size >= LOCK_SCREEN_FAILURE_THRESHOLD
    return state.copy(
        failureTimestampsMs = if (triggerSafeMode) emptyList() else recent.sorted(),
        safeModeUntilMs = if (triggerSafeMode) {
            maxOf(state.safeModeUntilMs, nowMs + LOCK_SCREEN_SAFE_MODE_DURATION_MS)
        } else {
            state.safeModeUntilMs
        },
        lastFailureAtMs = nowMs,
        lastFailureReason = reason,
        pendingLaunchAtMs = 0L,
        permissionSignature = permissionSignature,
    )
}

internal fun lockScreenExpiredPendingFailure(
    state: LockScreenGuardState,
    nowMs: Long,
    permissionSignature: String,
): LockScreenGuardState? =
    if (state.pendingLaunchAtMs > 0L &&
        nowMs - state.pendingLaunchAtMs >= LOCK_SCREEN_LAUNCH_CONFIRM_TIMEOUT_MS
    ) {
        registerLockScreenFailure(
            state = state,
            nowMs = nowMs,
            reason = LOCK_SCREEN_FAILURE_REASON_CONFIRM_TIMEOUT,
            permissionSignature = permissionSignature,
        )
    } else {
        null
    }

internal fun confirmLockScreenLaunch(state: LockScreenGuardState): LockScreenGuardState =
    state.copy(pendingLaunchAtMs = 0L, failureTimestampsMs = emptyList())

internal fun clearLockScreenPendingLaunch(state: LockScreenGuardState): LockScreenGuardState =
    if (state.pendingLaunchAtMs == 0L) state else state.copy(pendingLaunchAtMs = 0L)

internal fun resetLockScreenGuardOnClockRollback(
    state: LockScreenGuardState,
    nowMs: Long,
): LockScreenGuardState {
    val recordedInFuture = state.lastFailureAtMs > nowMs ||
        state.pendingLaunchAtMs > nowMs ||
        state.failureTimestampsMs.any { timestamp -> timestamp > nowMs }
    return if (recordedInFuture) resetLockScreenGuard() else state
}

internal fun resetLockScreenGuard(): LockScreenGuardState = LockScreenGuardState()

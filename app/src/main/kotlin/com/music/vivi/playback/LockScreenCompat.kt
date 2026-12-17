package com.music.vivi.playback

import android.app.AppOpsManager
import android.os.Build

internal fun canUseShowWhenLockedApi(sdkInt: Int): Boolean =
    sdkInt >= Build.VERSION_CODES.O_MR1

enum class MiuiLockOpState { GRANTED, DENIED, UNKNOWN }

internal fun miuiOpStateForMode(mode: Int): MiuiLockOpState = when (mode) {
    AppOpsManager.MODE_ALLOWED -> MiuiLockOpState.GRANTED
    AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> MiuiLockOpState.DENIED
    else -> MiuiLockOpState.UNKNOWN
}

internal fun miuiOpStateFromResult(result: Result<Int?>): MiuiLockOpState =
    result.fold(
        onSuccess = { mode -> mode?.let(::miuiOpStateForMode) ?: MiuiLockOpState.UNKNOWN },
        onFailure = { MiuiLockOpState.UNKNOWN },
    )

internal fun combineMiuiLockOpStates(states: List<MiuiLockOpState>): MiuiLockOpState = when {
    states.isNotEmpty() && states.all { it == MiuiLockOpState.GRANTED } -> MiuiLockOpState.GRANTED
    states.any { it == MiuiLockOpState.DENIED } -> MiuiLockOpState.DENIED
    else -> MiuiLockOpState.UNKNOWN
}

internal fun lockScreenArtworkTargetValue(
    requested: Boolean,
    allCorePermissionsGranted: Boolean,
): Boolean = requested && allCorePermissionsGranted

internal fun lockScreenLaunchThrottleAllows(nowElapsedMs: Long, lastLaunchMs: Long): Boolean =
    lastLaunchMs == 0L || nowElapsedMs - lastLaunchMs >= LOCK_SCREEN_LAUNCH_THROTTLE_MS

internal const val LOCK_SCREEN_LAUNCH_THROTTLE_MS = 300L

package com.music.vivi.playback

import android.app.AppOpsManager
import android.os.Build
import com.music.vivi.widget.MusicWidgetReceiver
import com.music.vivi.widget.TurntableWidgetReceiver
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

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

internal const val WIDGET_ACTION_PREFIX = "com.music.vivi.widget."

internal fun isAllowedMusicServiceAction(action: String?): Boolean = when (action) {
    MusicWidgetReceiver.ACTION_PLAY_PAUSE,
    MusicWidgetReceiver.ACTION_LIKE,
    MusicWidgetReceiver.ACTION_NEXT,
    MusicWidgetReceiver.ACTION_PREVIOUS,
    MusicWidgetReceiver.ACTION_UPDATE_WIDGET,
    TurntableWidgetReceiver.ACTION_UPDATE_TURNTABLE_WIDGET,
    -> true
    else -> false
}

internal data class LockScreenLayoutMetrics(
    val coverSizeDp: Float,
    val clockFontSizeSp: Float,
    val clockLineHeightSp: Float,
    val scrollable: Boolean,
)

internal fun lockScreenLayoutMetrics(
    widthDp: Float,
    heightDp: Float,
    fontScale: Float,
): LockScreenLayoutMetrics {
    val safeWidth = widthDp.coerceAtLeast(1f)
    val safeHeight = heightDp.coerceAtLeast(1f)
    val cover = minOf(safeWidth * 0.84f, safeHeight * 0.45f).coerceAtLeast(96f)
    val baseClock = minOf(82f, safeWidth * 0.24f).coerceAtLeast(32f)
    val scale = fontScale.coerceAtLeast(1f)
    val clock = baseClock * (minOf(scale, 1.15f) / scale)
    return LockScreenLayoutMetrics(
        coverSizeDp = cover,
        clockFontSizeSp = clock,
        clockLineHeightSp = clock * 1.05f,
        scrollable = safeHeight < 600f || safeWidth > safeHeight || scale > 1.3f,
    )
}

internal fun lockScreenClockPattern(is24Hour: Boolean): String =
    if (is24Hour) "H:mm" else "h:mm"

internal fun formatLockScreenClock(now: LocalDateTime, is24Hour: Boolean): String =
    now.format(DateTimeFormatter.ofPattern(lockScreenClockPattern(is24Hour)))

internal const val LOCK_SCREEN_COVER_PLAYING_SCALE = 1f
internal const val LOCK_SCREEN_COVER_PAUSED_SCALE = 0.86f

internal fun lockScreenCoverScale(playing: Boolean): Float =
    if (playing) LOCK_SCREEN_COVER_PLAYING_SCALE else LOCK_SCREEN_COVER_PAUSED_SCALE

internal fun lockScreenAnimationsEnabled(animatorDurationScale: Float): Boolean =
    animatorDurationScale > 0f

internal const val LOCK_SCREEN_CROSSFADE_MS = 350

internal fun lockScreenCrossfadeDurationMs(animationsEnabled: Boolean): Int =
    if (animationsEnabled) LOCK_SCREEN_CROSSFADE_MS else 0

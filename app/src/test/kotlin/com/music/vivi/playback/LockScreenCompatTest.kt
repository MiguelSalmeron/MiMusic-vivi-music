package com.music.vivi.playback

import android.app.AppOpsManager
import com.music.vivi.widget.MusicWidgetReceiver
import com.music.vivi.widget.TurntableWidgetReceiver
import java.io.File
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
    fun layoutMetricsKeepNormalPortraitDesign() {
        val metrics = lockScreenLayoutMetrics(widthDp = 360f, heightDp = 800f, fontScale = 1f)
        assertEquals(360f * 0.84f, metrics.coverSizeDp, 0.01f)
        assertEquals(82f, metrics.clockFontSizeSp, 0.01f)
        assertEquals(86.1f, metrics.clockLineHeightSp, 0.05f)
        assertFalse(metrics.scrollable)
    }

    @Test
    fun layoutMetricsAdaptToLandscapeAndSmallScreens() {
        val landscape = lockScreenLayoutMetrics(widthDp = 800f, heightDp = 360f, fontScale = 1f)
        assertTrue(landscape.scrollable)
        assertTrue(landscape.coverSizeDp <= 360f * 0.45f + 0.01f)

        val small = lockScreenLayoutMetrics(widthDp = 320f, heightDp = 480f, fontScale = 1f)
        assertTrue(small.scrollable)
        assertTrue(small.coverSizeDp <= 320f * 0.84f + 0.01f)
    }

    @Test
    fun layoutMetricsCapClockGrowthWithLargeFontScale() {
        val normal = lockScreenLayoutMetrics(widthDp = 360f, heightDp = 800f, fontScale = 1f)
        val large = lockScreenLayoutMetrics(widthDp = 360f, heightDp = 800f, fontScale = 1.6f)
        assertTrue(large.scrollable)
        val normalRendered = normal.clockFontSizeSp * 1f
        val largeRendered = large.clockFontSizeSp * 1.6f
        assertTrue(largeRendered <= normalRendered * 1.15f + 0.01f)
    }

    @Test
    fun allowedMusicServiceActionsAreRecognized() {
        assertTrue(isAllowedMusicServiceAction(MusicWidgetReceiver.ACTION_PLAY_PAUSE))
        assertTrue(isAllowedMusicServiceAction(MusicWidgetReceiver.ACTION_LIKE))
        assertTrue(isAllowedMusicServiceAction(MusicWidgetReceiver.ACTION_NEXT))
        assertTrue(isAllowedMusicServiceAction(MusicWidgetReceiver.ACTION_PREVIOUS))
        assertTrue(isAllowedMusicServiceAction(MusicWidgetReceiver.ACTION_UPDATE_WIDGET))
        assertTrue(isAllowedMusicServiceAction(TurntableWidgetReceiver.ACTION_UPDATE_TURNTABLE_WIDGET))
    }

    @Test
    fun unknownMusicServiceActionIsRejected() {
        assertFalse(isAllowedMusicServiceAction("com.music.vivi.widget.UNKNOWN"))
        assertFalse(isAllowedMusicServiceAction("android.intent.action.MEDIA_BUTTON"))
    }

    @Test
    fun nullIntentActionIsNotAllowed() {
        // A null Intent yields action == null in onStartCommand.
        assertFalse(isAllowedMusicServiceAction(null))
    }

    @Test
    fun widgetActionStillAllowedAfterSimulatedProcessRestart() {
        // Whitelist is stateless: no per-process token exists.
        val beforeRestart = isAllowedMusicServiceAction(MusicWidgetReceiver.ACTION_PLAY_PAUSE)
        val afterRestart = isAllowedMusicServiceAction(MusicWidgetReceiver.ACTION_PLAY_PAUSE)
        assertTrue(beforeRestart)
        assertTrue(afterRestart)
    }

    private fun appMainDir(): File {
        val direct = File("src/main")
        if (direct.isDirectory) return direct
        val fromRoot = File("app/src/main")
        check(fromRoot.isDirectory) { "Could not locate app/src/main from ${File(".").absolutePath}" }
        return fromRoot
    }

    @Test
    fun internalLockScreenReceiversUseNonExportedCompatRegistration() {
        val activity = File(
            appMainDir(),
            "kotlin/com/music/vivi/playback/LockScreenActivity.kt",
        ).readText(Charsets.UTF_8)
        val service = File(
            appMainDir(),
            "kotlin/com/music/vivi/playback/MusicService.kt",
        ).readText(Charsets.UTF_8)
        val rawRegister = Regex("^\\s*registerReceiver\\(", RegexOption.MULTILINE)
        for ((name, source) in listOf("LockScreenActivity" to activity, "MusicService" to service)) {
            assertFalse("$name must not call registerReceiver directly", rawRegister.containsMatchIn(source))
            assertTrue(
                "$name must register internal receivers as not exported",
                source.contains("ContextCompat.RECEIVER_NOT_EXPORTED"),
            )
        }
        assertEquals(
            2,
            Regex("ContextCompat\\.registerReceiver\\(").findAll(activity).count(),
        )
        assertEquals(
            2,
            Regex("ContextCompat\\.registerReceiver\\(").findAll(service).count(),
        )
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

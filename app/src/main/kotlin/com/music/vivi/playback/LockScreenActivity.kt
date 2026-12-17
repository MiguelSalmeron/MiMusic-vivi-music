/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.playback

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.music.vivi.R
import com.music.vivi.constants.LockScreenArtworkKey
import com.music.vivi.extensions.currentMetadata
import com.music.vivi.extensions.togglePlayPause
import com.music.vivi.utils.ViviPrefCache
import timber.log.Timber
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class LockScreenActivity : ComponentActivity() {
    private var bound = false
    private var musicService: MusicService? = null
    private var player: Player? = null
    private var forceShow = false
    private var visibleSinceElapsedMs = 0L
    private var finishingForDismiss = false
    private val handler = Handler(Looper.getMainLooper())

    private val progressTicker = object : Runnable {
        override fun run() {
            val active = player ?: return
            if (active.isPlaying) {
                positionMs = active.currentPosition.coerceAtLeast(0L)
                val rawDuration = active.duration
                if (rawDuration > 0L) durationMs = rawDuration
                handler.postDelayed(this, 500L)
            }
        }
    }

    private val lockStateTicker = object : Runnable {
        override fun run() {
            if (handleSelfHeal()) return
            handler.postDelayed(this, LOCK_STATE_POLL_MS)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            render(player)
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = (binder as? MusicService.MusicBinder)?.service ?: return
            musicService = service
            val active = try {
                service.player
            } catch (_: UninitializedPropertyAccessException) {
                if (!forceShow) finishWithoutTransition()
                return
            }
            player = active
            active.addListener(listener)
            render(active)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            player?.removeListener(listener)
            player = null
            musicService = null
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_USER_PRESENT -> {
                    finishingForDismiss = false
                    resetLockCycleState()
                    finishWithoutTransition()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    finishingForDismiss = false
                    resetLockCycleState()
                    finishWithoutTransition()
                }
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                -> publishClock()
            }
        }
    }

    private val resetReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_LOCK_SCREEN_RESET) return
            Timber.tag(TAG).d("Lock screen artwork closing: manual reset")
            finishingForDismiss = false
            resetLockCycleState()
            finishWithoutTransition()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        forceShow = intent.getBooleanExtra(EXTRA_FORCE, false)
        LockScreenGuard.confirmLaunch(this)
        publishClock()
        publishAnimationsEnabled()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            setInheritShowWhenLocked(true)
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        val resetFilter = IntentFilter(ACTION_LOCK_SCREEN_RESET)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemReceiver, filter, RECEIVER_NOT_EXPORTED)
            registerReceiver(resetReceiver, resetFilter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(systemReceiver, filter)
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(resetReceiver, resetFilter)
        }
        setContent { IosLockScreenContent(host = this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        forceShow = intent.getBooleanExtra(EXTRA_FORCE, false)
        LockScreenGuard.confirmLaunch(this)
        publishClock()
        player?.let { render(it) }
    }

    override fun onStart() {
        super.onStart()
        visibleSinceElapsedMs = SystemClock.elapsedRealtime()
        isVisible = true
        publishClock()
        bound = bindService(
            Intent(this, MusicService::class.java),
            connection,
            BIND_AUTO_CREATE,
        )
    }

    override fun onResume() {
        super.onResume()
        publishAnimationsEnabled()
        LockScreenGuard.confirmLaunch(this)
        handler.removeCallbacks(lockStateTicker)
        if (handleSelfHeal()) return
        handler.postDelayed(lockStateTicker, LOCK_STATE_POLL_MS)
    }

    override fun onPause() {
        handler.removeCallbacks(lockStateTicker)
        super.onPause()
        if (getSystemService(PowerManager::class.java)?.isInteractive == false) {
            finishingForDismiss = false
            finishWithoutTransition()
        }
    }

    override fun onStop() {
        isVisible = false
        visibleSinceElapsedMs = 0L
        handler.removeCallbacks(lockStateTicker)
        handler.removeCallbacks(progressTicker)
        if (bound) {
            player?.removeListener(listener)
            player = null
            musicService = null
            unbindService(connection)
            bound = false
        }
        super.onStop()
        if (!isChangingConfigurations) {
            finishWithoutTransition()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(lockStateTicker)
        handler.removeCallbacks(progressTicker)
        isVisible = false
        visibleSinceElapsedMs = 0L
        runCatching { unregisterReceiver(systemReceiver) }
        runCatching { unregisterReceiver(resetReceiver) }
        LockScreenGuard.clearPendingLaunch(this)
        resetLaunchThrottle()
        if (!finishingForDismiss) resetLockCycleDismissal()
        super.onDestroy()
    }

    private fun handleSelfHeal(): Boolean {
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive == true
        val keyguard = getSystemService(KeyguardManager::class.java)
        deviceUnlocked = keyguard?.isDeviceLocked == false
        val reason = lockScreenExitReason(
            nowElapsedMs = SystemClock.elapsedRealtime(),
            visibleSinceElapsedMs = visibleSinceElapsedMs,
            isInteractive = interactive,
            isKeyguardLocked = keyguard?.isKeyguardLocked != false,
            userPresent = false,
            forceShow = forceShow,
        )
        if (reason == LockScreenExitReason.NONE) return false
        Timber.tag(TAG).d("Lock screen artwork closing: %s", reason)
        finishingForDismiss = false
        finishWithoutTransition()
        return true
    }

    private fun render(active: Player) {
        val idle = active.playbackState == Player.STATE_IDLE ||
            active.playbackState == Player.STATE_ENDED ||
            active.mediaItemCount == 0
        if (idle && !forceShow) {
            finishWithoutTransition()
            return
        }
        val meta = active.currentMetadata
        val sessionMeta = active.mediaMetadata
        trackTitle = meta?.title?.takeIf { it.isNotBlank() }
            ?: sessionMeta.displayTitle?.toString()?.takeIf { it.isNotBlank() }
            ?: sessionMeta.title?.toString().orEmpty()
        artist = meta?.artists?.joinToString { it.name }
            ?: sessionMeta.artist?.toString().orEmpty()
        artwork = meta?.thumbnailUrl ?: sessionMeta.artworkUri?.toString()
        playing = active.isPlaying
        liked = musicService?.isCurrentSongLiked() == true
        val rawDuration = active.duration
        durationMs = if (rawDuration > 0L) rawDuration else 0L
        positionMs = active.currentPosition.coerceAtLeast(0L)

        handler.removeCallbacks(progressTicker)
        if (playing) {
            handler.postDelayed(progressTicker, 500L)
        }
    }

    private fun publishClock() {
        val now = LocalDateTime.now()
        clock = formatLockScreenClock(now, DateFormat.is24HourFormat(this))
        val rawDate = now.format(dateFormatterForLocale(Locale.getDefault()))
        dateLine = rawDate.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
        }
    }

    private fun publishAnimationsEnabled() {
        val animatorScale = Settings.Global.getFloat(
            contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        animationsEnabled = lockScreenAnimationsEnabled(animatorScale)
    }

    fun toggle() {
        player?.togglePlayPause()
    }

    fun next() {
        player?.seekToNext()
    }

    fun previous() {
        player?.seekToPrevious()
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceIn(0L, durationMs.coerceAtLeast(0L))
        positionMs = target
        player?.seekTo(target)
    }

    fun toggleLike() {
        liked = !liked
        musicService?.toggleLike()
    }

    fun dismissToSystemLockScreen() {
        finishingForDismiss = true
        LockScreenGuard.clearPendingLaunch(this)
        dismissedForCurrentLockCycle = true
        finishWithoutTransition()
    }

    private fun finishWithoutTransition() {
        if (!isFinishing) finishAndRemoveTask()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    fun requestUnlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isKeyguardLocked) {
            finishWithoutTransition()
            return
        }
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    finishWithoutTransition()
                }
            },
        )
    }

    companion object {
        private const val TAG = "LockScreen"
        private const val EXTRA_FORCE = "force"
        private const val LOCK_STATE_POLL_MS = 1000L

        private val visible = AtomicBoolean(false)

        var isVisible: Boolean
            get() = visible.get()
            set(value) {
                visible.set(value)
            }

        @Volatile
        private var dismissedUntilElapsedMs: Long = 0L

        var dismissedForCurrentLockCycle: Boolean
            get() = lockScreenDismissBlocked(SystemClock.elapsedRealtime(), dismissedUntilElapsedMs)
            private set(value) {
                dismissedUntilElapsedMs = if (value) {
                    lockScreenDismissDeadline(SystemClock.elapsedRealtime())
                } else {
                    0L
                }
            }

        private val lastLaunchElapsed = AtomicLong(0L)

        var trackTitle by mutableStateOf("")
        var artist by mutableStateOf("")
        var artwork by mutableStateOf<String?>(null)
        var playing by mutableStateOf(false)
        var liked by mutableStateOf(false)
        var deviceUnlocked by mutableStateOf(false)
        var clock by mutableStateOf("")
        var dateLine by mutableStateOf("")
        var positionMs by mutableLongStateOf(0L)
        var durationMs by mutableLongStateOf(0L)
        var animationsEnabled by mutableStateOf(true)

        private fun dateFormatterForLocale(locale: Locale): DateTimeFormatter =
            if (locale.language == "es") {
                DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", locale)
            } else {
                DateTimeFormatter.ofPattern("EEEE, MMMM d", locale)
            }

        fun resetLockCycleDismissal() {
            dismissedUntilElapsedMs = 0L
        }

        fun resetLaunchThrottle() {
            lastLaunchElapsed.set(0L)
        }

        fun resetLockCycleState() {
            visible.set(false)
            lastLaunchElapsed.set(0L)
            dismissedUntilElapsedMs = 0L
        }

        fun show(context: Context) {
            if (isVisible || dismissedForCurrentLockCycle) return
            if (ViviPrefCache.get(LockScreenArtworkKey) == false) return
            if (!overlayPermissionGranted(context)) {
                // Background activity launch (BAL) check.
                // Confirmed in Android 15 docs
                // (developer.android.com/about/versions/15/behavior-changes-15):
                // - "Restrictions on starting foreground services while an app holds the
                //   SYSTEM_ALERT_WINDOW permission": the visible-overlay requirement narrows
                //   the SAW exemption for starting FOREGROUND SERVICES from the background.
                // - "Secured background activity launches": PendingIntent creators block BAL
                //   by default and non-visible windows no longer count for BAL. SAW remains
                //   listed as an activity BAL exemption in Android's background-starts guide.
                // Not confirmed: that an activity started here (from the notification-listener
                // service in the background, with SAW granted) is always allowed on every
                // Android 15/OEM build. The canDrawOverlays check above and the try/catch
                // around startActivity keep the worst case passive: keep the normal
                // MediaStyle notification and skip the overlay.
                Timber.tag(TAG).d("Lock screen artwork skipped: overlay permission not granted")
                return
            }

            val now = SystemClock.elapsedRealtime()
            val last = lastLaunchElapsed.get()
            if (!lockScreenLaunchThrottleAllows(now, last)) return
            if (!lastLaunchElapsed.compareAndSet(last, now)) return

            val state = LockScreenGuard.resolveState(context)
            if (!lockScreenLaunchAllowed(state, System.currentTimeMillis())) {
                Timber.tag(TAG).d(
                    "Lock screen artwork skipped: safeModeUntil=%d pendingLaunch=%d",
                    state.safeModeUntilMs,
                    state.pendingLaunchAtMs,
                )
                return
            }

            LockScreenGuard.markLaunchPending(context)
            val launch = Intent(context, LockScreenActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
            }
            try {
                context.startActivity(launch)
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Lock screen startActivity blocked; keeping media notification")
                LockScreenGuard.recordFailure(context, LOCK_SCREEN_FAILURE_REASON_START_EXCEPTION)
            }
        }
    }
}

private fun isXiaomiDevice(): Boolean =
    Build.MANUFACTURER.equals("xiaomi", ignoreCase = true) ||
        Build.BRAND.equals("redmi", ignoreCase = true) ||
        Build.BRAND.equals("poco", ignoreCase = true)

fun overlayPermissionGranted(context: Context): Boolean = Settings.canDrawOverlays(context)

fun miuiLockPermissionState(context: Context): MiuiLockOpState {
    if (!isXiaomiDevice()) return MiuiLockOpState.GRANTED
    return combineMiuiLockOpStates(
        listOf(resolveMiuiOpState(context, 10020), resolveMiuiOpState(context, 10021)),
    )
}

fun miuiLockPermissionsGranted(context: Context): Boolean =
    miuiLockPermissionState(context) == MiuiLockOpState.GRANTED

fun batteryOptimizationIgnored(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName) == true

fun lockScreenAllCorePermissionsGranted(context: Context): Boolean =
    overlayPermissionGranted(context) && miuiLockPermissionsGranted(context)

private fun resolveMiuiOpState(context: Context, op: Int): MiuiLockOpState {
    val result = runCatching {
        val appOps = context.getSystemService(AppOpsManager::class.java)
            ?: return@runCatching null
        val method = AppOpsManager::class.java.getMethod(
            "checkOpNoThrow",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            String::class.java,
        )
        method.invoke(appOps, op, Process.myUid(), context.packageName) as? Int
    }
    if (result.isFailure) {
        Timber.tag("LockScreen").w(result.exceptionOrNull(), "Could not check MIUI op %d", op)
    }
    return miuiOpStateFromResult(result)
}

fun openOverlayPermissionSettings(context: Context) {
    val intents = listOf(
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        },
    )
    launchFirstValidSettingsIntent(context, intents)
}

fun openMiuiLockPermissionSettings(context: Context) {
    val intents = listOf(
        Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity",
            )
            putExtra("extra_pkgname", context.packageName)
        },
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        },
    )
    launchFirstValidSettingsIntent(context, intents)
}

fun openBatteryOptimizationSettings(context: Context) {
    val intents = listOf(
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        },
    )
    launchFirstValidSettingsIntent(context, intents)
}

private fun launchFirstValidSettingsIntent(context: Context, intents: List<Intent>) {
    for (intent in intents) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (error: Exception) {
            Timber.tag("LockScreen").w(
                error,
                "Settings intent could not be launched: %s",
                intent.action ?: intent.component?.flattenToShortString(),
            )
        }
    }
}

@Composable
private fun IosLockScreenContent(host: LockScreenActivity) {
    val title = LockScreenActivity.trackTitle
    val artist = LockScreenActivity.artist
    val artwork = LockScreenActivity.artwork
    val playing = LockScreenActivity.playing
    val liked = LockScreenActivity.liked
    val clock = LockScreenActivity.clock
    val dateLine = LockScreenActivity.dateLine
    val positionMs = LockScreenActivity.positionMs
    val durationMs = LockScreenActivity.durationMs
    val deviceUnlocked = LockScreenActivity.deviceUnlocked
    val pendingNotifications by LockScreenNotificationService.pendingCount.collectAsState()
    val unlockActionLabel = stringResource(R.string.lock_screen_unlock)
    val dismissActionLabel = stringResource(R.string.lock_screen_dismiss)

    val targetCoverScale = lockScreenCoverScale(playing)
    // animateFloatAsState starts at its target value, so opening the cover never animates
    // its first frame. With system animations disabled, skip the animation entirely.
    val coverScale = if (LockScreenActivity.animationsEnabled) {
        animateFloatAsState(
            targetValue = targetCoverScale,
            animationSpec = spring(
                dampingRatio = 0.6f,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "iosCoverScale",
        ).value
    } else {
        targetCoverScale
    }

    val coverShape = RoundedCornerShape(22.dp)
    val glassCardShape = RoundedCornerShape(28.dp)
    val scrollState = rememberScrollState()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(unlockActionLabel) {
                        host.requestUnlock()
                        true
                    },
                    CustomAccessibilityAction(dismissActionLabel) {
                        host.dismissToSystemLockScreen()
                        true
                    },
                )
            },
    ) {
        val layout = lockScreenLayoutMetrics(
            widthDp = maxWidth.value,
            heightDp = maxHeight.value,
            fontScale = LocalDensity.current.fontScale,
        )
        // When the content scrolls, vertical drags go to scrollable first, so the swipe
        // gesture is limited to the top overlay below. Normal screens keep full-screen swipe.
        var verticalDrag by remember { mutableFloatStateOf(0f) }
        val swipeModifier = Modifier.pointerInput(host) {
            detectVerticalDragGestures(
                onVerticalDrag = { _, amount ->
                    verticalDrag += amount
                    when {
                        verticalDrag < -140f -> {
                            verticalDrag = 0f
                            host.requestUnlock()
                        }
                        verticalDrag > 160f -> {
                            verticalDrag = 0f
                            host.dismissToSystemLockScreen()
                        }
                    }
                },
                onDragEnd = { verticalDrag = 0f },
                onDragCancel = { verticalDrag = 0f },
            )
        }
        LockScreenCrossfadedBackdrop(
            imageUrl = artwork,
            animationsEnabled = LockScreenActivity.animationsEnabled,
            modifier = Modifier.fillMaxSize(),
        )

        // iOS depth tint scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.40f),
                        0.30f to Color.Black.copy(alpha = 0.16f),
                        0.72f to Color.Black.copy(alpha = 0.22f),
                        1.0f to Color.Black.copy(alpha = 0.62f),
                    ),
                ),
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (layout.scrollable) {
                        Modifier.verticalScroll(scrollState)
                    } else {
                        swipeModifier
                    }
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // iOS top lock indicator (animates to unlocked when Face Unlock authenticates while staying on screen)
            Crossfade(
                targetState = deviceUnlocked,
                animationSpec = tween(220),
                label = "iosPadlockState",
            ) { unlocked ->
                Icon(
                    painter = painterResource(if (unlocked) R.drawable.lock_open else R.drawable.lock),
                    contentDescription = stringResource(
                        if (unlocked) R.string.lock_screen_device_unlocked else R.string.lock_screen_device_locked
                    ),
                    tint = Color.White.copy(alpha = if (unlocked) 0.92f else 0.78f),
                    modifier = Modifier.size(16.dp),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Date above clock — signature iOS 16/17/18 Lock Screen layout
            Text(
                text = dateLine,
                color = Color.White.copy(alpha = 0.90f),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = clock,
                color = Color.White.copy(alpha = 0.96f),
                style = TextStyle(
                    fontSize = layout.clockFontSizeSp.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-2.5).sp,
                    lineHeight = layout.clockLineHeightSp.sp,
                    fontFeatureSettings = "tnum",
                ),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )

            if (layout.scrollable) {
                Spacer(modifier = Modifier.height(16.dp))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Hero floating rounded album cover with iOS play/pause spring bounce
            Box(
                modifier = Modifier
                    .size(layout.coverSizeDp.dp)
                    .graphicsLayer {
                        scaleX = coverScale
                        scaleY = coverScale
                    }
                    .shadow(
                        elevation = (28f * coverScale).dp,
                        shape = coverShape,
                        ambientColor = Color.Black.copy(alpha = 0.60f),
                        spotColor = Color.Black.copy(alpha = 0.70f),
                    )
                    .clip(coverShape)
                    .background(Color(0xFF1C1C1E))
                    .border(0.8.dp, Color.White.copy(alpha = 0.18f), coverShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = dismissActionLabel,
                        onClick = { host.dismissToSystemLockScreen() },
                    ),
            ) {
                LockScreenCrossfadedCover(
                    artwork = artwork,
                    animationsEnabled = LockScreenActivity.animationsEnabled,
                    contentDescription = stringResource(R.string.album_art),
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (layout.scrollable) {
                Spacer(modifier = Modifier.height(16.dp))
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            // Bottom iOS frosted glass Now Playing card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(glassCardShape)
                    .background(Color(0x5E141418))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), glassCardShape)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = artist,
                            color = Color.White.copy(alpha = 0.74f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = host::toggleLike,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f)),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (liked) R.drawable.favorite else R.drawable.favorite_border,
                            ),
                            contentDescription = stringResource(
                                if (liked) R.string.liked else R.string.like
                            ),
                            tint = if (liked) Color(0xFFFF375F) else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                IosScrubbableProgress(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    onSeek = host::seekTo,
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = host::previous, modifier = Modifier.size(56.dp)) {
                        Icon(
                            painter = painterResource(R.drawable.apple_skip_previous),
                            contentDescription = stringResource(R.string.previous),
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    IconButton(onClick = host::toggle, modifier = Modifier.size(68.dp)) {
                        Icon(
                            painter = painterResource(
                                if (playing) R.drawable.pause_applemusic else R.drawable.play_applemusic,
                            ),
                            contentDescription = stringResource(if (playing) R.string.pause else R.string.play),
                            tint = Color.White,
                            modifier = Modifier.size(44.dp),
                        )
                    }
                    IconButton(onClick = host::next, modifier = Modifier.size(56.dp)) {
                        Icon(
                            painter = painterResource(R.drawable.apple_skip_next),
                            contentDescription = stringResource(R.string.next),
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Discrete notification pill (prioritizes MIMUSIC artwork)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .padding(bottom = 6.dp),
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = pendingNotifications > 0,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(180)),
                ) {
                    val label = if (pendingNotifications == 1) {
                        stringResource(R.string.lock_screen_notif_single)
                    } else {
                        stringResource(R.string.lock_screen_notif_plural, pendingNotifications)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x52141418))
                            .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClickLabel = dismissActionLabel,
                                onClick = { host.dismissToSystemLockScreen() },
                            )
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.notification),
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.86f),
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = label,
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (layout.scrollable) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(120.dp)
                    .then(swipeModifier),
            )
        }
    }
}

@Composable
private fun IosScrubbableProgress(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
) {
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val progressLabel = stringResource(R.string.lock_screen_progress)

    val liveFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayedFraction = if (isDragging) dragFraction else liveFraction
    val displayedPosMs = if (isDragging && durationMs > 0L) {
        (dragFraction * durationMs).toLong()
    } else {
        positionMs
    }
    val remainingMs = (durationMs - displayedPosMs).coerceAtLeast(0L)
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 8.dp else 5.dp,
        animationSpec = tween(140),
        label = "iosProgressHeight",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .semantics {
                    contentDescription = progressLabel
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = displayedFraction,
                        range = 0f..1f,
                    )
                    setProgress { targetValue ->
                        if (durationMs > 0L) {
                            val fraction = targetValue.coerceIn(0f, 1f)
                            onSeek((fraction * durationMs).toLong())
                            true
                        } else {
                            false
                        }
                    }
                }
                .onSizeChanged { size ->
                    if (size.width > 0) trackWidthPx = size.width.toFloat()
                }
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L) {
                            val fraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                            onSeek((fraction * durationMs).toLong())
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (durationMs > 0L) {
                                isDragging = true
                                dragFraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            if (isDragging) {
                                change.consume()
                                dragFraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                            }
                        },
                        onDragEnd = {
                            if (isDragging && durationMs > 0L) {
                                onSeek((dragFraction * durationMs).toLong())
                            }
                            isDragging = false
                        },
                        onDragCancel = { isDragging = false },
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.24f)),
            ) {
                if (displayedFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(displayedFraction)
                            .height(trackHeight)
                            .background(Color.White.copy(alpha = if (isDragging) 1f else 0.90f)),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatClock(displayedPosMs),
                color = Color.White.copy(alpha = 0.68f),
                style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
            )
            Text(
                text = if (durationMs > 0L) "-${formatClock(remainingMs)}" else "0:00",
                color = Color.White.copy(alpha = 0.68f),
                style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
            )
        }
    }
}

private fun formatClock(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.playback

import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.music.vivi.constants.LockScreenFailureTimestampsKey
import com.music.vivi.constants.LockScreenLastFailureAtKey
import com.music.vivi.constants.LockScreenLastFailureReasonKey
import com.music.vivi.constants.LockScreenPendingLaunchAtKey
import com.music.vivi.constants.LockScreenPermissionSignatureKey
import com.music.vivi.constants.LockScreenSafeModeUntilKey
import com.music.vivi.utils.ViviPrefCache
import com.music.vivi.utils.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

internal fun lockScreenPermissionSignature(context: Context): String {
    val overlay = overlayPermissionGranted(context)
    val miui = miuiLockPermissionState(context)
    return "overlay=$overlay;miui=$miui"
}

internal object LockScreenGuard {
    private const val TAG = "LockScreen"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Any()

    @Volatile
    private var cached: LockScreenGuardState? = null
    private var pendingToken = 0L
    private var pendingJob: Job? = null

    private fun stateFromPrefs(prefs: Preferences): LockScreenGuardState = LockScreenGuardState(
        failureTimestampsMs = decodeLockScreenFailures(prefs[LockScreenFailureTimestampsKey]),
        safeModeUntilMs = prefs[LockScreenSafeModeUntilKey] ?: 0L,
        lastFailureAtMs = prefs[LockScreenLastFailureAtKey] ?: 0L,
        lastFailureReason = prefs[LockScreenLastFailureReasonKey]?.takeIf { it.isNotBlank() },
        pendingLaunchAtMs = prefs[LockScreenPendingLaunchAtKey] ?: 0L,
        permissionSignature = prefs[LockScreenPermissionSignatureKey].orEmpty(),
    )

    private fun stateFromCache(): LockScreenGuardState = LockScreenGuardState(
        failureTimestampsMs = decodeLockScreenFailures(ViviPrefCache.get(LockScreenFailureTimestampsKey)),
        safeModeUntilMs = ViviPrefCache.get(LockScreenSafeModeUntilKey) ?: 0L,
        lastFailureAtMs = ViviPrefCache.get(LockScreenLastFailureAtKey) ?: 0L,
        lastFailureReason = ViviPrefCache.get(LockScreenLastFailureReasonKey)?.takeIf { it.isNotBlank() },
        pendingLaunchAtMs = ViviPrefCache.get(LockScreenPendingLaunchAtKey) ?: 0L,
        permissionSignature = ViviPrefCache.get(LockScreenPermissionSignatureKey).orEmpty(),
    )

    private fun resolvedState(context: Context, state: LockScreenGuardState): LockScreenGuardState {
        val now = System.currentTimeMillis()
        val signature = lockScreenPermissionSignature(context)
        val rolledBack = resetLockScreenGuardOnClockRollback(state, now)
        val expired = expireLockScreenSafeMode(rolledBack, now)
        val permissionCleared = clearSafeModeOnPermissionChange(expired, signature)
        return lockScreenExpiredPendingFailure(permissionCleared, now, signature) ?: permissionCleared
    }

    private fun stateLocked(context: Context): LockScreenGuardState {
        cached?.let { return it }
        val base = stateFromCache()
        val next = resolvedState(context, base)
        cached = next
        return next
    }

    fun initialize(context: Context) {
        val app = context.applicationContext
        persistScope.launch {
            runCatching {
                val prefs = app.dataStore.data.first()
                var toPersist: LockScreenGuardState? = null
                synchronized(lock) {
                    if (cached == null) {
                        val loaded = stateFromPrefs(prefs)
                        val next = resolvedState(app, loaded)
                        cached = next
                        if (next != loaded) toPersist = next
                    }
                }
                toPersist?.let { persist(app, it) }
            }.onFailure { error ->
                Timber.tag(TAG).w(error, "Could not restore lock screen guard state")
            }
        }
    }

    fun snapshot(context: Context): LockScreenGuardState {
        cached?.let { return it }
        if (!ViviPrefCache.isInitialized()) return stateFromCache()
        synchronized(lock) {
            cached?.let { return it }
            val base = stateFromCache()
            cached = base
            return base
        }
    }

    fun resolveState(context: Context): LockScreenGuardState {
        val base = snapshot(context)
        val next = resolvedState(context, base)
        if (next != base) updateState(context, next)
        return next
    }

    private fun updateState(context: Context, state: LockScreenGuardState) {
        synchronized(lock) {
            cached = state
            if (state.pendingLaunchAtMs == 0L) {
                pendingToken = 0L
                pendingJob?.cancel()
                pendingJob = null
            }
        }
        persist(context.applicationContext, state)
    }

    fun markLaunchPending(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val state: LockScreenGuardState
        val token: Long
        synchronized(lock) {
            val base = stateLocked(app)
            state = base.copy(
                pendingLaunchAtMs = now,
                permissionSignature = lockScreenPermissionSignature(app),
            )
            cached = state
            token = ++pendingToken
            pendingJob?.cancel()
            pendingJob = null
        }
        persist(app, state)
        val job = scope.launch {
            delay(LOCK_SCREEN_LAUNCH_CONFIRM_TIMEOUT_MS)
            var timedOut = false
            synchronized(lock) {
                if (pendingToken == token && cached?.pendingLaunchAtMs == now) {
                    pendingToken = 0L
                    timedOut = true
                }
            }
            if (timedOut) recordFailure(app, LOCK_SCREEN_FAILURE_REASON_CONFIRM_TIMEOUT)
        }
        synchronized(lock) {
            if (pendingToken == token && cached?.pendingLaunchAtMs == now) {
                pendingJob = job
            } else {
                job.cancel()
            }
        }
    }

    fun confirmLaunch(context: Context) {
        val app = context.applicationContext
        var cleared: LockScreenGuardState? = null
        synchronized(lock) {
            pendingToken = 0L
            pendingJob?.cancel()
            pendingJob = null
            val base = stateLocked(app)
            if (base.pendingLaunchAtMs != 0L) {
                cleared = confirmLockScreenLaunch(base)
                cached = cleared
            }
        }
        cleared?.let { persist(app, it) }
    }

    fun clearPendingLaunch(context: Context) {
        val app = context.applicationContext
        var cleared: LockScreenGuardState? = null
        synchronized(lock) {
            pendingToken = 0L
            pendingJob?.cancel()
            pendingJob = null
            val base = stateLocked(app)
            val next = clearLockScreenPendingLaunch(base)
            if (next != base) {
                cleared = next
                cached = next
            }
        }
        cleared?.let { persist(app, it) }
    }

    fun recordFailure(context: Context, reason: String) {
        val app = context.applicationContext
        val state: LockScreenGuardState
        synchronized(lock) {
            pendingToken = 0L
            pendingJob?.cancel()
            pendingJob = null
            val base = stateLocked(app)
            state = registerLockScreenFailure(
                state = base,
                nowMs = System.currentTimeMillis(),
                reason = reason,
                permissionSignature = lockScreenPermissionSignature(app),
            )
            cached = state
        }
        persist(app, state)
        Timber.tag(TAG).w("Lock screen failure %s; safe mode until %d", reason, state.safeModeUntilMs)
    }

    fun onPermissionsChanged(context: Context) {
        val app = context.applicationContext
        val base = snapshot(app)
        val now = System.currentTimeMillis()
        val signature = lockScreenPermissionSignature(app)
        val next = clearSafeModeOnPermissionChange(expireLockScreenSafeMode(base, now), signature)
        if (next != base) updateState(app, next)
    }

    fun reset(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            pendingToken = 0L
            pendingJob?.cancel()
            pendingJob = null
            cached = resetLockScreenGuard()
        }
        persist(app, resetLockScreenGuard())
    }

    fun requestReset(context: Context) {
        val app = context.applicationContext
        reset(app)
        app.sendBroadcast(Intent(ACTION_LOCK_SCREEN_RESET).setPackage(app.packageName))
    }

    private fun persist(context: Context, state: LockScreenGuardState) {
        persistScope.launch {
            runCatching {
                context.dataStore.edit { prefs ->
                    prefs[LockScreenFailureTimestampsKey] = encodeLockScreenFailures(state.failureTimestampsMs)
                    prefs[LockScreenSafeModeUntilKey] = state.safeModeUntilMs
                    prefs[LockScreenLastFailureAtKey] = state.lastFailureAtMs
                    val reason = state.lastFailureReason
                    if (reason != null) {
                        prefs[LockScreenLastFailureReasonKey] = reason
                    } else {
                        prefs.remove(LockScreenLastFailureReasonKey)
                    }
                    if (state.pendingLaunchAtMs > 0L) {
                        prefs[LockScreenPendingLaunchAtKey] = state.pendingLaunchAtMs
                    } else {
                        prefs.remove(LockScreenPendingLaunchAtKey)
                    }
                    if (state.permissionSignature.isNotEmpty()) {
                        prefs[LockScreenPermissionSignatureKey] = state.permissionSignature
                    } else {
                        prefs.remove(LockScreenPermissionSignatureKey)
                    }
                }
            }.onFailure { error ->
                Timber.tag(TAG).w(error, "Could not persist lock screen guard state")
            }
        }
    }
}

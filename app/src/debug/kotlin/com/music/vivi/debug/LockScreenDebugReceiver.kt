package com.music.vivi.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.music.vivi.playback.LOCK_SCREEN_FAILURE_REASON_DEBUG
import com.music.vivi.playback.LockScreenGuard

/**
 * Debug-only hook used by the manual checklist to simulate lock screen launch failures
 * without waiting for a real launch error. This source set is not included in release builds.
 */
class LockScreenDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_SIMULATE_FAILURE) return
        LockScreenGuard.recordFailure(context.applicationContext, LOCK_SCREEN_FAILURE_REASON_DEBUG)
    }

    companion object {
        const val ACTION_SIMULATE_FAILURE = "com.music.vivi.debug.SIMULATE_LOCKSCREEN_FAILURE"
    }
}

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.playback

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.music.vivi.constants.LockScreenNotificationBadgeKey
import com.music.vivi.utils.ViviPrefCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber

/**
 * Optional privacy-preserving NotificationListenerService that exposes only the count of
 * non-ongoing, user-facing pending notifications so the iOS lock screen can display a discrete
 * indicator badge without reading notification content.
 */
class LockScreenNotificationService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val refreshRunnable = Runnable { refreshCount() }

    override fun onListenerConnected() {
        scheduleRefreshCount()
    }

    override fun onListenerDisconnected() {
        handler.removeCallbacks(refreshRunnable)
        _pendingCount.value = 0
    }

    override fun onDestroy() {
        handler.removeCallbacks(refreshRunnable)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        scheduleRefreshCount()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        scheduleRefreshCount()
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) {
        scheduleRefreshCount()
    }

    private fun scheduleRefreshCount() {
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, REFRESH_DEBOUNCE_MS)
    }

    private fun refreshCount() {
        if (ViviPrefCache.get(LockScreenNotificationBadgeKey) != true) {
            _pendingCount.value = 0
            return
        }
        val count = runCatching {
            val active = activeNotifications ?: return@runCatching 0
            val rankingMap = runCatching { currentRanking }.getOrNull()
            val ranking = Ranking()
            active.count { sbn ->
                if (sbn.packageName == packageName) return@count false
                if (sbn.packageName == "android" || sbn.packageName == "com.android.systemui") {
                    return@count false
                }
                if (sbn.isOngoing || !sbn.isClearable) return@count false

                val notification = sbn.notification
                if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return@count false

                val category = notification.category
                if (category == Notification.CATEGORY_TRANSPORT ||
                    category == Notification.CATEGORY_SERVICE ||
                    category == Notification.CATEGORY_SYSTEM
                ) {
                    return@count false
                }

                if (rankingMap != null && rankingMap.getRanking(sbn.key, ranking)) {
                    if (ranking.isAmbient || ranking.importance < NotificationManager.IMPORTANCE_DEFAULT) {
                        return@count false
                    }
                }
                true
            }
        }.getOrDefault(0)
        _pendingCount.value = count
    }

    companion object {
        private const val REFRESH_DEBOUNCE_MS = 250L
        private val _pendingCount = MutableStateFlow(0)
        val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

        fun isEnabled(context: Context): Boolean {
            val component = ComponentName(context, LockScreenNotificationService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                val nm = context.getSystemService(NotificationManager::class.java)
                if (nm != null) {
                    return nm.isNotificationListenerAccessGranted(component)
                }
            }
            val enabled = runCatching {
                Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            }.getOrNull().orEmpty()
            if (enabled.isBlank()) return false
            val full = component.flattenToString()
            val short = component.flattenToShortString()
            return enabled.split(':').any { it == full || it == short }
        }

        fun openSettings(context: Context) {
            val intents = listOf(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                },
            )
            for (intent in intents) {
                try {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    return
                } catch (error: Exception) {
                    Timber.w(error, "Could not open notification access settings")
                }
            }
        }
    }
}

package com.music.vivi.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.music.vivi.MainActivity
import com.music.vivi.R

class RecentAlbumsWidgetReceiver : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { widgetId ->
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_UPDATE_RECENT_ALBUMS) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, RecentAlbumsWidgetReceiver::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)

            // Notify the grid that data has changed
            appWidgetIds.forEach { widgetId ->
                appWidgetManager.notifyAppWidgetViewDataChanged(widgetId, R.id.widget_recent_albums_grid)
            }
        }
    }

    companion object {
        const val ACTION_UPDATE_RECENT_ALBUMS = "com.music.vivi.widget.ACTION_UPDATE_RECENT_ALBUMS"

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            widgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_recent_albums)

            // Bind the RemoteViewsService
            val intent = Intent(context, RecentAlbumsRemoteViewsService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_recent_albums_grid, intent)
            views.setEmptyView(R.id.widget_recent_albums_grid, android.R.id.empty)

            // Setup PendingIntent template for grid items click
            val clickIntent = Intent(context, MainActivity::class.java).apply {
                action = "com.music.vivi.action.WIDGET_ALBUM_CLICK"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            // Must be MUTABLE on Android 12+ so the fillInIntent from RemoteViewsFactory can supply custom data
            val clickPI = PendingIntent.getActivity(
                context,
                0,
                clickIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_recent_albums_grid, clickPI)

            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }
}

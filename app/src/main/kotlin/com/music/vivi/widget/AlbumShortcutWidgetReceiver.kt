package com.music.vivi.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.widget.RemoteViews
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.vivi.MainActivity
import com.music.vivi.R
import com.music.vivi.db.MusicDatabase
import com.music.vivi.di.WidgetEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AlbumShortcutWidgetReceiver : AppWidgetProvider() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.Main + job)

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java
        )
        val database = entryPoint.database()
        val prefs = context.getSharedPreferences("shortcut_widget_prefs", Context.MODE_PRIVATE)

        appWidgetIds.forEach { widgetId ->
            val albumId = prefs.getString("widget_$widgetId", null)
            if (albumId != null) {
                scope.launch {
                    updateWidget(context, appWidgetManager, widgetId, albumId, database)
                }
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = context.getSharedPreferences("shortcut_widget_prefs", Context.MODE_PRIVATE)
        prefs.edit().apply {
            appWidgetIds.forEach { widgetId ->
                remove("widget_$widgetId")
            }
        }.apply()
    }

    companion object {
        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            widgetId: Int,
            albumId: String,
            database: MusicDatabase
        ) {
            val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
            scope.launch {
                val album = withContext(Dispatchers.IO) {
                    database.album(albumId).first()
                }

                val views = RemoteViews(context.packageName, R.layout.widget_album_shortcut)

                if (album != null) {
                    views.setTextViewText(R.id.widget_shortcut_title, album.album.title)
                    views.setTextViewText(
                        R.id.widget_shortcut_artist,
                        album.artists.joinToString(", ") { it.name }
                    )

                    // Load album art synchronously
                    val bitmap = album.album.thumbnailUrl?.let { url ->
                        withContext(Dispatchers.IO) {
                            try {
                                val imageLoader = ImageLoader.Builder(context).build()
                                val request = ImageRequest.Builder(context)
                                    .data(url)
                                    .allowHardware(false)
                                    .build()
                                val result = imageLoader.execute(request)
                                result.image?.toBitmap()
                            } catch (e: Exception) {
                                null
                            }
                        }
                    }

                    if (bitmap != null) {
                        views.setImageViewBitmap(R.id.widget_shortcut_album_art, bitmap)
                    } else {
                        views.setImageViewResource(R.id.widget_shortcut_album_art, R.mipmap.ic_launcher)
                    }
                } else {
                    views.setTextViewText(R.id.widget_shortcut_title, context.getString(R.string.not_playing))
                    views.setTextViewText(R.id.widget_shortcut_artist, "")
                    views.setImageViewResource(R.id.widget_shortcut_album_art, R.mipmap.ic_launcher)
                }

                // Create deep link PendingIntent
                val clickIntent = Intent(context, MainActivity::class.java).apply {
                    data = Uri.parse("vivimusic://album/$albumId")
                    action = Intent.ACTION_VIEW
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    widgetId,
                    clickIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_shortcut_root, pendingIntent)

                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }
    }
}

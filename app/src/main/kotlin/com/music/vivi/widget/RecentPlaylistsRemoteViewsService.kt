package com.music.vivi.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.vivi.R
import com.music.vivi.db.MusicDatabase
import com.music.vivi.db.entities.Playlist
import com.music.vivi.di.WidgetEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class RecentPlaylistsRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return RecentPlaylistsRemoteViewsFactory(this.applicationContext, intent)
    }
}

class RecentPlaylistsRemoteViewsFactory(
    private val context: Context,
    intent: Intent
) : RemoteViewsService.RemoteViewsFactory {

    private val appWidgetId = intent.getIntExtra(
        AppWidgetManager.EXTRA_APPWIDGET_ID,
        AppWidgetManager.INVALID_APPWIDGET_ID
    )

    private var playlists: List<Playlist> = emptyList()
    private lateinit var database: MusicDatabase
    private val imageLoader = ImageLoader.Builder(context).build()

    override fun onCreate() {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java
        )
        database = entryPoint.database()
    }

    override fun onDataSetChanged() {
        runBlocking {
            try {
                // Fetch top 8 recently updated playlists
                playlists = database.recentPlaylists(8).first()
            } catch (e: Exception) {
                playlists = emptyList()
            }
        }
    }

    override fun onDestroy() {
        playlists = emptyList()
    }

    override fun getCount(): Int = playlists.size

    override fun getViewAt(position: Int): RemoteViews {
        if (position < 0 || position >= playlists.size) {
            return RemoteViews(context.packageName, R.layout.widget_recent_playlists_item)
        }

        val playlist = playlists[position]
        val views = RemoteViews(context.packageName, R.layout.widget_recent_playlists_item)

        views.setTextViewText(R.id.widget_recent_playlist_title, playlist.playlist.name)

        // Select cover art (direct cover first, fallback to first song thumbnail)
        val coverUrl = playlist.playlist.thumbnailUrl ?: playlist.songThumbnails.firstOrNull()

        // Load image synchronously
        val bitmap: Bitmap? = coverUrl?.let { url ->
            try {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false)
                    .build()
                runBlocking {
                    val result = imageLoader.execute(request)
                    result.image?.toBitmap()
                }
            } catch (e: Exception) {
                null
            }
        }

        if (bitmap != null) {
            views.setImageViewBitmap(R.id.widget_recent_playlist_art, bitmap)
        } else {
            views.setImageViewResource(R.id.widget_recent_playlist_art, R.mipmap.ic_launcher)
        }

        // Set fill-in intent for item click navigation
        val fillInIntent = Intent().apply {
            data = Uri.parse("vivimusic://playlist/${playlist.playlist.id}")
        }
        views.setOnClickFillInIntent(R.id.widget_recent_playlist_item_root, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long {
        if (position >= 0 && position < playlists.size) {
            return playlists[position].playlist.id.hashCode().toLong()
        }
        return position.toLong()
    }

    override fun hasStableIds(): Boolean = true
}

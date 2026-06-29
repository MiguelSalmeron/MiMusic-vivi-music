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
import com.music.vivi.db.entities.Album
import com.music.vivi.di.WidgetEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class RecentAlbumsRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return RecentAlbumsRemoteViewsFactory(this.applicationContext, intent)
    }
}

class RecentAlbumsRemoteViewsFactory(
    private val context: Context,
    intent: Intent
) : RemoteViewsService.RemoteViewsFactory {

    private val appWidgetId = intent.getIntExtra(
        AppWidgetManager.EXTRA_APPWIDGET_ID,
        AppWidgetManager.INVALID_APPWIDGET_ID
    )

    private var albums: List<Album> = emptyList()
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
        // Query recent albums blocking the background binder thread
        runBlocking {
            try {
                // Fetch up to 8 recent albums
                albums = database.recentAlbums(8).first()
            } catch (e: Exception) {
                albums = emptyList()
            }
        }
    }

    override fun onDestroy() {
        albums = emptyList()
    }

    override fun getCount(): Int = albums.size

    override fun getViewAt(position: Int): RemoteViews {
        if (position < 0 || position >= albums.size) {
            return RemoteViews(context.packageName, R.layout.widget_recent_albums_item)
        }

        val album = albums[position]
        val views = RemoteViews(context.packageName, R.layout.widget_recent_albums_item)

        views.setTextViewText(R.id.widget_recent_album_title, album.album.title)
        views.setTextViewText(
            R.id.widget_recent_album_artist,
            album.artists.joinToString(", ") { it.name }
        )

        // Load image synchronously
        val bitmap: Bitmap? = album.album.thumbnailUrl?.let { url ->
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
            views.setImageViewBitmap(R.id.widget_recent_album_art, bitmap)
        } else {
            views.setImageViewResource(R.id.widget_recent_album_art, R.mipmap.ic_launcher)
        }

        // Set fill-in intent for item click navigation
        val fillInIntent = Intent().apply {
            data = Uri.parse("vivimusic://album/${album.album.id}")
        }
        views.setOnClickFillInIntent(R.id.widget_recent_item_root, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long {
        if (position >= 0 && position < albums.size) {
            return albums[position].album.id.hashCode().toLong()
        }
        return position.toLong()
    }

    override fun hasStableIds(): Boolean = true
}

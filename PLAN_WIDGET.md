# VIVI Music -- Album Widgets Technical Implementation Plan

This document outlines the step-by-step engineering plan, architecture, database modifications, and class designs required to implement the two proposed album widgets:
1. **Widget A (Album Shortcut Widget — 2x2)**
2. **Widget D (Recent Albums Grid Widget — 4x4)**

---

## 🛠️ Architecture & Data Flow

### Widget A: Album Shortcut Widget
```
User long-presses home screen
  │
  ▼
Places "VIVI Album Shortcut" widget
  │
  ▼
Launches AlbumShortcutConfigureActivity (Launches automatically by system)
  │
  ▼
Displays Local Database Bookmarked/Library Albums in a list with a search bar
  │
  ▼
User selects an Album
  │
  ├── Saves widgetId -> albumId pairing inside SharedPreferences / DataStore
  ├── Calls AppWidgetManager.updateAppWidget() to draw the shortcut view
  └── Finishes with RESULT_OK
  │
  ▼
Tapping the widget
  │
  ▼
Triggers PendingIntent targeting MainActivity
  │
  ▼
MainActivity receives deep-link URL: `vivimusic://album/{albumId}`
  │
  ▼
navController navigates directly to `album/{albumId}`
```

### Widget D: Recent Albums Grid Widget
```
User places "Recent Albums" widget
  │
  ▼
System binds RemoteViewsService -> RecentAlbumsRemoteViewsService
  │
  ▼
Service instantiates RecentAlbumsRemoteViewsFactory
  │
  ├── Factory queries database.recentAlbums() [List of AlbumWithSongs]
  ├── Loads images via Coil 3 (into Bitmaps)
  └── Returns RemoteViews for each grid item (mapped via `widget_recent_albums_item.xml`)
  │
  ▼
Tapping an item in the GridView
  │
  ▼
Fires a template PendingIntent containing extra `albumId`
  │
  ▼
Triggers MainActivity deep-link logic (`vivimusic://album/{albumId}`)
```

---

## 🗄️ Database Changes (`DatabaseDao.kt`)

We need a database query to fetch the recently listened albums.
In `DatabaseDao.kt`, add the following query:

```kotlin
// Fetch top N recently listened albums (ordered by lastUpdateTime desc)
@Transaction
@Query("SELECT * FROM album ORDER BY lastUpdateTime DESC LIMIT :limit")
fun recentAlbums(limit: Int = 8): Flow<List<AlbumWithSongs>>
```

*Note: Since we already have the standard `AlbumWithSongs` entity relation wrapper, we don't need any new database entities or migration script changes! This is a massive win for reliability.*

---

## 📝 Step-by-Step Implementation Steps

### Phase 1: Resource Assets & Layouts
1. **Create Gradient Scrim Drawable (`widget_bottom_scrim_gradient.xml`)**:
   - Location: `app/src/main/res/drawable/`
   - Gradient from `#00000000` to `#CC000000` with angle 270 (vertical).
2. **Create Item Art Background (`widget_item_art_background.xml`)**:
   - Location: `app/src/main/res/drawable/`
   - Provides 16dp rounded corners for cels in the Grid.
3. **Create Widget Layout XML files**:
   - `widget_album_shortcut.xml` (the Apple Music-style full-bleed 2x2 design)
   - `widget_recent_albums.xml` (header + GridView layout)
   - `widget_recent_albums_item.xml` (individual cel layout)
4. **Create Widget Info XML files**:
   - `app/src/main/res/xml/album_shortcut_widget_info.xml` (pre-v31 and v31+)
   - `app/src/main/res/xml/recent_albums_widget_info.xml` (pre-v31 and v31+)

---

### Phase 2: Widget A (Album Shortcut) Implementation

1. **Create `AlbumShortcutConfigureActivity.kt`**:
   - Extends `@AndroidEntryPoint ComponentActivity`
   - UI implemented in Jetpack Compose matching the VIVI theme.
   - Shows a text search bar + scrollable LazyColumn of all local albums inside `MusicDatabase`.
   - Offers "Online Search" (debounced query to `YouTube.search()` filtered by albums) if nothing matches locally.
   - Saves `widgetId` to `albumId` mapping in a local shared preference namespace: `"shortcut_widget_prefs"`:
     ```kotlin
     val prefs = context.getSharedPreferences("shortcut_widget_prefs", Context.MODE_PRIVATE)
     prefs.edit().putString("widget_$widgetId", albumId).apply()
     ```
   - Requests widget update instantly and returns `RESULT_OK`.

2. **Create `AlbumShortcutWidgetReceiver.kt`**:
   - Extends `AppWidgetProvider`
   - `onUpdate`: Reads saved `albumId` for each `widgetId`, fetches album metadata from DB, loads album art via Coil 3 (using `allowHardware(false)` to fetch bitmap), builds `RemoteViews`, binds navigation intent, and updates the widget.
   - Navigation intent structure:
     ```kotlin
     val intent = Intent(context, MainActivity::class.java).apply {
         data = Uri.parse("vivimusic://album/$albumId")
         flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
     }
     val pendingIntent = PendingIntent.getActivity(context, widgetId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
     views.setOnClickPendingIntent(R.id.widget_shortcut_root, pendingIntent)
     ```

---

### Phase 3: Widget D (Recent Albums Grid) Implementation

1. **Create `RecentAlbumsWidgetReceiver.kt`**:
   - Extends `AppWidgetProvider`
   - Manages widget update requests.
   - Coordinates with `RemoteViews` to bind the adapter:
     ```kotlin
     val intent = Intent(context, RecentAlbumsRemoteViewsService::class.java).apply {
         putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
         data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
     }
     views.setRemoteAdapter(R.id.widget_recent_albums_grid, intent)
     ```
   - Sets up Template PendingIntent for grid item clicks (crucial for GridView inside widgets):
     ```kotlin
     val clickIntent = Intent(context, MainActivity::class.java).apply {
         action = "com.music.vivi.action.WIDGET_ALBUM_CLICK"
         flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
     }
     val clickPI = PendingIntent.getActivity(context, 0, clickIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE) // Must be MUTABLE to receive custom item extras
     views.setPendingIntentTemplate(R.id.widget_recent_albums_grid, clickPI)
     ```

2. **Create `RecentAlbumsRemoteViewsService.kt`**:
   - Extends `RemoteViewsService`
   - Returns a fresh instance of `RecentAlbumsRemoteViewsFactory`.

3. **Create `RecentAlbumsRemoteViewsFactory.kt`**:
   - Implements `RemoteViewsService.RemoteViewsFactory`
   - Injected with `MusicDatabase` via Hilt / manual provider.
   - `onDataSetChanged()`: Blocking database fetch of recently listened albums (`recentAlbums(8)`).
   - `getViewAt(position)`:
     - Pulls item at `position`
     - Uses Coil to load the album art bitmap synchronously:
       ```kotlin
       val request = ImageRequest.Builder(context)
           .data(album.thumbnailUrl)
           .allowHardware(false)
           .build()
       val result = imageLoader.execute(request)
       val bitmap = (result.drawable as? BitmapDrawable)?.bitmap
       ```
     - Builds `RemoteViews` using `widget_recent_albums_item.xml`.
     - Populates views and sets up click intent extra:
       ```kotlin
       val fillInIntent = Intent().apply {
           data = Uri.parse("vivimusic://album/${album.id}")
       }
       views.setOnClickFillInIntent(R.id.widget_recent_item_root, fillInIntent)
       ```

---

### Phase 4: App Core Integration

1. **Modify `AndroidManifest.xml`**:
   - Register `AlbumShortcutConfigureActivity` with `android.intent.action.APPWIDGET_CONFIGURE` intent filter.
   - Register `AlbumShortcutWidgetReceiver` as receiver with metadata pointing to `album_shortcut_widget_info.xml`.
   - Register `RecentAlbumsWidgetReceiver` as receiver with metadata pointing to `recent_albums_widget_info.xml`.
   - Register `RecentAlbumsRemoteViewsService` as service with `android.permission.BIND_REMOTEVIEWS` permission.
   - Add intent-filter inside `MainActivity` declaration to support deep-linking `vivimusic://album/{albumId}` scheme.

2. **Modify `MainActivity.kt`**:
   - Inside `handleDeepLinkIntent`:
     ```kotlin
     if (uri.scheme == "vivimusic" && uri.host == "album") {
         val albumId = uri.lastPathSegment
         if (albumId != null) {
             navController.navigate("album/$albumId")
         }
     }
     ```
   - Handle grid clicks which come with custom Action `com.music.vivi.action.WIDGET_ALBUM_CLICK`:
     ```kotlin
     if (intent.action == "com.music.vivi.action.WIDGET_ALBUM_CLICK" && intent.data != null) {
         handleDeepLinkIntent(intent, navController)
     }
     ```

3. **Modify `MusicService.kt`**:
   - Notify `RecentAlbumsWidgetReceiver` to reload whenever a song changes (which triggers `lastUpdateTime` update of its parent album):
     ```kotlin
     val widgetIntent = Intent(context, RecentAlbumsWidgetReceiver::class.java).apply {
         action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
     }
     context.sendBroadcast(widgetIntent)
     ```

---

## 🔒 Security & Performance Best Practices

1. **Synchronous Coil Calls**: RemoteViews factories must execute image loading synchronously since they run on background binder threads anyway. We use `imageLoader.execute(request)` which blocks the background thread until finished, avoiding flashing white placeholders.
2. **Double binding guard**: On Android 14+, starting services from background is restricted. Ensure all service-binding calls from AppWidgetProviders check `MusicService.isRunning` or are triggered directly via PendingIntents (which are exempt).
3. **Database queries off Main Thread**: Always ensure DatabaseDao reads occur inside `onDataSetChanged` (which naturally runs on background binder thread), never in main thread callbacks.

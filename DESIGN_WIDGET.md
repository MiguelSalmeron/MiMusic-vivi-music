# VIVI Music -- Album Widgets Visual Design Specification

This document specifies the exact visual design, layout hierarchy, theming, and UI wireframes for the two newly proposed widgets:
1. **Widget A (Album Shortcut Widget — 2x2)**: Direct shortcut to a specific album.
2. **Widget D (Recent Albums Grid Widget — 4x4)**: A 2x2 grid displaying the user's most recently listened-to albums with vertical scrolling support.

---

## 🎨 Design Principles
Both widgets conform to VIVI Music's core UI design guidelines:
- **Material You Dynamic Colors**: On Android 12+ (SDK 31+), backgrounds, borders, and text elements dynamically inherit the system's dynamic accents (`@android:color/system_accent*`). On older Android versions, they fall back to Material 3 purple/violet shades defined in `widget_colors.xml`.
- **Apple Music Aesthetic**: High-quality imagery, rounded corners, drop shadows, and subtle gradient overlays to ensure text readability on image backgrounds.
- **Fluid & Responsive Scaling**: Layout elements utilize relative layouts (`FrameLayout`, `RelativeLayout`, `LinearLayout` with weights) to scale seamlessly on different launcher grid systems.

---

## 📱 Widget A: Album Shortcut Widget (2x2)

### Visual Wireframe
```
+---------------------------------------+
|  +---------------------------------+  |
|  |                                 |  |
|  |          [ALBUM ART]            |  |
|  |          (Full Bleed)           |  |
|  |                                 |  |
|  |                                 |  |
|  |  / / / / / / / / / / / / / / /  |  |
|  |  / / / GRADIENT OVERLAY / / / /  |  |
|  |                                 |  |
|  |  Album Title                    |  |
|  |  Artist Name                    |  |
|  +---------------------------------+  |
+---------------------------------------+
```

### Layout Specifications (`widget_album_shortcut.xml`)
- **Root Element**: `FrameLayout` (matching parent size)
  - **Theme**: `@style/Theme.Widget.vivimusic`
  - **Background**: `@drawable/widget_background` (provides 28dp rounded corners and system accent solid colors as backup)
  - **Clip to Outline**: Enabled to ensure the image does not bleed past the rounded corners of the widget background.
- **Children**:
  1. **`ImageView` (`@id/widget_shortcut_album_art`)**:
     - Size: `match_parent` x `match_parent`
     - Scale Type: `centerCrop`
     - Source: Loaded dynamically. Default placeholder: `@drawable/ic_widget_album_art_placeholder` (or app icon).
  2. **`View` (Gradient Overlay)**:
     - Size: `match_parent` x `120dp` (anchored to the bottom)
     - Background: Black/Dark vertical gradient (`@drawable/widget_bottom_scrim_gradient`) to ensure text readability.
  3. **`LinearLayout` (Text Info Container)**:
     - Layout Gravity: `bottom|start`
     - Padding: `16dp`
     - Orientation: `vertical`
     - **`TextView` (`@id/widget_shortcut_title`)**:
       - Text: Album Title
       - Text Size: `15sp`
       - Text Color: `#FFFFFF` (White)
       - Text Style: `bold`
       - Max Lines: `1`
       - Ellipsize: `end`
     - **`TextView` (`@id/widget_shortcut_artist`)**:
       - Text: Artist Name
       - Text Size: `12sp`
       - Text Color: `#D0FFFFFF` (80% Opacity White)
       - Max Lines: `1`
       - Ellipsize: `end`

---

## 📱 Widget D: Recent Albums Grid Widget (4x4)

### Visual Wireframe
```
+-------------------------------------------------------+
|  [ Recent Albums ]                                    |
|                                                       |
|  +-----------------------+  +-----------------------+ |
|  |                       |  |                       | |
|  |      [ALBUM ART]      |  |      [ALBUM ART]      | |
|  |                       |  |                       | |
|  |  Album Title 1        |  |  Album Title 2        | |
|  |  Artist Name 1        |  |  Artist Name 2        | |
|  +-----------------------+  +-----------------------+ |
|                                                       |
|  +-----------------------+  +-----------------------+ |
|  |                       |  |                       | |
|  |      [ALBUM ART]      |  |      [ALBUM ART]      | |
|  |                       |  |                       | |
|  |  Album Title 3        |  |  Album Title 4        | |
|  |  Artist Name 3        |  |  Artist Name 4        | |
|  +-----------------------+  +-----------------------+ |
+-------------------------------------------------------+
```

### Layout Specifications (`widget_recent_albums.xml`)
- **Root Element**: `LinearLayout`
  - **Orientation**: `vertical`
  - **Theme**: `@style/Theme.Widget.vivimusic`
  - **Background**: `@drawable/widget_background` (M3 style container with 28dp corners)
  - **Padding**: `16dp`
- **Children**:
  1. **Header Section (`LinearLayout` horizontal)**:
     - **`TextView`**: "Recent Albums"
       - Text Size: `14sp`
       - Text Style: `bold`
       - Text Color: `@color/widget_text_primary`
       - Layout Weight: `1`
     - **`ImageView`**: Miniature VIVI Music logo or generic library icon (`ic_widget_library`)
  2. **Grid View (`GridView` / `@id/widget_recent_albums_grid`)**:
     - Size: `match_parent` x `match_parent`
     - Num Columns: `2`
     - Vertical Spacing: `12dp`
     - Horizontal Spacing: `12dp`
     - Stretch Mode: `columnWidth`
     - Scrollbars: `none`

### Individual Grid Item Layout (`widget_recent_albums_item.xml`)
- **Root Element**: `LinearLayout`
  - **Orientation**: `vertical`
  - **Background**: Translucent rounded background (`@drawable/widget_item_background`)
  - **Padding**: `4dp`
- **Children**:
  1. **`FrameLayout` (Art Container)**:
     - Size: `match_parent` x `110dp` (scales with grid width)
     - **`ImageView` (`@id/widget_recent_album_art`)**:
       - Size: `match_parent` x `match_parent`
       - Scale Type: `centerCrop`
       - Background: Rounded corner mask via `@drawable/widget_item_art_background` (16dp rounded corners)
  2. **`TextView` (`@id/widget_recent_album_title`)**:
     - Text Size: `13sp`
     - Text Style: `bold`
     - Text Color: `@color/widget_text_primary`
     - Max Lines: `1`
     - Ellipsize: `end`
     - Margin Top: `6dp`
     - Padding Left/Right: `4dp`
  3. **`TextView` (`@id/widget_recent_album_artist`)**:
     - Text Size: `11sp`
     - Text Color: `@color/widget_text_secondary`
     - Max Lines: `1`
     - Ellipsize: `end`
     - Padding Left/Right: `4dp`

---

## 🎨 Shared Color Assets & Resources

We will reuse the following existing styles and colors, ensuring visual consistency across all launcher widgets:

### Theme
- `Theme.Widget.vivimusic` is the base widget theme.
- Utilizes `@android:color/system_accent1_100` for light mode surface and `@android:color/system_accent1_700` for dark mode surface on SDK 31+.

### Colors & Drawables to create:
1. **`widget_bottom_scrim_gradient.xml`** (vertical gradient from translucent `#00000000` to dark `#CC000000`).
2. **`widget_item_art_background.xml`** (provides 16dp rounded corners for individual items inside the grid).
3. **`widget_item_background.xml`** (provides a clean item wrapper outline/surface).

package com.music.vivi.ui.screens.wrapped.codice

internal data class CodiceViewport(val scale: Float, val offsetX: Float, val offsetY: Float)

internal fun CodiceOrientationLayout.fit(width: Float, height: Float): CodiceViewport {
    val scale = minOf(width / this.width, height / this.height)
    return CodiceViewport(
        scale,
        ((width - this.width * scale) / 2f).coerceAtLeast(0f),
        ((height - this.height * scale) / 2f).coerceAtLeast(0f),
    )
}

internal val CodiceRect.right get() = x + w
internal val CodiceRect.bottom get() = y + h

internal fun CodiceOrientationLayout.withTextBounds(): CodiceOrientationLayout {
    val boxes = elements.associate { it.id to it.rect }
    val margin = boxes.getValue("header_wordmark").x
    val contentRight = width - margin

    fun bounds(id: String, rect: CodiceRect): CodiceRect {
        var left = rect.x
        var right = rect.right
        var top = rect.y
        var bottom = rect.bottom

        when {
            id.startsWith("top5_title_") || id.startsWith("top5_artist_") -> {
                val row = id.substringAfterLast('_')
                left = maxOf(left, boxes.getValue("top5_thumb_$row").right + 24f)
                right = minOf(right, boxes.getValue("top5_plays_$row").x - 16f)
                if (id.startsWith("top5_title_")) bottom = boxes.getValue("top5_artist_$row").y - 2f
            }
            id.startsWith("top5_plays_") && !id.startsWith("top5_plays_label_") -> {
                bottom = boxes.getValue("top5_plays_label_${id.substringAfterLast('_')}").y
            }
            id.startsWith("row_") && id.endsWith("_value") -> {
                right = minOf(right, contentRight)
                val label = boxes.getValue(id.removeSuffix("_value") + "_label")
                left = maxOf(label.right + 20f, right - maxOf(420f, rect.w))
            }
            id == "title" -> right = boxes["subtitle"]?.let { minOf(right, it.x - 24f) } ?: contentRight
            id == "song_title" -> {
                top = maxOf(top, boxes.getValue("fig_note").bottom)
                right = contentRight
            }
            id == "song_artist" || id == "artist_name" ||
                id == "artist_stats" || id == "intro" -> right = contentRight
            id == "top_song_title" -> right = boxes.getValue("top_song_sheet").right - 30f
            id == "top_song_plays" -> right = boxes.getValue("top_song_plays_label").x - 6f
            id == "stat_total" -> {
                top = boxes.getValue("sheet_label").bottom
                bottom = boxes.getValue("stat_total_label").y
                right = minOf(left + 640f, contentRight)
            }
            id == "profile_name" -> {
                top = boxes.getValue("sheet_label").bottom
                bottom = boxes.getValue("profile_desc").y
            }
            id == "cel_pct" || id == "laptop_pct" -> {
                val device = id.removeSuffix("_pct")
                top = boxes.getValue("${device}_label").bottom
                bottom = boxes.getValue("${device}_minutes").y
                right = boxes.getValue("${id}_sign").x - 4f
            }
            id == "vinyl_radius_label" && "artist_photo" in boxes ->
                right = boxes.getValue("artist_photo").x - 6f
            id == "vinyl_letter_b" && "artist_photo" in boxes ->
                return rect.copy(x = boxes.getValue("artist_photo").x - rect.w - 6f)
            id == "callout_letter" -> return rect.copy(y = boxes.getValue("artist_photo").y - rect.h - 4f)
            id.endsWith("_rpm") || id.endsWith("_rpm_label") -> {
                boxes["cover_photo"]?.let { left = maxOf(left, it.right + 6f) }
                if (id.endsWith("_rpm")) bottom = boxes.getValue("${id}_label").y
            }
            id == "slip_date" -> bottom = boxes.getValue("slip_desc").y
            id == "stat_hours" || id == "stat_perday" || id == "stat_plays" ->
                bottom = boxes.getValue("${id}_label").y
        }
        return CodiceRect(left, top, right - left, bottom - top)
    }

    return copy(elements = elements.map { element ->
        if (element.type != CodiceElement.TYPE_TEXT) element
        else element.copy(rect = bounds(element.id, element.rect))
    })
}

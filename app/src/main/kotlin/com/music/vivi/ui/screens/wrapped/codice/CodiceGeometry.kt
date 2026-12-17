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
    val margin = boxes["header_logo"]?.x ?: boxes.getValue("header_wordmark").x
    val contentRight = width - margin

    fun bounds(id: String, rect: CodiceRect): CodiceRect {
        var left = rect.x
        var right = rect.right
        var top = rect.y
        var bottom = rect.bottom

        when {
            id.startsWith("top5_title_") || id.startsWith("top5_artist_") -> {
                val row = id.substringAfterLast('_')
                boxes["top5_thumb_$row"]?.let { left = maxOf(left, it.right + 24f) }
                val countLeft = minOf(
                    boxes["top5_plays_$row"]?.x ?: Float.MAX_VALUE,
                    boxes["top5_plays_label_$row"]?.x ?: Float.MAX_VALUE,
                )
                if (countLeft < Float.MAX_VALUE) {
                    right = minOf(right, countLeft - 16f)
                }
                if (id.startsWith("top5_title_")) {
                    boxes["top5_artist_$row"]?.let { bottom = minOf(bottom, it.y - 2f) }
                }
            }
            id.startsWith("top5_plays_") && !id.startsWith("top5_plays_label_") -> {
                val row = id.substringAfterLast('_')
                boxes["top5_plays_label_$row"]?.let { bottom = minOf(bottom, it.y) }
            }
            id.startsWith("row_") && id.endsWith("_value") -> {
                right = minOf(right, contentRight)
                val label = boxes[id.removeSuffix("_value") + "_label"]
                if (label != null) {
                    left = maxOf(label.right + 20f, right - maxOf(420f, rect.w))
                }
                if (id == "row_peak_value") {
                    boxes["row_repeat_value"]?.let { bottom = minOf(bottom, it.y) }
                }
            }
            id.startsWith("playlist_") && id.endsWith("_name") -> {
                val prefix = id.removeSuffix("_name")
                boxes["${prefix}_kicker"]?.let { top = maxOf(top, it.bottom) }
                boxes["${prefix}_meta"]?.let { bottom = minOf(bottom, it.y) }
            }
            id == "title" -> right = boxes["subtitle"]?.let { minOf(right, it.x - 24f) } ?: contentRight
            id == "song_title" -> {
                right = contentRight
            }
            id == "song_artist" || id == "artist_name" ||
                id == "artist_stats" || id == "intro" -> right = contentRight
            id == "top_song_title" -> boxes["top_song_sheet"]?.let { right = it.right - 30f }
            id == "top_song_plays" -> boxes["top_song_plays_label"]?.let { right = minOf(right, it.x - 6f) }
            id == "stat_total" -> {
                boxes["sheet_label"]?.let { top = maxOf(top, it.bottom) }
                boxes["stat_total_label"]?.let { bottom = minOf(bottom, it.y) }
                val sealClearance = boxes["seal"]?.x?.minus(16f) ?: contentRight
                right = minOf(left + 640f, sealClearance, contentRight)
            }
            id == "profile_name" -> {
                boxes["sheet_label"]?.let { top = maxOf(top, it.bottom) }
                boxes["profile_desc"]?.let { bottom = minOf(bottom, it.y) }
            }
            id == "cel_pct" || id == "laptop_pct" -> {
                val device = id.removeSuffix("_pct")
                boxes["${device}_label"]?.let { top = maxOf(top, it.bottom) }
                boxes["${device}_minutes"]?.let { bottom = minOf(bottom, it.y) }
                boxes["${id}_sign"]?.let { right = minOf(right, it.x - 4f) }
            }
            id.endsWith("_rpm") -> {
                boxes["cover_photo"]?.let { left = maxOf(left, it.right + 6f) }
                boxes["${id}_label"]?.let { bottom = minOf(bottom, it.y) }
            }
            id == "slip_date" -> boxes["slip_desc"]?.let { bottom = minOf(bottom, it.y) }
            id == "stat_hours" || id == "stat_perday" || id == "stat_plays" ->
                boxes["${id}_label"]?.let { bottom = minOf(bottom, it.y) }
        }
        return CodiceRect(left, top, (right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f))
    }

    return copy(elements = elements.map { element ->
        if (element.type != CodiceElement.TYPE_TEXT) element
        else element.copy(rect = bounds(element.id, element.rect))
    })
}

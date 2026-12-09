package com.music.vivi.ui.screens.wrapped

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.vivi.R
import com.music.vivi.db.entities.Album
import com.music.vivi.db.entities.Artist
import com.music.vivi.db.entities.SongWithStats
import com.music.vivi.ui.screens.stats.StatsShareRenderer
import com.music.vivi.ui.screens.stats.posterColors
import com.music.vivi.utils.makeTimeString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToInt

internal object RecapShareRenderer {
    private const val WIDTH = StatsShareRenderer.WIDTH
    private const val HEIGHT = StatsShareRenderer.HEIGHT
    private const val MARGIN = 80f
    private const val CONTENT_WIDTH = WIDTH - 2 * MARGIN
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val SECONDARY = 0xE0FFFFFF.toInt()

    suspend fun render(
        context: Context,
        state: WrappedState,
        slide: RecapSlideType,
    ): Bitmap {
        val period = requireNotNull(state.period)
        val cover = loadCover(context, slideCoverUrl(slide, state))
        return withContext(Dispatchers.Default) {
            val label = period.label(context)
            val type = context.getString(
                if (period.isWrapped) R.string.recap_hub_wrapped else R.string.recap_story_recap,
            )
            val poster = context.content(state, slide, period, label)
            val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            PosterPainter(Canvas(bitmap), context).draw(type, label, poster, cover)
            bitmap
        }
    }

    private suspend fun loadCover(context: Context, url: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext null
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(900)
            .allowHardware(false)
            .build()
        (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
    }

    private data class Figure(val value: Long, val unit: String? = null, val percent: Boolean = false)

    private data class Line(val title: String, val subtitle: String? = null)

    private data class Poster(
        val title: String,
        val subject: String? = null,
        val detail: String? = null,
        val figure: Figure? = null,
        val lines: List<Line> = emptyList(),
        val ranked: Boolean = true,
    )

    private fun Context.content(
        state: WrappedState,
        slide: RecapSlideType,
        period: RecapPeriod,
        label: String,
    ): Poster {
        val minutes = getString(R.string.stats_share_minutes)
        val plays = getString(R.string.plays)
        return when (slide) {
            RecapSlideType.WELCOME -> Poster(
                title = getString(R.string.wrapped_intro_subtitle),
                figure = Figure(state.totalMinutes, minutes),
            )
            RecapSlideType.MINUTES -> Poster(
                title = getString(R.string.total_listening_time),
                figure = Figure(state.totalMinutes, minutes),
            )
            RecapSlideType.TOTAL_SONGS -> Poster(
                title = getString(R.string.wrapped_total_songs_title),
                figure = Figure(state.uniqueSongCount.toLong(), getString(R.string.wrapped_total_songs_subtitle)),
            )
            RecapSlideType.TOP_SONG -> {
                val song = state.topSongs.firstOrNull()
                Poster(
                    title = getString(R.string.wrapped_top_song_title),
                    subject = song?.title,
                    detail = song?.artistName,
                    figure = song?.let { Figure(it.songCountListened.toLong(), plays) },
                )
            }
            RecapSlideType.TOP5_SONGS -> Poster(
                title = getString(R.string.wrapped_top_5_songs_title),
                lines = state.topSongs.take(5).map { it.toLine() },
            )
            RecapSlideType.TOTAL_ALBUMS -> Poster(
                title = getString(R.string.wrapped_total_albums_title),
                figure = Figure(state.totalAlbums.toLong(), getString(R.string.wrapped_total_albums_subtitle)),
            )
            RecapSlideType.TOP_ALBUM -> {
                val album = state.topAlbum
                Poster(
                    title = getString(R.string.wrapped_top_album_title),
                    subject = album?.title,
                    detail = album?.artists?.joinToString(", ") { it.name },
                    figure = album?.timeListened?.let { Figure(it / 60_000L, minutes) },
                )
            }
            RecapSlideType.TOP5_ALBUMS -> Poster(
                title = getString(R.string.wrapped_top_5_albums_title),
                lines = state.top5Albums.take(5).map { it.toLine() },
            )
            RecapSlideType.TOTAL_ARTISTS -> Poster(
                title = getString(R.string.wrapped_total_artists_title),
                figure = Figure(state.uniqueArtistCount.toLong(), getString(R.string.wrapped_total_artists_subtitle)),
            )
            RecapSlideType.TOP_ARTIST -> {
                val artist = state.topArtists.firstOrNull()
                Poster(
                    title = getString(R.string.wrapped_top_artist_title),
                    subject = artist?.title,
                    figure = artist?.timeListened?.let { Figure(it / 60_000L, minutes) },
                )
            }
            RecapSlideType.TOP5_ARTISTS -> Poster(
                title = getString(R.string.wrapped_top_5_artists_title),
                lines = state.topArtists.take(5).map { it.toLine() },
            )
            RecapSlideType.TOP_PLAYLIST -> playlistPoster(state.topPlaylist)
            RecapSlideType.PROFILE -> {
                val profile = state.listenerProfile
                Poster(
                    title = getString(R.string.recap_profile_title),
                    subject = profile?.let { getString(it.titleRes) },
                    detail = profile?.let { getString(it.descriptionRes, it.metric) },
                    figure = profile?.let { Figure(it.metric, percent = it.isPercent) },
                )
            }
            RecapSlideType.COMPARISON -> comparisonPoster(state.comparison)
            RecapSlideType.SURPRISE -> surprisePoster(state.surpriseFact, minutes, plays)
            RecapSlideType.PLAYLIST -> Poster(
                title = getString(R.string.recap_playlist_header, label),
                lines = state.topSongs.take(minOf(5, period.maxPlaylistSongs)).map { it.toLine() },
            )
            RecapSlideType.SUMMARY -> Poster(
                title = getString(R.string.recap_summary_title, label),
                figure = Figure(state.totalMinutes, minutes),
                detail = listOf(
                    getString(R.string.recap_summary_songs, state.uniqueSongCount),
                    getString(R.string.recap_summary_artists, state.uniqueArtistCount),
                ).joinToString(" · "),
                lines = listOfNotNull(
                    state.topSongs.firstOrNull()?.toLine(),
                    state.topArtists.firstOrNull()?.let { Line(it.title, getString(R.string.recap_summary_top_artist)) },
                    state.topAlbum?.let { Line(it.title, getString(R.string.recap_summary_top_album)) },
                ),
                ranked = false,
            )
        }
    }

    private fun Context.playlistPoster(playlist: TopPlaylist?): Poster {
        if (playlist?.isEstimated == true) {
            return Poster(
                title = "${getString(R.string.recap_top_playlist_estimated_title)} · ${getString(R.string.stats_badge_estimated)}",
                subject = playlist.name,
                detail = getString(
                    R.string.recap_top_playlist_estimated_subtitle,
                    makeTimeString(playlist.playTimeMs),
                    playlist.matchedSongsCount,
                ),
            )
        }
        return Poster(
            title = getString(R.string.recap_top_playlist_title),
            subject = playlist?.name,
            figure = playlist?.let { Figure(it.playTimeMs / 60_000L, getString(R.string.stats_share_minutes)) },
        )
    }

    private fun Context.comparisonPoster(comparison: RecapComparison?): Poster {
        val title = getString(R.string.recap_comparison_title)
        comparison ?: return Poster(title)
        val delta = abs(comparison.deltaMinutes)
        if (delta == 0L) return Poster(title, detail = getString(R.string.recap_comparison_same))
        val duration = if (delta >= 60L) {
            getString(R.string.recap_comparison_hours, delta / 60L, delta % 60L)
        } else {
            getString(R.string.recap_comparison_minutes, delta)
        }
        val percent = comparison.percent.roundToInt()
        return Poster(
            title = title,
            figure = Figure(percent.toLong(), percent = true),
            detail = getString(
                if (comparison.isUp) R.string.recap_comparison_up else R.string.recap_comparison_down,
                duration,
                percent,
            ),
        )
    }

    private fun Context.surprisePoster(fact: SurpriseFact?, minutes: String, plays: String): Poster {
        val title = getString(R.string.recap_surprise_title)
        return when (fact) {
            is SurpriseFact.MostMusicalDay -> Poster(
                title = title,
                subject = fact.dayLabel,
                figure = Figure(fact.minutes, minutes),
                detail = getString(R.string.stats_profile_best_day_label),
            )
            is SurpriseFact.MostRepeatedSong -> Poster(
                title = title,
                subject = fact.title,
                figure = Figure(fact.plays.toLong(), plays),
            )
            null -> Poster(title)
        }
    }

    private fun SongWithStats.toLine() = Line(title, artistName)

    private fun Album.toLine() = Line(title, artists.joinToString(", ") { it.name })

    private fun Artist.toLine() = Line(title, timeListened?.toLong()?.let(::makeTimeString))

    private class PosterPainter(private val canvas: Canvas, context: Context) {
        private val regular = ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.SANS_SERIF
        private val bold = Typeface.create(regular, Typeface.BOLD)
        private val display = ResourcesCompat.getFont(context, R.font.bbh_bartle_regular) ?: bold
        private val numberFormat = NumberFormat.getIntegerInstance(context.resources.configuration.locales[0])
            .apply { isGroupingUsed = false }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

        fun draw(type: String, label: String, poster: Poster, cover: Bitmap?) {
            val accent = cover?.let {
                val palette = Palette.from(it).resizeBitmapArea(48 * 48).maximumColorCount(16).generate()
                palette.vibrantSwatch?.rgb ?: palette.mutedSwatch?.rgb ?: palette.dominantSwatch?.rgb
            }
            val (top, bottom) = posterColors(accent)
            paint.shader = LinearGradient(
                0f, 0f, WIDTH * 0.55f, HEIGHT.toFloat(), top, bottom, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
            paint.shader = null

            block("MIMUSIC", 33f, 86f, display)
            textPaint.typeface = bold
            textPaint.color = SECONDARY
            textPaint.textSize = 34f
            canvas.drawText(type, WIDTH - MARGIN - textPaint.measureText(type), 118f, textPaint)
            paint.color = 0x45FFFFFF
            canvas.drawRect(MARGIN, 157f, WIDTH - MARGIN, 159f, paint)
            block(label, 44f, 181f, bold, maxLines = 2)

            val coverSize = when {
                poster.lines.size >= 4 -> 480f
                poster.lines.isNotEmpty() -> 520f
                poster.subject != null && poster.figure != null -> 690f
                else -> 850f
            }
            val coverTop = 310f
            var y = if (cover != null) {
                drawCover(cover, coverTop, coverSize)
                coverTop + coverSize + 46f
            } else {
                if (poster.lines.isEmpty()) 585f else 390f
            }
            val titleSize = if (poster.subject == null) 66f else 44f
            y = block(poster.title, titleSize, y, bold, maxLines = 2) + 20f
            poster.subject?.let {
                y = block(it, 74f, y, bold, maxLines = 2) + 18f
            }
            poster.figure?.let {
                y = drawFigure(it, y, compact = poster.subject != null || poster.lines.isNotEmpty()) + 24f
            }
            poster.detail?.let {
                y = block(it, 38f, y, regular, SECONDARY, maxLines = 3) + 26f
            }
            poster.lines.forEachIndexed { index, line ->
                drawLine(line, y, if (poster.ranked) index + 1 else null)
                y += 104f
            }
        }

        private fun drawCover(cover: Bitmap, y: Float, size: Float) {
            val left = (WIDTH - size) / 2f
            val area = RectF(left, y, left + size, y + size)
            paint.color = 0x56000000
            canvas.drawRoundRect(RectF(area).apply { offset(0f, 16f) }, 40f, 40f, paint)
            val side = minOf(cover.width, cover.height)
            val x = (cover.width - side) / 2
            val top = (cover.height - side) / 2
            val src = Rect(x, top, x + side, top + side)
            val clipping = Path().apply { addRoundRect(area, 40f, 40f, Path.Direction.CW) }
            val checkpoint = canvas.save()
            canvas.clipPath(clipping)
            paint.alpha = 255
            canvas.drawBitmap(cover, src, area, paint)
            canvas.restoreToCount(checkpoint)
        }

        private fun drawFigure(figure: Figure, top: Float, compact: Boolean): Float {
            val value = numberFormat.format(figure.value)
            val size = if (compact) 118f else 164f
            val suffix = if (figure.percent) "%" else ""
            textPaint.typeface = bold
            textPaint.textSize = size * 0.57f
            val suffixWidth = textPaint.measureText(suffix)
            textPaint.typeface = display
            if (value.any { !textPaint.hasGlyph(it.toString()) }) textPaint.typeface = bold
            textPaint.color = WHITE
            textPaint.textSize = size
            textPaint.textSize *= minOf(1f, (CONTENT_WIDTH - suffixWidth) / textPaint.measureText(value))
            val baseline = top - textPaint.ascent()
            canvas.drawText(value, MARGIN, baseline, textPaint)
            val valueWidth = textPaint.measureText(value)
            val bottom = baseline + textPaint.descent()

            if (figure.percent) {
                textPaint.typeface = bold
                textPaint.textSize = size * 0.57f
                canvas.drawText(suffix, MARGIN + valueWidth, baseline, textPaint)
            }
            return figure.unit?.let { block(it, 42f, bottom, bold, SECONDARY) } ?: bottom
        }

        private fun drawLine(line: Line, y: Float, rank: Int?) {
            paint.color = 0x36FFFFFF
            canvas.drawRect(MARGIN, y, WIDTH - MARGIN, y + 2f, paint)
            val textLeft = if (rank == null) MARGIN else MARGIN + 104f
            rank?.let { block(it.toString(), 43f, y + 22f, display, SECONDARY, width = 90f) }
            val titleBottom = block(line.title, 41f, y + 11f, bold, left = textLeft, width = WIDTH - MARGIN - textLeft)
            line.subtitle?.let {
                block(it, 31f, titleBottom, regular, SECONDARY, left = textLeft, width = WIDTH - MARGIN - textLeft)
            }
        }

        private fun block(
            value: String,
            size: Float,
            top: Float,
            face: Typeface,
            color: Int = WHITE,
            maxLines: Int = 1,
            left: Float = MARGIN,
            width: Float = CONTENT_WIDTH,
        ): Float {
            if (value.isBlank()) return top
            textPaint.typeface = face
            textPaint.textSize = size
            textPaint.color = color
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, textPaint, width.toInt())
                .setIncludePad(false)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setMaxLines(maxLines)
                .build()
            val checkpoint = canvas.save()
            canvas.translate(left, top)
            layout.draw(canvas)
            canvas.restoreToCount(checkpoint)
            return top + layout.height
        }
    }
}

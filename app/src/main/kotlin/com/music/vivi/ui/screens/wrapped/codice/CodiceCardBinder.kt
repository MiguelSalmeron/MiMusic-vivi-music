/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import android.content.Context
import com.music.vivi.ui.screens.wrapped.RecapPeriod
import com.music.vivi.ui.screens.wrapped.RecapSlideType
import com.music.vivi.ui.screens.wrapped.SurpriseFact
import com.music.vivi.ui.screens.wrapped.WrappedState
import java.text.NumberFormat
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class CodiceCardData(
    val slug: CodiceCardSlug,
    val periodKey: CodicePeriodKey,
    val cardIndex: Int,
    val totalCards: Int,
    val representativeSlide: RecapSlideType,
    val textOverrides: Map<String, String>,
    val photoUrls: Map<String, String?>,
    val fallbackInitials: Map<String, String>,
    val hiddenElementIds: Set<String> = emptySet(),
    val shapeWidthPxOverrides: Map<String, Float> = emptyMap(),
)

object CodiceCardBinder {
    private val romanNumerals = listOf("I", "II", "III", "IV", "V")

    fun buildDeck(
        context: Context,
        state: WrappedState,
        tokens: CodiceTokens,
        userName: String?,
        userAvatarUrl: String?,
    ): List<CodiceCardData> {
        val period = state.period ?: return emptyList()
        val periodKey = CodiceThemeResolver.resolvePeriodKey(period)
        val periodStyle = CodiceThemeResolver.resolvePeriodStyle(periodKey, tokens)
        val isExtended = period !is RecapPeriod.Week && period !is RecapPeriod.Month

        val phoneMs = state.byDevice.firstOrNull { it.first == "phone" }?.second ?: 0L
        val desktopMs = state.byDevice.firstOrNull { it.first == "desktop" }?.second ?: 0L
        val hasMultiDevice = phoneMs > 0L && desktopMs > 0L

        val slugs = buildList {
            add(CodiceCardSlug.TIEMPO_TOTAL)
            if (state.topSongs.isNotEmpty()) add(CodiceCardSlug.TOP_CANCION)
            if (state.topArtists.isNotEmpty()) add(CodiceCardSlug.TOP_ARTISTA)
            if (state.topSongs.size >= 2 || state.topArtists.size >= 2) add(CodiceCardSlug.TOP_5)
            if (hasMultiDevice) add(CodiceCardSlug.CEL_VS_LAPTOP)
            if (isExtended) {
                if (state.listenerProfile != null) add(CodiceCardSlug.PERFIL_MUSICAL)
                if (state.surpriseFact != null) add(CodiceCardSlug.DATO_SORPRESA)
                if (state.comparison != null) add(CodiceCardSlug.COMPARACION)
                if (state.topPlaylist != null || state.topSongs.isNotEmpty()) add(CodiceCardSlug.PLAYLISTS)
            }
            add(CodiceCardSlug.CIERRE)
        }

        val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
        val numFmt = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = true }
        val periodLabel = period.label(context)
        val cleanName = userName?.trim().orEmpty().takeIf { it.isNotBlank() }
        val firstName = cleanName?.substringBefore(' ')?.takeIf { it.isNotBlank() }

        return slugs.mapIndexed { idx, slug ->
            bindCard(
                context = context,
                slug = slug,
                cardIndex = idx,
                totalCards = slugs.size,
                period = period,
                periodKey = periodKey,
                periodStyle = periodStyle,
                periodLabel = periodLabel,
                state = state,
                numFmt = numFmt,
                firstName = firstName,
                userAvatarUrl = userAvatarUrl?.takeIf { it.isNotBlank() },
                phoneMs = phoneMs,
                desktopMs = desktopMs,
            )
        }
    }

    private fun bindCard(
        context: Context,
        slug: CodiceCardSlug,
        cardIndex: Int,
        totalCards: Int,
        period: RecapPeriod,
        periodKey: CodicePeriodKey,
        periodStyle: CodicePeriodStyle,
        periodLabel: String,
        state: WrappedState,
        numFmt: NumberFormat,
        firstName: String?,
        userAvatarUrl: String?,
        phoneMs: Long,
        desktopMs: Long,
    ): CodiceCardData {
        val side = slug.side
        val texts = mutableMapOf<String, String>()
        val photos = mutableMapOf<String, String?>()
        val initials = mutableMapOf<String, String>()
        val hidden = mutableSetOf<String>()
        val widthOverrides = mutableMapOf<String, Float>()

        // Common header / footer / period bindings
        texts["header_wordmark"] = "mimusic"
        texts["header_period"] = buildPeriodHeader(period, periodKey, periodLabel, side)
        texts["footer_folio"] = "fol. ${cardIndex + 1} · lado $side / $totalCards"
        texts["footer_share"] = "compartir ↗"
        texts["vinyl_rpm"] = periodStyle.rpm
        texts["seal_numeral"] = periodStyle.numeral

        val representativeSlide = when (slug) {
            CodiceCardSlug.TIEMPO_TOTAL -> {
                bindTiempoTotal(period, state, numFmt, texts)
                RecapSlideType.MINUTES
            }
            CodiceCardSlug.TOP_CANCION -> {
                bindTopCancion(periodKey, state, numFmt, texts, photos, initials)
                RecapSlideType.TOP_SONG
            }
            CodiceCardSlug.TOP_ARTISTA -> {
                bindTopArtista(periodStyle, state, numFmt, texts, photos, initials, hidden)
                RecapSlideType.TOP_ARTIST
            }
            CodiceCardSlug.TOP_5 -> {
                bindTop5(state, numFmt, texts, photos, initials, hidden)
                if (state.topSongs.size >= 2) RecapSlideType.TOP5_SONGS else RecapSlideType.TOP5_ARTISTS
            }
            CodiceCardSlug.CEL_VS_LAPTOP -> {
                bindCelVsLaptop(phoneMs, desktopMs, numFmt, texts, widthOverrides)
                RecapSlideType.MINUTES
            }
            CodiceCardSlug.PERFIL_MUSICAL -> {
                bindPerfilMusical(context, state, numFmt, texts)
                RecapSlideType.PROFILE
            }
            CodiceCardSlug.DATO_SORPRESA -> {
                bindDatoSorpresa(state, numFmt, texts)
                RecapSlideType.SURPRISE
            }
            CodiceCardSlug.COMPARACION -> {
                bindComparacion(context, period, state, numFmt, texts)
                RecapSlideType.COMPARISON
            }
            CodiceCardSlug.PLAYLISTS -> {
                bindPlaylists(context, period, state, numFmt, texts, photos, initials, hidden)
                if (state.topPlaylist != null) RecapSlideType.TOP_PLAYLIST else RecapSlideType.PLAYLIST
            }
            CodiceCardSlug.CIERRE -> {
                bindCierre(
                    context = context,
                    period = period,
                    periodKey = periodKey,
                    periodStyle = periodStyle,
                    periodLabel = periodLabel,
                    state = state,
                    numFmt = numFmt,
                    firstName = firstName,
                    userAvatarUrl = userAvatarUrl,
                    phoneMs = phoneMs,
                    desktopMs = desktopMs,
                    texts = texts,
                    photos = photos,
                    initials = initials,
                    hidden = hidden,
                )
                RecapSlideType.SUMMARY
            }
        }

        return CodiceCardData(
            slug = slug,
            periodKey = periodKey,
            cardIndex = cardIndex,
            totalCards = totalCards,
            representativeSlide = representativeSlide,
            textOverrides = texts,
            photoUrls = photos,
            fallbackInitials = initials,
            hiddenElementIds = hidden,
            shapeWidthPxOverrides = widthOverrides,
        )
    }

    private fun bindTiempoTotal(
        period: RecapPeriod,
        state: WrappedState,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
    ) {
        val totalMinutes = state.totalMinutes.coerceAtLeast(0L)
        val hours = totalMinutes / 60L
        val days = hours / 24L
        val remHours = hours % 24L
        val periodDays = ChronoUnit.DAYS.between(period.start.toLocalDate(), period.endExclusive.toLocalDate())
            .coerceAtLeast(1L)
        val perDay = (totalMinutes / periodDays).coerceAtLeast(if (totalMinutes > 0) 1L else 0L)
        val plays = state.totalPlays.takeIf { it > 0 }
            ?: state.topSongs.sumOf { it.songCountListened }.takeIf { it > 0 }
            ?: state.uniqueSongCount

        texts["stat_total"] = numFmt.format(totalMinutes)
        texts["stat_hours"] = numFmt.format(hours)
        texts["stat_perday"] = "${numFmt.format(perDay)} min"
        texts["stat_plays"] = numFmt.format(plays)
        texts["note_days"] = when {
            days >= 1L && remHours > 0L -> "≈ $days ${if (days == 1L) "día" else "días"} y $remHours ${if (remHours == 1L) "hora" else "horas"} seguidas"
            days >= 1L -> "≈ $days ${if (days == 1L) "día seguido" else "días seguidos"}"
            hours >= 1L -> "≈ $hours ${if (hours == 1L) "hora seguida" else "horas seguidas"}"
            else -> "≈ ${numFmt.format(totalMinutes)} minutos de música"
        }
    }

    private fun bindTopCancion(
        periodKey: CodicePeriodKey,
        state: WrappedState,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
        photos: MutableMap<String, String?>,
        initials: MutableMap<String, String>,
    ) {
        val song = state.topSongs.firstOrNull()
        texts["kicker"] = when (periodKey) {
            CodicePeriodKey.SEMANA -> "ii · tu canción de la semana"
            CodicePeriodKey.MES -> "ii · tu canción del mes"
            CodicePeriodKey.MEDIO_ANIO -> "ii · tu canción del semestre"
            CodicePeriodKey.ANIO -> "ii · tu canción del año"
        }
        val title = song?.title?.takeIf { it.isNotBlank() } ?: "—"
        val artist = song?.artistName?.takeIf { it.isNotBlank() } ?: ""
        val plays = song?.songCountListened ?: 0
        val songMinutes = (song?.timeListened ?: 0L) / 60_000L
        val sharePct = if (state.totalPlayTimeMs > 0L && (song?.timeListened ?: 0L) > 0L) {
            ((song!!.timeListened!! * 100.0) / state.totalPlayTimeMs).roundToInt().coerceIn(1, 100)
        } else {
            0
        }

        texts["song_title"] = title
        texts["song_artist"] = artist
        texts["row_plays_value"] = numFmt.format(plays)
        texts["row_minutes_value"] = numFmt.format(songMinutes)
        texts["row_first_label"] = "Del total"
        texts["row_first_value"] = if (sharePct > 0) "$sharePct %" else "—"
        texts["row_track_value"] = "I · lado A"

        photos["cover"] = song?.thumbnailUrl?.takeIf { it.isNotBlank() }
        initials["cover"] = firstLetter(title)
    }

    private fun bindTopArtista(
        periodStyle: CodicePeriodStyle,
        state: WrappedState,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
        photos: MutableMap<String, String?>,
        initials: MutableMap<String, String>,
        hidden: MutableSet<String>,
    ) {
        val artist = state.topArtists.firstOrNull()
        val artistName = artist?.title?.takeIf { it.isNotBlank() } ?: "—"
        val artistMinutes = (artist?.timeListened ?: 0L) / 60_000L
        val artistSongs = state.topSongs.filter {
            !it.artistName.isNullOrBlank() &&
                it.artistName.contains(artistName, ignoreCase = true)
        }
        val sharePct = if (state.totalPlayTimeMs > 0L && (artist?.timeListened ?: 0L) > 0L) {
            ((artist!!.timeListened!! * 100.0) / state.totalPlayTimeMs).roundToInt().coerceIn(1, 100)
        } else {
            0
        }

        texts["artist_name"] = artistName
        texts["artist_stats"] = when {
            artistSongs.isNotEmpty() -> "${numFmt.format(artistMinutes)} minutos · ${artistSongs.size} ${if (artistSongs.size == 1) "canción" else "canciones"}"
            sharePct > 0 -> "${numFmt.format(artistMinutes)} minutos · $sharePct % del total"
            else -> "${numFmt.format(artistMinutes)} minutos"
        }
        texts["streak_note"] = "voz principal de tu ${periodStyle.edition}"

        val topByArtist = artistSongs.firstOrNull()
        if (topByArtist != null) {
            texts["top_song_title"] = topByArtist.title
            texts["top_song_plays"] = numFmt.format(topByArtist.songCountListened)
            texts["top_song_plays_label"] = if (topByArtist.songCountListened == 1) "vez" else "veces"
        } else {
            hidden += listOf(
                "top_song_sheet",
                "top_song_label",
                "top_song_title",
                "top_song_plays",
                "top_song_plays_label",
            )
        }

        photos["artist"] = artist?.thumbnailUrl?.takeIf { it.isNotBlank() }
        initials["artist"] = firstLetter(artistName)
    }

    private fun bindTop5(
        state: WrappedState,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
        photos: MutableMap<String, String?>,
        initials: MutableMap<String, String>,
        hidden: MutableSet<String>,
    ) {
        val useSongs = state.topSongs.size >= 2
        if (useSongs) {
            val songs = state.topSongs.take(5)
            texts["subtitle"] = "de las ${songs.size} canciones que más volviste a poner"
            for (i in 1..5) {
                val song = songs.getOrNull(i - 1)
                if (song == null) {
                    hideTop5Row(i, hidden)
                } else {
                    texts["top5_rank_$i"] = romanNumerals[i - 1]
                    texts["top5_title_$i"] = song.title
                    val mins = (song.timeListened ?: 0L) / 60_000L
                    val artistPart = song.artistName?.takeIf { it.isNotBlank() }
                    texts["top5_artist_$i"] = when {
                        artistPart != null && mins > 0L -> "$artistPart · ${numFmt.format(mins)} min"
                        artistPart != null -> artistPart
                        mins > 0L -> "${numFmt.format(mins)} min"
                        else -> ""
                    }
                    if (song.songCountListened > 0) {
                        texts["top5_plays_$i"] = numFmt.format(song.songCountListened)
                        texts["top5_plays_label_$i"] = "repr."
                    } else {
                        texts["top5_plays_$i"] = numFmt.format(mins)
                        texts["top5_plays_label_$i"] = "min"
                    }
                    photos["top5_cover_$i"] = song.thumbnailUrl.takeIf { it.isNotBlank() }
                    initials["top5_cover_$i"] = firstLetter(song.title)
                }
            }
        } else {
            val artists = state.topArtists.take(5)
            texts["subtitle"] = "de los ${artists.size} artistas que más escuchaste"
            for (i in 1..5) {
                val artist = artists.getOrNull(i - 1)
                if (artist == null) {
                    hideTop5Row(i, hidden)
                } else {
                    val mins = (artist.timeListened ?: 0L) / 60_000L
                    texts["top5_rank_$i"] = romanNumerals[i - 1]
                    texts["top5_title_$i"] = artist.title
                    texts["top5_artist_$i"] = "${numFmt.format(mins)} minutos"
                    texts["top5_plays_$i"] = numFmt.format(mins)
                    texts["top5_plays_label_$i"] = "min"
                    photos["top5_cover_$i"] = artist.thumbnailUrl?.takeIf { it.isNotBlank() }
                    initials["top5_cover_$i"] = firstLetter(artist.title)
                }
            }
        }
    }

    private fun hideTop5Row(index: Int, hidden: MutableSet<String>) {
        hidden += listOf(
            "top5_thumb_$index",
            "top5_rank_$index",
            "top5_title_$index",
            "top5_artist_$index",
            "top5_plays_$index",
            "top5_plays_label_$index",
        )
    }

    private fun bindCelVsLaptop(
        phoneMs: Long,
        desktopMs: Long,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
        widthOverrides: MutableMap<String, Float>,
    ) {
        val total = (phoneMs + desktopMs).coerceAtLeast(1L)
        val celShare = (phoneMs.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
        val celPct = (celShare * 100f).roundToInt().coerceIn(0, 100)
        val laptopPct = (100 - celPct).coerceIn(0, 100)
        val celMins = phoneMs / 60_000L
        val laptopMins = desktopMs / 60_000L

        texts["cassette_title"] = "mimusic · cinta del periodo"
        texts["cassette_pct_cel"] = "$celPct %"
        texts["cassette_pct_laptop"] = "$laptopPct %"
        texts["cel_pct"] = celPct.toString()
        texts["laptop_pct"] = laptopPct.toString()
        texts["cel_minutes"] = "${numFmt.format(celMins)} minutos"
        texts["laptop_minutes"] = "${numFmt.format(laptopMins)} minutos"
        texts["bar_note"] = String.format(Locale.US, "%.2f en celular · %.2f en laptop", celShare, 1f - celShare)
        // ratio_bar_outline has w = 850px in portrait 05-cel-vs-laptop.json
        widthOverrides["ratio_bar_fill"] = 850f * celShare
    }

    private fun bindPerfilMusical(
        context: Context,
        state: WrappedState,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
    ) {
        val profile = state.listenerProfile ?: return
        texts["profile_name"] = context.getString(profile.titleRes)
        texts["profile_desc"] = context.getString(profile.descriptionRes, profile.metric)

        val peakEntry = state.hourly.maxByOrNull { it.second }?.takeIf { it.second > 0L }
        if (peakEntry != null) {
            texts["row_peak_label"] = "Hora pico"
            texts["row_peak_value"] = formatHour12(peakEntry.first)
        } else {
            texts["row_peak_label"] = "Índice"
            texts["row_peak_value"] = if (profile.isPercent) "${profile.metric} %" else numFmt.format(profile.metric)
        }

        val repeatRatio = if (state.uniqueSongCount > 0 && state.totalPlays > 0) {
            state.totalPlays.toDouble() / state.uniqueSongCount.toDouble()
        } else {
            0.0
        }
        if (repeatRatio > 0.0) {
            texts["row_repeat_label"] = "Repetición"
            texts["row_repeat_value"] = when {
                repeatRatio >= 4.0 -> "alta"
                repeatRatio >= 2.0 -> "media"
                else -> "explorador"
            }
        } else {
            texts["row_repeat_label"] = "Canciones"
            texts["row_repeat_value"] = numFmt.format(state.uniqueSongCount)
        }
    }

    private fun bindDatoSorpresa(
        state: WrappedState,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
    ) {
        when (val fact = state.surpriseFact) {
            is SurpriseFact.MostMusicalDay -> {
                val hours = fact.minutes / 60L
                val remMin = fact.minutes % 60L
                texts["intro"] = "Tu día más musical sumó"
                texts["stat_minutes"] = numFmt.format(fact.minutes)
                texts["stat_minutes_unit"] = "min"
                texts["margin_note"] = "¡tu jornada récord!"
                texts["slip_date"] = fact.dayLabel
                texts["slip_desc"] = when {
                    hours >= 1L && remMin > 0L -> "$hours h $remMin min de música"
                    hours >= 1L -> "$hours ${if (hours == 1L) "hora" else "horas"} de música"
                    else -> "${numFmt.format(fact.minutes)} minutos seguidos"
                }
                texts["slip_time"] = "en una sola fecha"
                texts["footer_note"] = "nota al margen: el día que más música sonó en tu periodo"
            }
            is SurpriseFact.MostRepeatedSong -> {
                texts["intro"] = "Tu pista en bucle sonó"
                texts["stat_minutes"] = numFmt.format(fact.plays)
                texts["stat_minutes_unit"] = "veces"
                texts["margin_note"] = "¡sin parar de girar!"
                texts["slip_date"] = fact.title
                texts["slip_desc"] = "la canción más repetida"
                texts["slip_time"] = "${numFmt.format(fact.plays)} reproducciones"
                texts["footer_note"] = "nota al margen: la pista que más veces volviste a poner"
            }
            null -> Unit
        }
    }

    private fun bindComparacion(
        context: Context,
        period: RecapPeriod,
        state: WrappedState,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
    ) {
        val comp = state.comparison ?: return
        val prevMinutes = (state.totalMinutes - comp.deltaMinutes).coerceAtLeast(0L)
        val prevLabel = period.previous?.label(context) ?: "Anterior"
        val currLabel = period.label(context)
        val sign = if (comp.isUp) "+" else "-"
        val diffSign = if (comp.deltaMinutes >= 0) "+" else "-"

        texts["delta"] = "$sign${comp.percent.roundToInt()} %"
        texts["vinyl_2025_rpm"] = "33⅓"
        texts["vinyl_2026_rpm"] = if (comp.isUp) "45" else "33⅓"
        texts["note_2025"] = "$prevLabel, a 33⅓ r.p.m."
        texts["sheet_label"] = "comparado con ${prevLabel.lowercase(Locale.getDefault())}"
        texts["row_2025_label"] = prevLabel
        texts["row_2025_value"] = "${numFmt.format(prevMinutes)} min"
        texts["row_2026_label"] = currLabel
        texts["row_2026_value"] = "${numFmt.format(state.totalMinutes)} min"
        texts["row_diff_value"] = "$diffSign${numFmt.format(abs(comp.deltaMinutes))} min"
        texts["footer_note"] = if (comp.isUp) {
            "subiste el ritmo: el disco gira más rápido en este periodo"
        } else {
            "un tempo más sereno respecto al periodo anterior"
        }
    }

    private fun bindPlaylists(
        context: Context,
        period: RecapPeriod,
        state: WrappedState,
        numFmt: NumberFormat,
        texts: MutableMap<String, String>,
        photos: MutableMap<String, String?>,
        initials: MutableMap<String, String>,
        hidden: MutableSet<String>,
    ) {
        data class MixtapeRow(val name: String, val meta: String, val coverUrl: String?)

        val rows = buildList {
            state.topPlaylist?.let { pl ->
                val mins = pl.playTimeMs / 60_000L
                val meta = if (pl.playCount > 0) {
                    "${numFmt.format(pl.playCount)} repr. · ${numFmt.format(mins)} min"
                } else {
                    "${numFmt.format(mins)} min"
                }
                add(MixtapeRow(pl.name, meta, pl.thumbnailUrl))
            }
            if (state.topSongs.isNotEmpty()) {
                val count = minOf(state.topSongs.size, period.maxPlaylistSongs)
                add(
                    MixtapeRow(
                        name = period.playlistName(context),
                        meta = "$count canciones · ${numFmt.format(state.totalMinutes)} min",
                        coverUrl = state.topSongs.firstOrNull()?.thumbnailUrl,
                    ),
                )
            }
            state.topAlbum?.takeIf { size < 3 }?.let { album ->
                val mins = (album.timeListened ?: 0L) / 60_000L
                add(
                    MixtapeRow(
                        name = album.title,
                        meta = "${numFmt.format(mins)} min",
                        coverUrl = album.thumbnailUrl,
                    ),
                )
            }
        }

        texts["title"] = when (rows.size) {
            1 -> "Tu cinta"
            2 -> "Dos cintas"
            else -> "Tres cintas"
        }

        for (i in 1..3) {
            val row = rows.getOrNull(i - 1)
            if (row == null) {
                hidden += listOf(
                    "playlist_sheet_$i",
                    "playlist_${i}_cassette",
                    "playlist_${i}_cassette_title",
                    "playlist_${i}_kicker",
                    "playlist_${i}_name",
                    "playlist_${i}_meta",
                    "playlist_${i}_cover",
                )
            } else {
                texts["playlist_${i}_kicker"] = "cinta ${romanNumerals[i - 1].lowercase(Locale.ROOT)}"
                texts["playlist_${i}_name"] = row.name
                texts["playlist_${i}_cassette_title"] = row.name.lowercase(Locale.getDefault()).take(18)
                texts["playlist_${i}_meta"] = row.meta
                photos["playlist_cover_$i"] = row.coverUrl?.takeIf { it.isNotBlank() }
                initials["playlist_cover_$i"] = firstLetter(row.name)
            }
        }
    }

    private fun bindCierre(
        context: Context,
        period: RecapPeriod,
        periodKey: CodicePeriodKey,
        periodStyle: CodicePeriodStyle,
        periodLabel: String,
        state: WrappedState,
        numFmt: NumberFormat,
        firstName: String?,
        userAvatarUrl: String?,
        phoneMs: Long,
        desktopMs: Long,
        texts: MutableMap<String, String>,
        photos: MutableMap<String, String?>,
        initials: MutableMap<String, String>,
        hidden: MutableSet<String>,
    ) {
        val topSong = state.topSongs.firstOrNull()
        val topArtist = state.topArtists.firstOrNull()
        val hasMultiDevice = phoneMs > 0L && desktopMs > 0L

        val periodTitle = when (periodKey) {
            CodicePeriodKey.ANIO -> "Wrapped ${toRomanYear((period as? RecapPeriod.Year)?.year ?: period.start.year)}"
            CodicePeriodKey.MEDIO_ANIO -> "Wrapped · $periodLabel"
            CodicePeriodKey.MES -> "Recap · $periodLabel"
            CodicePeriodKey.SEMANA -> "Recap · $periodLabel"
        }
        val personSuffix = if (firstName != null) " de $firstName" else ""
        val songLine = if (topSong != null) "con ${topSong.title}\npor delante." else "canción tras canción."
        val deviceLine = if (hasMultiDevice) "escuchados en cel y laptop," else "en ${numFmt.format(state.uniqueSongCount)} canciones distintas,"

        texts["colophon"] = buildString {
            append("Aquí termina tu ${periodStyle.edition}\n")
            append("del $periodTitle$personSuffix:\n")
            append("${numFmt.format(state.totalMinutes)} minutos de música,\n")
            append("$deviceLine\n")
            append(songLine)
        }

        texts["row_total_value"] = "${numFmt.format(state.totalMinutes)} min"
        texts["row_song_value"] = topSong?.title ?: "—"
        texts["row_artist_value"] = topArtist?.title ?: "—"

        if (hasMultiDevice) {
            val totalDev = (phoneMs + desktopMs).coerceAtLeast(1L)
            val celPct = ((phoneMs * 100.0) / totalDev).roundToInt().coerceIn(0, 100)
            texts["row_devices_label"] = "Cel / laptop"
            texts["row_devices_value"] = "$celPct / ${100 - celPct}"
        } else {
            texts["row_devices_label"] = "Canciones"
            texts["row_devices_value"] = numFmt.format(state.uniqueSongCount)
        }

        val profile = state.listenerProfile
        if (profile != null) {
            texts["row_profile_label"] = "Perfil"
            texts["row_profile_value"] = context.getString(profile.titleRes)
        } else {
            texts["row_profile_label"] = "Artistas"
            texts["row_profile_value"] = numFmt.format(state.uniqueArtistCount)
        }

        texts["thanks"] = if (firstName != null) "Gracias por escuchar, $firstName." else "Gracias por escuchar."
        texts["next_note"] = "hasta el próximo ${periodStyle.edition}"
        if (firstName != null) {
            texts["user_profile_name"] = firstName
        } else {
            hidden += "user_profile_name"
        }

        photos["user_profile"] = userAvatarUrl
        initials["user_profile"] = firstLetter(firstName ?: "M")
    }

    private fun buildPeriodHeader(
        period: RecapPeriod,
        periodKey: CodicePeriodKey,
        periodLabel: String,
        side: String,
    ): String {
        val base = when (periodKey) {
            CodicePeriodKey.SEMANA -> "recap semanal · ${periodLabel.lowercase(Locale.getDefault())}"
            CodicePeriodKey.MES -> "recap mensual · ${periodLabel.lowercase(Locale.getDefault())}"
            CodicePeriodKey.MEDIO_ANIO -> "wrapped · ${periodLabel.lowercase(Locale.getDefault())}"
            CodicePeriodKey.ANIO -> {
                val yr = (period as? RecapPeriod.Year)?.year ?: period.start.year
                "wrapped anual · ${toRomanYear(yr).lowercase(Locale.ROOT)}"
            }
        }
        return "$base · lado ${side.lowercase(Locale.ROOT)}"
    }

    private fun formatHour12(hour24: Int): String {
        val h = hour24.coerceIn(0, 23)
        return when {
            h == 0 -> "12 AM"
            h < 12 -> "$h AM"
            h == 12 -> "12 PM"
            else -> "${h - 12} PM"
        }
    }

    private fun firstLetter(value: String): String =
        value.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "M"

    internal fun toRomanYear(year: Int): String {
        if (year <= 0 || year > 3999) return year.toString()
        val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val symbols = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        var n = year
        return buildString {
            for (i in values.indices) {
                while (n >= values[i]) {
                    append(symbols[i])
                    n -= values[i]
                }
            }
        }
    }
}

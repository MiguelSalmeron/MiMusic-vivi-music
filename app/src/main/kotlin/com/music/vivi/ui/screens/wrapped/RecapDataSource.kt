/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import com.music.vivi.db.DatabaseDao
import com.music.vivi.mimusic.MimusicCloud
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Where Recap numbers come from: the local Room history or the MIMUSIC cloud (Supabase RPCs).
 * Period machinery, eligibility and slides do not care which one answers.
 */
interface RecapDataSource {
    /**
     * Totals for [period]. When [detailed] is false, implementations may skip the unique artist
     * and album counts and the daily/hourly/device breakdowns (Hub and Home only need totals).
     */
    suspend fun summary(period: RecapPeriod, hideVideos: Boolean, detailed: Boolean = true): RecapSummary

    suspend fun top(
        kind: RecapTopKind,
        period: RecapPeriod,
        limit: Int,
        offset: Int,
        hideVideos: Boolean,
    ): List<RecapTopItem>

    /** Bounds of the stored history, or null when they cannot be determined. */
    suspend fun bounds(): RecapBounds?
}

/** Today's queries over the local `event` table. Used as fallback and when cloud recaps are off. */
class RoomRecapDataSource(private val databaseDao: DatabaseDao) : RecapDataSource {

    override suspend fun summary(period: RecapPeriod, hideVideos: Boolean, detailed: Boolean): RecapSummary =
        withContext(Dispatchers.IO) {
            val from = period.fromMillis
            val toExclusive = period.toExclusiveMillis
            val legacyTo = period.toInclusiveMillis
            coroutineScope {
                val stats = async { databaseDao.periodStats(from, toExclusive, hideVideos).first() }
                val artists = if (detailed) async {
                    databaseDao.getUniqueArtistCountInRange(from, legacyTo, hideVideos).first()
                } else null
                val albums = if (detailed) async {
                    databaseDao.getUniqueAlbumCountInRange(from, legacyTo, hideVideos).first()
                } else null
                val daily = if (detailed) async {
                    databaseDao.dailyPlayTimeFiltered(from, toExclusive, hideVideos).first()
                } else null
                val hourly = if (detailed) async {
                    databaseDao.hourlyPlayTimeFiltered(from, toExclusive, hideVideos).first()
                } else null
                val s = stats.await()
                RecapSummary(
                    totalPlayTimeMs = s.totalPlayTime,
                    plays = s.totalPlays,
                    uniqueSongs = s.uniqueSongs,
                    uniqueArtists = artists?.await() ?: 0,
                    uniqueAlbums = albums?.await() ?: 0,
                    daily = daily?.await().orEmpty().map { it.day to it.playTime },
                    hourly = hourly?.await().orEmpty().map { it.hour to it.playTime },
                )
            }
        }

    override suspend fun top(
        kind: RecapTopKind,
        period: RecapPeriod,
        limit: Int,
        offset: Int,
        hideVideos: Boolean,
    ): List<RecapTopItem> = withContext(Dispatchers.IO) {
        // Legacy queries use `timestamp > from` and `timestamp <= to`.
        val legacyFrom = period.fromMillis - 1
        val legacyTo = period.toInclusiveMillis
        when (kind) {
            RecapTopKind.SONG -> databaseDao.mostPlayedSongsStats(
                fromTimeStamp = legacyFrom,
                limit = limit,
                offset = offset,
                toTimeStamp = legacyTo,
                excludeVideos = hideVideos,
            ).first().map {
                RecapTopItem(
                    key = it.id,
                    title = it.title,
                    subtitle = it.artistName,
                    thumbnailUrl = it.thumbnailUrl,
                    playMs = it.timeListened ?: 0L,
                    plays = it.songCountListened,
                )
            }

            RecapTopKind.ARTIST -> databaseDao.mostPlayedArtists(
                fromTimeStamp = legacyFrom,
                limit = limit,
                offset = offset,
                toTimeStamp = legacyTo,
                excludeVideos = hideVideos,
            ).first().map {
                RecapTopItem(
                    key = it.id,
                    title = it.title,
                    subtitle = null,
                    thumbnailUrl = it.thumbnailUrl,
                    playMs = it.timeListened ?: 0L,
                    plays = 0,
                )
            }

            RecapTopKind.ALBUM -> databaseDao.mostPlayedAlbums(
                fromTimeStamp = legacyFrom,
                limit = limit,
                offset = offset,
                toTimeStamp = legacyTo,
                excludeVideos = hideVideos,
            ).first().map {
                RecapTopItem(
                    key = it.id,
                    title = it.title,
                    subtitle = it.artists.takeIf { artists -> artists.isNotEmpty() }
                        ?.joinToString(", ") { artist -> artist.name },
                    thumbnailUrl = it.thumbnailUrl,
                    playMs = it.timeListened ?: 0L,
                    plays = 0,
                )
            }

            RecapTopKind.PLAYLIST -> databaseDao.mostPlayedPlaylists(
                fromTimeStamp = period.fromMillis,
                toTimeStamp = period.toExclusiveMillis,
                excludeVideos = hideVideos,
                limit = limit + offset,
            ).first().drop(offset).map { stat ->
                val origin = databaseDao.playlistOrigin(stat.playlistKey).first()
                val localId = stat.playlistKey.takeIf { it.startsWith("local:") }?.removePrefix("local:")
                val localName = localId?.let { databaseDao.playlist(it).first()?.playlist?.name }
                RecapTopItem(
                    key = stat.playlistKey,
                    title = localName ?: origin?.name,
                    subtitle = null,
                    thumbnailUrl = origin?.thumbnailUrl,
                    playMs = stat.playTimeMs,
                    plays = stat.playCount,
                )
            }
        }
    }

    override suspend fun bounds(): RecapBounds? = withContext(Dispatchers.IO) {
        val first = databaseDao.firstEvent().first() ?: return@withContext RecapBounds(null, null, 0)
        val last = databaseDao.lastEvent().first()
        // Real UTC (same helper as live upload / backfill) so cloud bounds compare without a TZ skew.
        RecapBounds(
            firstAtMs = com.music.vivi.mimusic.MimusicTime.roomWallClockToUtcMillis(first.event.timestamp),
            lastAtMs = last?.event?.timestamp?.let {
                com.music.vivi.mimusic.MimusicTime.roomWallClockToUtcMillis(it)
            },
            plays = databaseDao.eventCount().first(),
        )
    }
}

/** Recap numbers computed by the `stats_*` RPCs of the MIMUSIC cloud. Throws when unavailable. */
class CloudRecapDataSource(private val cloud: MimusicCloud, private val device: String? = null, private val exclude: Boolean = false) : RecapDataSource {

    override suspend fun summary(period: RecapPeriod, hideVideos: Boolean, detailed: Boolean): RecapSummary {
        val range = period.cloudRange()
        val obj = cloud.statsSummary(range.from, range.to, range.tz, hideVideos, device)
            ?: throw IOException("stats_summary unavailable")
        require(listOf("total_ms", "plays", "unique_songs", "unique_artists", "unique_albums").all {
            (obj[it] as? JsonPrimitive)?.longOrNull != null
        })
        require(listOf("daily", "hourly", "by_device").all { obj[it] is JsonArray })
        return mapCloudSummary(obj).also { summary ->
            require(summary.daily.sumOf { it.second } == summary.totalPlayTimeMs)
            require(summary.hourly.sumOf { it.second } == summary.totalPlayTimeMs)
        }
    }

    override suspend fun top(
        kind: RecapTopKind,
        period: RecapPeriod,
        limit: Int,
        offset: Int,
        hideVideos: Boolean,
    ): List<RecapTopItem> = fetchTop(kind, period, limit, offset, hideVideos)

    internal suspend fun fetchTop(
        kind: RecapTopKind,
        period: RecapPeriod,
        limit: Int,
        offset: Int,
        hideVideos: Boolean,
        useDeviceRpc: Boolean = false,
        deviceLabel: String? = null,
    ): List<RecapTopItem> {
        val range = period.cloudRange()
        val array = cloud.statsTop(
            kind = kind.name.lowercase(),
            fromDate = range.from,
            toDate = range.to,
            tz = range.tz,
            limit = limit,
            offset = offset,
            excludeVideos = hideVideos,
            useDeviceRpc = useDeviceRpc,
            deviceLabel = deviceLabel,
        ) ?: throw IOException("stats_top unavailable")
        return mapCloudTop(array).also { require(it.size == array.size) }
    }

    override suspend fun bounds(): RecapBounds? {
        val obj = cloud.statsBounds(device, exclude) ?: return null
        return RecapBounds(
            firstAtMs = obj.string("first_at")?.let(::parseInstantMillis),
            lastAtMs = obj.string("last_at")?.let(::parseInstantMillis),
            plays = obj.int("plays"),
        )
    }
}

internal data class CloudRange(val startUtc: Instant, val endUtc: Instant, val zone: ZoneId) {
    val from get() = startUtc.atZone(zone).toLocalDate().toString()
    val to get() = endUtc.atZone(zone).toLocalDate().toString()
    val tz get() = zone.id
}

internal fun RecapPeriod.cloudRange(zone: ZoneId = ZoneId.systemDefault()): CloudRange {
    val end = endExclusive
    val endDate = if (end.toLocalTime() == LocalTime.MIDNIGHT) end.toLocalDate() else end.toLocalDate().plusDays(1)
    return CloudRange(
        start.toLocalDate().atStartOfDay(zone).toInstant(),
        endDate.atStartOfDay(zone).toInstant(),
        zone,
    )
}

/** Cloud `first_at` / `last_at` are real timestamptz → Instant (not Room wall-clock-as-UTC). */
private fun parseInstantMillis(value: String): Long? = runCatching {
    OffsetDateTime.parse(value).toInstant().toEpochMilli()
}.recoverCatching {
    Instant.parse(value).toEpochMilli()
}.getOrNull()

private fun JsonObject.string(name: String): String? =
    (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

private fun JsonObject.long(name: String): Long = (this[name] as? JsonPrimitive)?.longOrNull ?: 0L

private fun JsonObject.int(name: String): Int = (this[name] as? JsonPrimitive)?.intOrNull ?: 0

private fun JsonObject.array(name: String): List<JsonElement> = (this[name] as? JsonArray).orEmpty()

internal fun mapCloudSummary(obj: JsonObject) = RecapSummary(
    totalPlayTimeMs = obj.long("total_ms"),
    plays = obj.int("plays"),
    uniqueSongs = obj.int("unique_songs"),
    uniqueArtists = obj.int("unique_artists"),
    uniqueAlbums = obj.int("unique_albums"),
    daily = obj.array("daily").mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val day = o.string("day") ?: return@mapNotNull null
        day to o.long("ms")
    },
    hourly = obj.array("hourly").mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val hour = (o["hour"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
        hour to o.long("ms")
    },
    byDevice = obj.array("by_device").mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val device = o.string("device") ?: return@mapNotNull null
        device to o.long("ms")
    },
)

internal fun mapCloudTop(array: JsonArray) = array.mapNotNull { el ->
    val o = el as? JsonObject ?: return@mapNotNull null
    val key = o.string("key") ?: return@mapNotNull null
    RecapTopItem(
        key = key,
        title = o.string("title"),
        subtitle = o.string("subtitle"),
        thumbnailUrl = o.string("thumbnail_url"),
        playMs = o.long("play_ms"),
        plays = o.int("plays"),
        devices = (o["devices"] as? JsonObject).orEmpty().mapValues { (_, value) ->
            (value as? JsonPrimitive)?.longOrNull ?: 0L
        },
    )
}

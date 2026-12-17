/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import android.graphics.BitmapFactory
import com.music.vivi.R
import com.music.vivi.constants.ArtistSongSortType
import com.music.vivi.constants.CloudRecapsKey
import com.music.vivi.constants.HideVideoSongsKey
import com.music.vivi.db.DatabaseDao
import com.music.vivi.db.entities.PlaylistEntity
import com.music.vivi.db.entities.SongEntity
import com.music.vivi.db.entities.RecapRecordEntity
import com.music.vivi.mimusic.MimusicSync
import com.music.vivi.repositories.PlaylistMembershipRepository
import com.music.vivi.utils.PlaylistCandidate
import com.music.vivi.utils.PlaylistEstimationCalculator
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class WrappedManager(
    private val databaseDao: DatabaseDao,
    private val context: Context,
    private val playlistMembershipRepository: PlaylistMembershipRepository,
    private val recapSelector: SelectingRecapDataSource,
) {
    private val loadMutex = Mutex()
    private var loadedMembershipRevision = -1L
    private var loadedHideVideos: Boolean? = null
    private var loadedCloudRecaps: Boolean? = null
    private var loadedRecapCacheVersion = -1L
    val membershipRevision = playlistMembershipRepository.revision

    private val _state = MutableStateFlow(WrappedState())
    val state = _state.asStateFlow()

    init {
        MimusicSync.addRecapInvalidationListener {
            loadedRecapCacheVersion = -1L
            _state.value = WrappedState()
        }
    }

    /**
     * Loads every metric for [period]. Runs on the caller scope, there are no jobs owned by
     * this singleton, so leaving the screen cancels the load.
     */
    suspend fun prepare(period: RecapPeriod, force: Boolean = false) {
        loadMutex.withLock {
            val extended = period !is RecapPeriod.Week && period !is RecapPeriod.Month
            val revision = membershipRevision.value
            val hideVideos = context.dataStore.get(HideVideoSongsKey, false)
            val cloudRecaps = context.dataStore.get(CloudRecapsKey, false)
            val cacheVersion = MimusicSync.recapCacheVersion.value
            if (!force && _state.value.period?.key == period.key && _state.value.isDataReady &&
                loadedHideVideos == hideVideos && loadedCloudRecaps == cloudRecaps &&
                loadedRecapCacheVersion == cacheVersion &&
                (!extended || loadedMembershipRevision == revision)
            ) return
            _state.value = WrappedState(period = period, isDataReady = false)

            withContext(Dispatchers.IO) {
                var selection = recapSelector.select(period, hideVideos, detailed = true, useCache = false)
                val loaded = try {
                    loadMetrics(period, selection, extended, hideVideos)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!selection.isCloud) throw e
                    Timber.tag("WrappedManager").w(e, "Cloud recap tops failed; using local data")
                    selection = recapSelector.roomSelection(period, hideVideos)
                    loadMetrics(period, selection, extended, hideVideos)
                }
                val summary = loaded.summary

                val topSongs = loaded.songs
                val totalMinutes = summary.totalPlayTimeMs / 60_000
                val record = databaseDao.recapRecord(period.key).first()
                val hasPlaylist = record?.playlistId?.let { id ->
                    databaseDao.playlist(id).first()?.playlist != null
                } ?: false

                val baseState = WrappedState(
                    period = period,
                    totalMinutes = totalMinutes,
                    totalPlayTimeMs = summary.totalPlayTimeMs,
                    totalPlays = summary.plays,
                    byDevice = summary.byDevice,
                    hourly = summary.hourly,
                    topSongs = topSongs,
                    topArtists = loaded.artists,
                    top5Albums = loaded.albums,
                    topAlbum = loaded.albums.firstOrNull(),
                    uniqueSongCount = summary.uniqueSongs,
                    uniqueArtistCount = summary.uniqueArtists,
                    totalAlbums = summary.uniqueAlbums,
                    hasPlaylist = hasPlaylist,
                    localOnly = selection.localOnly,
                    needsBackfill = selection.needsBackfill,
                )

                val meetsThreshold =
                    totalMinutes >= period.minMinutes && summary.uniqueSongs >= period.minSongs

                if (!meetsThreshold) {
                    _state.value = baseState.copy(
                        isDataReady = true,
                        belowThreshold = BelowThreshold(
                            missingMinutes = period.missingMinutes(totalMinutes),
                            missingSongs = period.missingSongs(summary.uniqueSongs),
                        ),
                    )
                    loadedHideVideos = hideVideos
                    loadedCloudRecaps = cloudRecaps
                    loadedRecapCacheVersion = cacheVersion
                    loadedMembershipRevision = revision
                    return@withContext
                }

                val comparison = if (extended) {
                    loadComparison(period, selection.source, totalMinutes, hideVideos)
                } else null
                val profile = if (extended && period.supportsProfile) computeListenerProfile(
                    ListenerProfileStats(
                        totalPlayTime = summary.totalPlayTimeMs,
                        lateNightPlayTime = summary.hourly
                            .filter { it.first in 0..5 }
                            .sumOf { it.second },
                        topAlbumTime = baseState.topAlbum?.timeListened ?: 0L,
                        topArtistTime = baseState.topArtists.firstOrNull()?.timeListened ?: 0L,
                        topSongTime = topSongs.firstOrNull()?.timeListened ?: 0L,
                        topSongPlays = topSongs.firstOrNull()?.songCountListened ?: 0,
                        uniqueSongCount = summary.uniqueSongs,
                        uniqueArtistCount = summary.uniqueArtists,
                        totalPlays = summary.plays,
                    ),
                ) else null
                val surprise = if (extended) buildSurpriseFact(summary, topSongs) else null
                val topPlaylist = if (extended) loadTopPlaylist(period, selection, hideVideos) else null

                val slides = RecapSlides.build(
                    period = period,
                    input = RecapSlideInput(
                        topSongCount = topSongs.size,
                        hasAlbum = baseState.topAlbum != null,
                        topAlbumCount = loaded.albums.size,
                        hasArtist = baseState.topArtists.firstOrNull() != null,
                        topArtistCount = loaded.artists.size,
                        uniqueSongCount = summary.uniqueSongs,
                        uniqueAlbumCount = summary.uniqueAlbums,
                        uniqueArtistCount = summary.uniqueArtists,
                        hasTopPlaylist = topPlaylist != null,
                    ),
                    comparison = comparison,
                    profile = profile,
                    surprise = surprise,
                )

                val trackMap = buildTrackMap(baseState, slides, period)

                _state.value = baseState.copy(
                    isDataReady = true,
                    slides = slides,
                    trackMap = trackMap,
                    comparison = comparison,
                    listenerProfile = profile,
                    surpriseFact = surprise,
                    topPlaylist = topPlaylist,
                )
                loadedHideVideos = hideVideos
                loadedCloudRecaps = cloudRecaps
                loadedRecapCacheVersion = cacheVersion
                loadedMembershipRevision = revision
                Timber.tag("WrappedManager").d("Prepared ${period.key}: ${slides.size} slides")
            }
        }
    }

    private suspend fun loadTopPlaylist(
        period: RecapPeriod,
        selection: SelectingRecapDataSource.Selection,
        hideVideos: Boolean,
    ): TopPlaylist? {
        val item = try {
            selection.source.top(RecapTopKind.PLAYLIST, period, limit = 1, offset = 0, hideVideos = hideVideos)
                .firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("WrappedManager").w(e, "Top playlist unavailable for ${period.key}")
            return null
        }
        if (item != null) return topPlaylistFrom(item)
        // Estimating from playlist membership only makes sense for local history.
        return if (selection.isCloud) null else estimateTopPlaylist(period, hideVideos)
    }

    /**
     * Local keys are `local:<id>` / `remote:<browseId>`; cloud keys are the bare context id, so the
     * kind is resolved against the local playlists.
     */
    private suspend fun topPlaylistFrom(item: RecapTopItem): TopPlaylist {
        val raw = item.key
        val explicitRemote = raw.startsWith("remote:")
        val explicitLocal = raw.startsWith("local:")
        val id = raw.removePrefix("remote:").removePrefix("local:")
        val localPlaylist = if (explicitRemote) null else databaseDao.playlist(id).first()?.playlist
        val isLocal = when {
            explicitLocal -> true
            explicitRemote -> false
            localPlaylist != null -> true
            else -> databaseDao.playlistOrigin("local:$id").first() != null
        }
        val playlistKey = if (isLocal) "local:$id" else "remote:$id"
        val origin = databaseDao.playlistOrigin(playlistKey).first()
        val name = localPlaylist?.name
            ?: item.title?.takeIf { it.isNotBlank() }
            ?: origin?.name
            ?: context.getString(R.string.stats_unknown_playlist)
        return TopPlaylist(
            key = playlistKey,
            name = name,
            playTimeMs = item.playMs,
            playCount = item.plays,
            thumbnailUrl = origin?.thumbnailUrl ?: item.thumbnailUrl,
            isAvailable = if (isLocal) localPlaylist != null else true,
            localId = id.takeIf { isLocal },
            browseId = id.takeUnless { isLocal },
            isEstimated = false,
        )
    }

    private suspend fun estimateTopPlaylist(period: RecapPeriod, hideVideos: Boolean): TopPlaylist? {
        val from = period.fromMillis
        val toExclusive = period.toExclusiveMillis
        val songPlayTimes = databaseDao.songPlayTimesInRange(
            fromTimeStamp = from,
            toTimeStamp = toExclusive,
            excludeVideos = hideVideos,
        ).first().associate { it.songId to it.totalPlayTime }

        if (songPlayTimes.isEmpty()) return null

        val allSongMaps = databaseDao.allPlaylistSongMaps().first()
        val songsByPlaylist = allSongMaps.groupBy { it.playlistId }
        val localPlaylists = databaseDao.playlistsByNameAsc().first()
        val remoteSnapshots = playlistMembershipRepository.getAllRemoteSnapshots()

        val localCandidates = localPlaylists.mapNotNull { p ->
            if (p.id == "LMR" || p.id == "DL") return@mapNotNull null
            val songs = songsByPlaylist[p.id]?.map { it.songId }?.toSet().orEmpty()
            if (songs.isEmpty()) return@mapNotNull null
            val key = if (p.playlist.browseId != null) "remote:${p.playlist.browseId}" else "local:${p.id}"
            PlaylistCandidate(
                key = key,
                localId = p.id,
                browseId = p.playlist.browseId,
                name = p.playlist.name,
                thumbnailUrl = p.playlist.thumbnailUrl ?: p.songThumbnails.firstOrNull { it != null },
                songIds = songs,
                isAvailable = true,
                isComplete = p.playlist.browseId == null || p.playlist.isLocal ||
                    (p.playlist.remoteSongCount != null && songs.size == p.playlist.remoteSongCount),
            )
        }

        val remoteCandidates = remoteSnapshots.values
            .filter { it.isComplete && it.songIds.isNotEmpty() }
            .map { s ->
                PlaylistCandidate(
                    key = s.key,
                    localId = null,
                    browseId = s.browseId,
                    name = s.name,
                    thumbnailUrl = s.thumbnailUrl,
                    songIds = s.songIds.toSet(),
                    isAvailable = true,
                    accountContext = s.accountContext,
                )
            }

        val allCandidates = PlaylistEstimationCalculator.resolveCandidates(localCandidates, remoteCandidates)
        return PlaylistEstimationCalculator.calculate(allCandidates, songPlayTimes, limit = 1,
            accountContext = playlistMembershipRepository.currentAccountContext()).firstOrNull()
    }

    private suspend fun loadComparison(
        period: RecapPeriod,
        source: RecapDataSource,
        currentMinutes: Long,
        hideVideos: Boolean,
    ): RecapComparison? {
        val previous = period.previous ?: return null
        if (!previous.isClosed) return null
        val previousStats = try {
            source.summary(previous, hideVideos, detailed = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("WrappedManager").w(e, "Previous period summary unavailable for ${previous.key}")
            return null
        }
        val previousMinutes = previousStats.totalPlayTimeMs / 60_000
        val meetsThreshold =
            previousMinutes >= previous.minMinutes && previousStats.uniqueSongs >= previous.minSongs

        return buildRecapComparison(
            currentMinutes = currentMinutes,
            previousMinutes = previousMinutes,
            previousClosed = previous.isClosed,
            previousMeetsThreshold = meetsThreshold,
        )
    }

    private fun buildSurpriseFact(
        summary: RecapSummary,
        topSongs: List<RecapSong>,
    ): SurpriseFact? {
        val bestDay = summary.daily.maxByOrNull { it.second }
        if (bestDay != null && bestDay.second > 0) {
            val label = runCatching {
                val date = java.time.LocalDate.parse(bestDay.first)
                DateTimeFormatter.ofPattern("d MMM", java.util.Locale.getDefault()).format(date)
            }.getOrDefault(bestDay.first)
            return SurpriseFact.MostMusicalDay(label, bestDay.second / 1000 / 60)
        }

        val topSong = topSongs.firstOrNull()
        if (topSong != null && topSong.songCountListened > 1) {
            return SurpriseFact.MostRepeatedSong(topSong.title, topSong.songCountListened)
        }

        return null
    }

    private suspend fun buildTrackMap(
        state: WrappedState,
        slides: List<RecapSlideType>,
        period: RecapPeriod,
    ): Map<RecapSlideType, String?> {
        val topSongs = state.topSongs
        if (topSongs.isEmpty()) return emptyMap()

        val topSong = topSongs.first()
        val introPool = topSongs.drop(5).ifEmpty { topSongs }
        val introSong = introPool.randomOrNull()?.id ?: topSong.id
        val endPool = topSongs.drop(2).take(3).ifEmpty { topSongs }
        val endSong = endPool.randomOrNull()?.id ?: topSong.id

        val albumSong = state.topAlbum?.let { album ->
            databaseDao.albumSongs(album.id).first().randomOrNull()?.id
        } ?: topSong.id

        val artistSong = state.topArtists.firstOrNull()?.let { artist ->
            val artistTopSongs = databaseDao.artistSongs(
                artistId = artist.id,
                sortType = ArtistSongSortType.PLAY_TIME,
                descending = true,
                fromTimeStamp = period.fromMillis,
                toTimeStamp = period.toInclusiveMillis,
            ).first()
            if (artistTopSongs.isEmpty()) {
                topSong.id
            } else {
                val first = artistTopSongs.first()
                if (first.id == topSong.id) {
                    artistTopSongs.getOrNull(1)?.id
                        ?: artistTopSongs.filter { it.id != topSong.id }.randomOrNull()?.id
                        ?: topSong.id
                } else {
                    first.id
                }
            }
        } ?: topSong.id

        val map = mutableMapOf<RecapSlideType, String?>()
        slides.forEach { slide ->
            map[slide] = when (slide) {
                RecapSlideType.WELCOME, RecapSlideType.MINUTES, RecapSlideType.PROFILE -> introSong
                RecapSlideType.TOP_SONG,
                RecapSlideType.TOP5_SONGS,
                RecapSlideType.TOTAL_SONGS,
                RecapSlideType.COMPARISON,
                -> topSong.id

                RecapSlideType.TOP_ALBUM,
                RecapSlideType.TOP5_ALBUMS,
                RecapSlideType.TOTAL_ALBUMS,
                -> albumSong

                RecapSlideType.TOP_ARTIST,
                RecapSlideType.TOP5_ARTISTS,
                RecapSlideType.TOTAL_ARTISTS,
                -> artistSong

                RecapSlideType.TOP_PLAYLIST -> albumSong ?: topSong.id

                RecapSlideType.SURPRISE, RecapSlideType.PLAYLIST -> endSong
                RecapSlideType.SUMMARY -> topSongs.lastOrNull()?.id ?: topSong.id
            }
        }
        return map
    }

    suspend fun createOrUpdatePlaylist(
        period: RecapPeriod,
        coverResName: String = "",
        regenerateCover: Boolean = false,
    ) {
        if (_state.value.playlistCreationState == PlaylistCreationState.Creating) return
        _state.value = _state.value.copy(playlistCreationState = PlaylistCreationState.Creating)
        try {
            withContext(Dispatchers.IO) {
                val songIds = _state.value.topSongs.take(period.maxPlaylistSongs).map { it.id }
                val record = databaseDao.recapRecord(period.key).first()
                val existing = (record?.playlistId?.let { databaseDao.playlist(it).first()?.playlist }
                    ?: databaseDao.playlist(period.playlistId).first()?.playlist)
                val id = existing?.id ?: period.playlistId
                val needsCover = existing == null || regenerateCover ||
                    RecapCoverGenerator.isLegacyAutomaticCover(context.filesDir, period.key, existing.thumbnailUrl)
                val cover = if (needsCover) {
                    RecapCoverGenerator.createAndSaveCover(context, period, _state.value.topSongs.map { it.thumbnailUrl })
                        ?: writeCoverFallback(period, coverResName)
                } else existing?.thumbnailUrl
                if (regenerateCover && cover == null) error("Could not regenerate cover")
                if (existing == null) {
                    databaseDao.insert(PlaylistEntity(
                        id = id, name = period.playlistName(context), thumbnailUrl = cover,
                        bookmarkedAt = LocalDateTime.now(), isEditable = true,
                    ))
                } else if (cover != null && cover != existing.thumbnailUrl) {
                    val current = databaseDao.playlist(existing.id).first()?.playlist
                    if (current != null && current.thumbnailUrl == existing.thumbnailUrl) {
                        databaseDao.update(current.copy(thumbnailUrl = cover))
                    }
                }
                if (!regenerateCover || existing == null) {
                    ensureSongsExist(_state.value.topSongs.take(period.maxPlaylistSongs))
                    databaseDao.replacePlaylistSongs(id, songIds)
                }
                databaseDao.insert((record ?: RecapRecordEntity(periodKey = period.key)).copy(playlistId = id))
            }
            _state.value = _state.value.copy(playlistCreationState = PlaylistCreationState.Success, hasPlaylist = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            _state.value = _state.value.copy(playlistCreationState = PlaylistCreationState.Idle)
            throw e
        } catch (e: Exception) {
            Timber.tag("WrappedManager").e(e, "Error saving recap playlist")
            _state.value = _state.value.copy(playlistCreationState = PlaylistCreationState.Error)
        }
    }

    /**
     * Cloud tops can name songs this device never stored. Insert minimal rows so the playlist
     * mapping has something to point at. Uses [DatabaseDao.insert] with OnConflictStrategy.IGNORE
     * and only for missing ids — never REPLACE — so liked/inLibrary on existing songs stay put.
     */
    private suspend fun ensureSongsExist(songs: List<RecapSong>) {
        if (songs.isEmpty()) return
        val known = databaseDao.getSongsByIds(songs.map { it.id }).map { it.song.id }.toSet()
        // insert(SongEntity) is OnConflictStrategy.IGNORE — see DatabaseDao.
        stubSongsForMissingIds(known, songs).forEach { stub ->
            databaseDao.insert(stub)
        }
    }

    suspend fun migrateLegacyCover(period: RecapPeriod) = withContext(Dispatchers.IO) {
        val record = databaseDao.recapRecord(period.key).first()
        val existing = (record?.playlistId?.let { databaseDao.playlist(it).first()?.playlist }
            ?: databaseDao.playlist(period.playlistId).first()?.playlist) ?: return@withContext
        if (!RecapCoverGenerator.isLegacyAutomaticCover(context.filesDir, period.key, existing.thumbnailUrl)) return@withContext
        val cover = kotlinx.coroutines.withTimeoutOrNull(8_000) {
            RecapCoverGenerator.createAndSaveCover(context, period, _state.value.topSongs.map { it.thumbnailUrl })
        } ?: return@withContext
        val current = databaseDao.playlist(existing.id).first()?.playlist ?: return@withContext
        if (current.thumbnailUrl == existing.thumbnailUrl) databaseDao.update(current.copy(thumbnailUrl = cover))
    }

    private fun writeCoverFallback(period: RecapPeriod, coverResName: String): String? {
        if (coverResName.isBlank() || coverResName == "viviwrapped_v1") return null
        return runCatching {
            val drawableId = context.resources.getIdentifier(coverResName, "drawable", context.packageName)
            if (drawableId == 0) return null
            val bitmap = BitmapFactory.decodeResource(context.resources, drawableId) ?: return null
            val dir = File(context.filesDir, "recap_covers").apply { mkdirs() }
            val file = File(dir, "${period.key}_mimusic_v2.png")
            FileOutputStream(file).use { output ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
            }
            file.toURI().toString()
        }.getOrNull()
    }

    private data class LoadedMetrics(
        val songs: List<RecapSong>,
        val artists: List<RecapArtist>,
        val albums: List<RecapAlbum>,
        val summary: RecapSummary,
    )

    private suspend fun loadMetrics(
        period: RecapPeriod,
        selection: SelectingRecapDataSource.Selection,
        extended: Boolean,
        hideVideos: Boolean,
    ): LoadedMetrics = coroutineScope {
        val source = selection.source
        val songs = async {
            source.top(RecapTopKind.SONG, period, period.maxPlaylistSongs, 0, hideVideos).map { it.toRecapSong() }
        }
        val artists = async {
            source.top(RecapTopKind.ARTIST, period, 5, 0, hideVideos).map { it.toRecapArtist() }
        }
        val albums = async {
            source.top(RecapTopKind.ALBUM, period, if (extended) 5 else 1, 0, hideVideos).map { it.toRecapAlbum() }
        }
        LoadedMetrics(
            songs = songs.await(),
            artists = artists.await(),
            albums = albums.await(),
            summary = selection.summary,
        )
    }
}

private fun RecapTopItem.toRecapSong() = RecapSong(
    id = key,
    title = title.orEmpty(),
    artistName = subtitle,
    thumbnailUrl = thumbnailUrl.orEmpty(),
    songCountListened = plays,
    timeListened = playMs,
)

private fun RecapTopItem.toRecapArtist() = RecapArtist(
    id = key,
    title = title.orEmpty(),
    thumbnailUrl = thumbnailUrl,
    timeListened = playMs,
)

private fun RecapTopItem.toRecapAlbum() = RecapAlbum(
    id = key,
    title = title.orEmpty(),
    thumbnailUrl = thumbnailUrl,
    timeListened = playMs,
    artistNames = subtitle?.takeIf { it.isNotBlank() },
)

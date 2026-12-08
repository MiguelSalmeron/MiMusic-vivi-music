/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import android.content.Context
import android.graphics.BitmapFactory
import com.music.vivi.R
import com.music.vivi.constants.ArtistSongSortType
import com.music.vivi.constants.HideVideoSongsKey
import com.music.vivi.db.DatabaseDao
import com.music.vivi.db.entities.PlaylistEntity
import com.music.vivi.db.entities.RecapRecordEntity
import com.music.vivi.db.entities.SongWithStats
import com.music.vivi.repositories.PlaylistMembershipRepository
import com.music.vivi.utils.PlaylistCandidate
import com.music.vivi.utils.PlaylistEstimationCalculator
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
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
) {
    private val loadMutex = Mutex()
    private var loadedMembershipRevision = -1L
    val membershipRevision = playlistMembershipRepository.revision

    private val _state = MutableStateFlow(WrappedState())
    val state = _state.asStateFlow()

    /**
     * Loads every metric for [period]. Runs on the caller scope, there are no jobs owned by
     * this singleton, so leaving the screen cancels the load.
     */
    suspend fun prepare(period: RecapPeriod, force: Boolean = false) {
        loadMutex.withLock {
            if (!force && _state.value.period?.key == period.key && _state.value.isDataReady &&
                loadedMembershipRevision == membershipRevision.value) return
            _state.value = WrappedState(period = period, isDataReady = false)

            withContext(Dispatchers.IO) {
                val hideVideos = context.dataStore.get(HideVideoSongsKey, false)
                // Legacy queries use `timestamp > from` and `timestamp <= to`.
                val from = period.fromMillis
                val toExclusive = period.toExclusiveMillis
                val legacyFrom = from - 1
                val legacyTo = period.toInclusiveMillis

                val loaded = coroutineScope {
                    val songsDeferred = async {
                        databaseDao.mostPlayedSongsStats(
                            fromTimeStamp = legacyFrom,
                            limit = 30,
                            toTimeStamp = legacyTo,
                        ).first()
                    }
                    val artistsDeferred = async {
                        databaseDao.mostPlayedArtists(
                            fromTimeStamp = legacyFrom,
                            limit = 5,
                            toTimeStamp = legacyTo,
                        ).first()
                    }
                    val albumsDeferred = async {
                        databaseDao.mostPlayedAlbums(
                            fromTimeStamp = legacyFrom,
                            limit = 5,
                            toTimeStamp = legacyTo,
                        ).first()
                    }
                    val uniqueSongsDeferred = async {
                        databaseDao.getUniqueSongCountInRangeFiltered(from, toExclusive, hideVideos).first()
                    }
                    val uniqueArtistsDeferred = async {
                        databaseDao.getUniqueArtistCountInRange(legacyFrom, legacyTo).first()
                    }
                    val uniqueAlbumsDeferred = async {
                        databaseDao.getUniqueAlbumCountInRange(legacyFrom, legacyTo).first()
                    }
                    val totalTimeDeferred = async {
                        databaseDao.getTotalPlayTimeInRangeFiltered(from, toExclusive, hideVideos).first() ?: 0L
                    }
                    val dailyDeferred = async {
                        databaseDao.dailyPlayTime(from, toExclusive).first()
                    }
                    val hourlyDeferred = async {
                        databaseDao.hourlyPlayTime(from, toExclusive).first()
                    }

                    LoadedMetrics(
                        songs = songsDeferred.await(),
                        artists = artistsDeferred.await(),
                        albums = albumsDeferred.await(),
                        uniqueSongs = uniqueSongsDeferred.await(),
                        uniqueArtists = uniqueArtistsDeferred.await(),
                        uniqueAlbums = uniqueAlbumsDeferred.await(),
                        totalPlayTimeMs = totalTimeDeferred.await(),
                        daily = dailyDeferred.await(),
                        hourly = hourlyDeferred.await(),
                    )
                }

                val topSongs = if (hideVideos) loaded.songs.filter { !it.isVideo } else loaded.songs
                val totalMinutes = loaded.totalPlayTimeMs / 1000 / 60
                val record = databaseDao.recapRecord(period.key).first()
                val hasPlaylist = record?.playlistId?.let { id ->
                    databaseDao.playlist(id).first()?.playlist != null
                } ?: false

                val baseState = WrappedState(
                    period = period,
                    totalMinutes = totalMinutes,
                    totalPlayTimeMs = loaded.totalPlayTimeMs,
                    topSongs = topSongs,
                    topArtists = loaded.artists,
                    top5Albums = loaded.albums,
                    topAlbum = loaded.albums.firstOrNull(),
                    uniqueSongCount = loaded.uniqueSongs,
                    uniqueArtistCount = loaded.uniqueArtists,
                    totalAlbums = loaded.uniqueAlbums,
                    hasPlaylist = hasPlaylist,
                )

                val meetsThreshold =
                    totalMinutes >= period.minMinutes && loaded.uniqueSongs >= period.minSongs

                if (!meetsThreshold) {
                    _state.value = baseState.copy(
                        isDataReady = true,
                        belowThreshold = BelowThreshold(
                            missingMinutes = period.missingMinutes(totalMinutes),
                            missingSongs = period.missingSongs(loaded.uniqueSongs),
                        ),
                    )
                    return@withContext
                }

                val comparison = loadComparison(period, totalMinutes, hideVideos)
                val profile = computeListenerProfile(
                    ListenerProfileStats(
                        totalPlayTime = loaded.totalPlayTimeMs,
                        lateNightPlayTime = loaded.hourly
                            .filter { it.hour in 0..5 }
                            .sumOf { it.playTime },
                        topAlbumTime = baseState.topAlbum?.timeListened ?: 0L,
                        topArtistTime = (baseState.topArtists.firstOrNull()?.timeListened ?: 0).toLong(),
                        topSongTime = topSongs.firstOrNull()?.timeListened ?: 0L,
                        topSongPlays = topSongs.firstOrNull()?.songCountListened ?: 0,
                        uniqueSongCount = loaded.uniqueSongs,
                        uniqueArtistCount = loaded.uniqueArtists,
                        totalPlays = topSongs.sumOf { it.songCountListened },
                    ),
                )
                val surprise = buildSurpriseFact(loaded, topSongs)

                val topPlaylistStat = databaseDao.mostPlayedPlaylists(
                    fromTimeStamp = from,
                    toTimeStamp = toExclusive,
                    excludeVideos = hideVideos,
                    limit = 1,
                ).first().firstOrNull()

                val topPlaylist = topPlaylistStat?.let { stat ->
                    val origin = databaseDao.playlistOrigin(stat.playlistKey).first()
                    val isRemote = stat.playlistKey.startsWith("remote:")
                    val browseId = if (isRemote) stat.playlistKey.removePrefix("remote:") else null
                    val localId = if (!isRemote && stat.playlistKey.startsWith("local:")) {
                        stat.playlistKey.removePrefix("local:")
                    } else null
                    val localPlaylist = localId?.let { databaseDao.playlist(it).first()?.playlist }

                    val name = localPlaylist?.name
                        ?: origin?.name
                        ?: context.getString(R.string.stats_unknown_playlist)
                    val thumbnail = origin?.thumbnailUrl
                    val isAvailable = if (localId != null) localPlaylist != null else true

                    TopPlaylist(
                        key = stat.playlistKey,
                        name = name,
                        playTimeMs = stat.playTimeMs,
                        playCount = stat.playCount,
                        thumbnailUrl = thumbnail,
                        isAvailable = isAvailable,
                        localId = localId,
                        browseId = browseId,
                        isEstimated = false,
                    )
                } ?: run {
                    val songPlayTimes = databaseDao.songPlayTimesInRange(
                        fromTimeStamp = from,
                        toTimeStamp = toExclusive,
                        excludeVideos = hideVideos,
                    ).first().associate { it.songId to it.totalPlayTime }

                    if (songPlayTimes.isEmpty()) return@run null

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
                    PlaylistEstimationCalculator.calculate(allCandidates, songPlayTimes, limit = 1,
                        accountContext = playlistMembershipRepository.currentAccountContext()).firstOrNull()
                }

                val slides = RecapSlides.build(
                    period = period,
                    input = RecapSlideInput(
                        topSongCount = topSongs.size,
                        hasAlbum = baseState.topAlbum != null,
                        topAlbumCount = loaded.albums.size,
                        hasArtist = baseState.topArtists.firstOrNull() != null,
                        topArtistCount = loaded.artists.size,
                        uniqueSongCount = loaded.uniqueSongs,
                        uniqueAlbumCount = loaded.uniqueAlbums,
                        uniqueArtistCount = loaded.uniqueArtists,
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
                loadedMembershipRevision = membershipRevision.value
                Timber.tag("WrappedManager").d("Prepared ${period.key}: ${slides.size} slides")
            }
        }
    }

    private suspend fun loadComparison(
        period: RecapPeriod,
        currentMinutes: Long,
        hideVideos: Boolean,
    ): RecapComparison? {
        val previous = period.previous ?: return null
        val previousTotal = databaseDao
            .getTotalPlayTimeInRangeFiltered(
                previous.fromMillis,
                previous.toExclusiveMillis,
                hideVideos,
            )
            .first() ?: 0L
        val previousSongs = databaseDao
            .getUniqueSongCountInRangeFiltered(
                previous.fromMillis,
                previous.toExclusiveMillis,
                hideVideos,
            )
            .first()
        val previousMinutes = previousTotal / 1000 / 60
        val meetsThreshold =
            previousMinutes >= previous.minMinutes && previousSongs >= previous.minSongs

        return buildRecapComparison(
            currentMinutes = currentMinutes,
            previousMinutes = previousMinutes,
            previousClosed = previous.isClosed,
            previousMeetsThreshold = meetsThreshold,
        )
    }

    private fun buildSurpriseFact(
        loaded: LoadedMetrics,
        topSongs: List<SongWithStats>,
    ): SurpriseFact? {
        val bestDay = loaded.daily.maxByOrNull { it.playTime }
        if (bestDay != null && bestDay.playTime > 0) {
            val label = runCatching {
                val date = java.time.LocalDate.parse(bestDay.day)
                DateTimeFormatter.ofPattern("d MMM", java.util.Locale.getDefault()).format(date)
            }.getOrDefault(bestDay.day)
            return SurpriseFact.MostMusicalDay(label, bestDay.playTime / 1000 / 60)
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
                if (!regenerateCover || existing == null) databaseDao.replacePlaylistSongs(id, songIds)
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
        val songs: List<SongWithStats>,
        val artists: List<com.music.vivi.db.entities.Artist>,
        val albums: List<com.music.vivi.db.entities.Album>,
        val uniqueSongs: Int,
        val uniqueArtists: Int,
        val uniqueAlbums: Int,
        val totalPlayTimeMs: Long,
        val daily: List<com.music.vivi.db.entities.PlayTimeByDay>,
        val hourly: List<com.music.vivi.db.entities.PlayTimeByHour>,
    )
}

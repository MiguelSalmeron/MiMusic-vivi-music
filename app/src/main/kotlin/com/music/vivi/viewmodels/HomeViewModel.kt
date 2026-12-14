/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.viewmodels

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.innertube.YouTube
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.Artist
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.BrowseEndpoint
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.WatchEndpoint
import com.music.innertube.models.YTItem
import com.music.innertube.models.filterExplicit
import com.music.innertube.models.filterVideoSongs
import com.music.innertube.models.filterYoutubeShorts
import com.music.innertube.pages.ExplorePage
import com.music.innertube.pages.HomePage
import com.music.innertube.utils.completed
import com.music.vivi.constants.HideExplicitKey
import com.music.vivi.constants.HideVideoSongsKey
import com.music.vivi.constants.HideYoutubeShortsKey
import com.music.vivi.constants.InnerTubeCookieKey
import com.music.vivi.constants.QuickPicks
import com.music.vivi.constants.QuickPicksKey
import com.music.vivi.constants.ShowWrappedCardKey
import com.music.vivi.db.MusicDatabase
import com.music.vivi.db.entities.Album
import com.music.vivi.db.entities.LocalItem
import com.music.vivi.db.entities.Song
import com.music.vivi.db.entities.SpeedDialItem
import com.music.vivi.extensions.filterVideoSongs
import com.music.vivi.extensions.toEnum
import com.music.vivi.models.SimilarRecommendation
import com.music.vivi.repositories.CURRENT_SNAPSHOT_VERSION
import com.music.vivi.repositories.HomePageSectionDto
import com.music.vivi.repositories.HomeSnapshotDto
import com.music.vivi.repositories.HomeSnapshotRepository
import com.music.vivi.repositories.toChip
import com.music.vivi.repositories.toChipDtos
import com.music.vivi.repositories.toDomain
import com.music.vivi.repositories.toDto
import com.music.vivi.repositories.toExplorePage
import com.music.vivi.repositories.toMoodAndGenreDtos
import com.music.vivi.repositories.toNewReleaseDtos
import com.music.vivi.repositories.toSection
import com.music.vivi.repositories.toSectionDtos
import com.music.vivi.repositories.toYTItem
import com.music.vivi.ui.screens.wrapped.RecapPeriods
import com.music.vivi.ui.screens.wrapped.SelectingRecapDataSource
import com.music.vivi.utils.SyncUtils
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
import com.music.vivi.utils.reportException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import timber.log.Timber
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import kotlin.random.Random

data class DailyDiscoverItem(
    val seed: Song,
    val recommendation: YTItem,
    val relatedEndpoint: BrowseEndpoint?
)

data class CommunityPlaylistItem(
    val playlist: PlaylistItem,
    val songs: List<SongItem>
)

data class WrappedCardState(
    val periodKey: String,
    val periodLabel: String,
    val isWrapped: Boolean,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext val context: Context,
    val database: MusicDatabase,
    val syncUtils: SyncUtils,
    val homeSnapshotRepository: HomeSnapshotRepository,
    private val recapSelector: SelectingRecapDataSource,
) : ViewModel() {
    val isRefreshing = MutableStateFlow(false)
    val isLoading = MutableStateFlow(false)
    val isLocalDataReady = MutableStateFlow(false)
    val isRandomizing = MutableStateFlow(false)

    private val quickPicksEnum = context.dataStore.data.map {
        it[QuickPicksKey].toEnum(QuickPicks.QUICK_PICKS)
    }.distinctUntilChanged()

    val quickPicks = MutableStateFlow<List<Song>?>(null)
    val dailyDiscover = MutableStateFlow<List<DailyDiscoverItem>?>(null)
    val forgottenFavorites = MutableStateFlow<List<Song>?>(null)
    val keepListening = MutableStateFlow<List<LocalItem>?>(null)
    val similarRecommendations = MutableStateFlow<List<SimilarRecommendation>?>(null)
    val accountPlaylists = MutableStateFlow<List<PlaylistItem>?>(null)
    val homePage = MutableStateFlow<HomePage?>(null)
    val explorePage = MutableStateFlow<ExplorePage?>(null)
    val communityPlaylists = MutableStateFlow<List<CommunityPlaylistItem>?>(null)
    val coversAndRemixes = MutableStateFlow<HomePage.Section?>(null)
    val selectedChip = MutableStateFlow<HomePage.Chip?>(null)
    private val previousHomePage = MutableStateFlow<HomePage?>(null)

    val allLocalItems = MutableStateFlow<List<LocalItem>>(emptyList())
    val allYtItems = MutableStateFlow<List<YTItem>>(emptyList())

    // Generation and concurrency controls
    private val loadGeneration = AtomicInteger(0)
    private var networkJob: Job? = null
    private var accountJob: Job? = null
    private var refreshJob: Job? = null
    private var paginationJob: Job? = null
    private var chipJob: Job? = null
    private val sessionMutex = Mutex()
    private var currentAccountContext: String = "guest"
    private val enrichmentSemaphore = Semaphore(2)
    private var generationSeed: Long = System.currentTimeMillis()

    val speedDialItems: StateFlow<List<YTItem>> =
        combine(
            database.speedDialDao.getAll(),
            keepListening,
            quickPicks
        ) { pinned, keepListening, quick ->
            val pinnedItems = pinned.map { it.toYTItem() }
            val filled = pinnedItems.toMutableList()
            val targetSize = 27

            if (filled.size < targetSize) {
                // Keep Listening (History/Heavy Rotation)
                keepListening?.let { k ->
                    val needed = targetSize - filled.size
                    val available = k.filter { item ->
                        filled.none { p -> p.id == item.id }
                    }.mapNotNull { item ->
                        when (item) {
                            is Song -> SongItem(
                                id = item.id,
                                title = item.title,
                                artists = item.artists.map { Artist(name = it.name, id = it.id) },
                                thumbnail = item.thumbnailUrl ?: "",
                                explicit = false
                            )
                            is Album -> AlbumItem(
                                browseId = item.id,
                                playlistId = item.album.playlistId ?: "",
                                title = item.title,
                                artists = item.artists.map { Artist(name = it.name, id = it.id) },
                                year = item.album.year,
                                thumbnail = item.thumbnailUrl ?: ""
                            )
                            is com.music.vivi.db.entities.Artist -> ArtistItem(
                                id = item.id,
                                title = item.title,
                                thumbnail = item.thumbnailUrl,
                                shuffleEndpoint = null,
                                radioEndpoint = null
                            )
                            else -> null
                        }
                    }
                    filled.addAll(available.take(needed))
                }
            }

            if (filled.size < targetSize) {
                // Quick Picks
                quick?.let { q ->
                    val needed = targetSize - filled.size
                    val available = q.filter { song ->
                        filled.none { p -> p.id == song.id }
                    }.map { song ->
                        SongItem(
                            id = song.id,
                            title = song.title,
                            artists = song.artists.map { Artist(name = it.name, id = it.id) },
                            thumbnail = song.thumbnailUrl ?: "",
                            explicit = false
                        )
                    }
                    filled.addAll(available.take(needed))
                }
            }

            filled.take(targetSize)
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val pinnedSpeedDialItems: StateFlow<List<SpeedDialItem>> =
        database.speedDialDao.getAll()
            .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    suspend fun getRandomItem(): YTItem? {
        try {
            isRandomizing.value = true
            kotlinx.coroutines.delay(1000)

            val userSongs = mutableListOf<YTItem>()
            val otherSources = mutableListOf<YTItem>()

            quickPicks.value?.let { songs ->
                userSongs.addAll(songs.map { song ->
                    SongItem(
                        id = song.id,
                        title = song.title,
                        artists = song.artists.map { Artist(name = it.name, id = it.id) },
                        thumbnail = song.thumbnailUrl ?: "",
                        explicit = false
                    )
                })
            }

            keepListening.value?.let { items ->
                items.forEach { item ->
                    when (item) {
                        is Song -> userSongs.add(SongItem(
                            id = item.id,
                            title = item.title,
                            artists = item.artists.map { Artist(name = it.name, id = it.id) },
                            thumbnail = item.thumbnailUrl ?: "",
                            explicit = false
                        ))
                        is Album -> otherSources.add(AlbumItem(
                            browseId = item.id,
                            playlistId = item.album.playlistId ?: "",
                            title = item.title,
                            artists = item.artists.map { Artist(name = it.name, id = it.id) },
                            year = item.album.year,
                            thumbnail = item.thumbnailUrl ?: ""
                        ))
                        is com.music.vivi.db.entities.Artist -> otherSources.add(ArtistItem(
                            id = item.id,
                            title = item.title,
                            thumbnail = item.thumbnailUrl,
                            shuffleEndpoint = null,
                            radioEndpoint = null
                        ))
                        else -> {}
                    }
                }
            }

            otherSources.addAll(allYtItems.value)

            val item = if (userSongs.isNotEmpty() && (otherSources.isEmpty() || Random.nextFloat() < 0.8f)) {
                userSongs.distinctBy { it.id }.shuffled().firstOrNull()
            } else {
                otherSources.distinctBy { it.id }.shuffled().firstOrNull()
            } ?: userSongs.firstOrNull() ?: otherSources.firstOrNull()

            return item
        } finally {
            isRandomizing.value = false
        }
    }

    val accountName = MutableStateFlow("Guest")
    val accountImageUrl = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val wrappedCard: StateFlow<WrappedCardState?> =
        combine(
            context.dataStore.data
                .map { (it[ShowWrappedCardKey] ?: false) to (it[HideVideoSongsKey] ?: false) }
                .distinctUntilChanged(),
            database.recapRecords(),
            database.firstEvent(),
        ) { (showCard, hideVideos), records, firstEvent ->
            if (!showCard) return@combine null
            RecapPeriods.latestClosedUnopened(
                records = records,
                now = LocalDateTime.now(),
                locale = Locale.getDefault(),
                firstEvent = firstEvent,
            )?.let { it to hideVideos }
        }.distinctUntilChangedBy { candidate -> candidate?.let { (period, hideVideos) -> period.key to hideVideos } }
            .flatMapLatest { candidate ->
                if (candidate == null) return@flatMapLatest flowOf(null)
                val (period, hideVideos) = candidate
                flow<WrappedCardState?> {
                    emit(null)
                    // Bounded by the selector (5 s cloud timeout, then Room), and never blocks Home:
                    // the card simply appears once the answer arrives.
                    val stats = try {
                        recapSelector.select(period, hideVideos, detailed = false, useCache = true).summary
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.tag("HomeViewModel").w(e, "Wrapped card eligibility failed")
                        null
                    }
                    emit(
                        stats?.takeIf { period.isEligible(it.totalPlayTimeMs / 60_000L, it.uniqueSongs) }?.let {
                            WrappedCardState(period.key, period.label(context), period.isWrapped)
                        },
                    )
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), null)

    fun togglePin(item: YTItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val speedDialItem = SpeedDialItem.fromYTItem(item)
            val isPinned = database.speedDialDao.isPinned(speedDialItem.id).first()
            if (isPinned) {
                database.speedDialDao.delete(speedDialItem.id)
            } else {
                database.speedDialDao.insert(speedDialItem)
            }
        }
    }

    private fun clearRemoteContent() {
        homePage.value = null
        previousHomePage.value = null
        explorePage.value = null
        coversAndRemixes.value = null
        communityPlaylists.value = null
        similarRecommendations.value = null
        dailyDiscover.value = null
        accountPlaylists.value = null
        selectedChip.value = null
        _isLoadingMore.value = false
        accountName.value = "Guest"
        accountImageUrl.value = null
        updateAllYtItems()
    }

    private fun applySnapshot(snapshot: HomeSnapshotDto) {
        homePage.value = HomePage(
            chips = snapshot.homePageChips.map { it.toChip() }.ifEmpty { null },
            sections = snapshot.homePageSections.map { it.toSection() },
        )
        explorePage.value = toExplorePage(
            newReleases = snapshot.exploreNewReleaseAlbums,
            moodAndGenres = snapshot.exploreMoodAndGenres,
        )
        coversAndRemixes.value = snapshot.coversAndRemixes?.toSection()
        communityPlaylists.value = snapshot.communityPlaylists.mapNotNull { it.toDomain() }
        similarRecommendations.value = snapshot.similarRecommendations.map { it.toDomain() }
        accountPlaylists.value = if (snapshot.accountContext != "guest") {
            snapshot.accountPlaylists.mapNotNull { it.toYTItem() as? PlaylistItem }
        } else null
        updateAllYtItems()
    }

    private suspend fun persistCurrentSnapshot(generation: Int) {
        if (generation != loadGeneration.get()) return
        val contextKey = currentAccountContext
        val currentHp = homePage.value
        val currentExp = explorePage.value
        val currentCar = coversAndRemixes.value
        val currentCp = communityPlaylists.value
        val currentSr = similarRecommendations.value
        val currentAp = accountPlaylists.value

        // Only persist if there is meaningful content
        val hasContent = currentHp?.sections?.isNotEmpty() == true ||
                currentExp?.newReleaseAlbums?.isNotEmpty() == true ||
                currentCp?.isNotEmpty() == true ||
                currentSr?.isNotEmpty() == true

        if (!hasContent) return

        val hideExplicit = context.dataStore.get(HideExplicitKey, false)
        val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
        val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)

        val snapshot = HomeSnapshotDto(
            version = CURRENT_SNAPSHOT_VERSION,
            accountContext = contextKey,
            language = Locale.getDefault().toLanguageTag(),
            hideExplicit = hideExplicit,
            hideVideoSongs = hideVideoSongs,
            hideYoutubeShorts = hideYoutubeShorts,
            timestamp = System.currentTimeMillis(),
            homePageSections = currentHp?.toSectionDtos().orEmpty(),
            homePageChips = currentHp?.toChipDtos().orEmpty(),
            exploreNewReleaseAlbums = currentExp?.toNewReleaseDtos().orEmpty(),
            exploreMoodAndGenres = currentExp?.toMoodAndGenreDtos().orEmpty(),
            coversAndRemixes = currentCar?.let {
                HomePageSectionDto(
                    title = it.title,
                    label = it.label,
                    thumbnail = it.thumbnail,
                    items = it.items.map { item -> item.toDto() }
                )
            },
            communityPlaylists = currentCp?.map { it.toDto() }.orEmpty(),
            similarRecommendations = currentSr?.map { it.toDto() }.orEmpty(),
            accountPlaylists = if (contextKey != "guest") currentAp?.map { it.toDto() }.orEmpty() else emptyList(),
        )

        sessionMutex.withLock {
            val savedContext = homeSnapshotRepository.getContextKey(context.dataStore.data.first()[InnerTubeCookieKey])
            if (generation == loadGeneration.get() && contextKey == currentAccountContext && contextKey == savedContext) {
                homeSnapshotRepository.saveSnapshot(snapshot)
            }
        }
    }

    private suspend fun getDailyDiscover(generation: Int) {
        if (generation != loadGeneration.get()) return
        val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
        val likedSongs = database.likedSongsByCreateDateAsc().first()
        if (likedSongs.isEmpty()) return

        val seeds = likedSongs.shuffled(Random(generationSeed)).distinctBy { it.id }.take(5)
        val items = java.util.Collections.synchronizedList(mutableListOf<DailyDiscoverItem>())

        coroutineScope {
            seeds.map { seed ->
                launch(Dispatchers.IO) {
                    if (generation != loadGeneration.get()) return@launch
                    val endpoint = YouTube.next(WatchEndpoint(videoId = seed.id)).getOrNull()?.relatedEndpoint
                    if (endpoint != null) {
                        YouTube.related(endpoint).onSuccess { page ->
                            if (generation != loadGeneration.get()) return@onSuccess
                            val recommendations = page.songs
                                .filter { item ->
                                    if (hideVideoSongs && item.isVideoSong) return@filter false
                                    if (item.explicit) return@filter false
                                    true
                                }
                                .shuffled(Random(generationSeed))

                            val recommendation = recommendations.firstOrNull { rec ->
                                rec.id != seed.id
                            }

                            if (recommendation != null) {
                                items.add(
                                    DailyDiscoverItem(
                                        seed = seed,
                                        recommendation = recommendation,
                                        relatedEndpoint = endpoint
                                    )
                                )
                            }
                        }
                    }
                }
            }.forEach { it.join() }
        }

        if (generation == loadGeneration.get() && items.isNotEmpty()) {
            dailyDiscover.value = items.toList().distinctBy { it.recommendation.id }.shuffled(Random(generationSeed))
        }
    }

    /**
     * Local Quick Picks: pure Room DB queries, 0 network calls.
     */
    private suspend fun loadLocalQuickPicks(hideVideoSongs: Boolean): List<Song> {
        return when (quickPicksEnum.first()) {
            QuickPicks.QUICK_PICKS -> {
                val relatedSongs = database.quickPicks().first().filterVideoSongs(hideVideoSongs)
                val forgotten = database.forgottenFavorites().first().filterVideoSongs(hideVideoSongs).take(8)
                val combined = (relatedSongs + forgotten)
                    .distinctBy { it.id }
                    .shuffled(Random(generationSeed))
                    .take(20)
                combined.ifEmpty { relatedSongs.shuffled(Random(generationSeed)).take(20) }
            }
            QuickPicks.LAST_LISTEN -> {
                val song = database.events().first().firstOrNull()?.song
                if (song != null && database.hasRelatedSongs(song.id)) {
                    database.getRelatedSongs(song.id).first()
                        .filterVideoSongs(hideVideoSongs)
                        .shuffled(Random(generationSeed))
                        .take(20)
                } else emptyList()
            }
        }
    }

    /**
     * Remote enrichment for Quick Picks, runs in background network phase.
     */
    private suspend fun enrichQuickPicks(generation: Int) {
        if (generation != loadGeneration.get()) return
        val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
        if (quickPicksEnum.first() != QuickPicks.QUICK_PICKS) return

        val recentSong = database.events().first().firstOrNull()?.song ?: return
        val endpoint = YouTube.next(WatchEndpoint(videoId = recentSong.id)).getOrNull()?.relatedEndpoint ?: return
        YouTube.related(endpoint).onSuccess { page ->
            if (generation != loadGeneration.get()) return@onSuccess
            val ytSimilarSongs = mutableListOf<Song>()
            page.songs.take(10).forEach { ytSong ->
                database.song(ytSong.id).first()?.let { localSong ->
                    if (!hideVideoSongs || !localSong.song.isVideo) {
                        ytSimilarSongs.add(localSong)
                    }
                }
            }
            if (ytSimilarSongs.isNotEmpty()) {
                val current = quickPicks.value.orEmpty()
                val merged = (current + ytSimilarSongs).distinctBy { it.id }.take(20)
                quickPicks.value = merged
            }
        }
    }

    private suspend fun getCommunityPlaylists(generation: Int) {
        if (generation != loadGeneration.get()) return
        val fromTimeStamp = System.currentTimeMillis() - 86400000L * 7 * 4
        val artistSeeds = database.mostPlayedArtists(fromTimeStamp, limit = 10).first()
            .filter { it.artist.isYouTubeArtist }
            .shuffled(Random(generationSeed)).take(3)
        val songSeeds = database.mostPlayedSongs(fromTimeStamp, limit = 5).first()
            .shuffled(Random(generationSeed)).take(2)

        val candidatePlaylists = java.util.Collections.synchronizedList(mutableListOf<PlaylistItem>())

        coroutineScope {
            artistSeeds.map { seed ->
                launch(Dispatchers.IO) {
                    if (generation != loadGeneration.get()) return@launch
                    YouTube.artist(seed.id).onSuccess { page ->
                        if (generation != loadGeneration.get()) return@onSuccess
                        page.sections.forEach { section ->
                            section.items.filterIsInstance<PlaylistItem>().forEach { playlist ->
                                if (playlist.author?.name != "YouTube Music" &&
                                    playlist.author?.name != "YouTube" &&
                                    playlist.author?.name != "Playlist" &&
                                    playlist.author?.name != seed.artist.name &&
                                    !playlist.id.startsWith("RD") &&
                                    !playlist.id.startsWith("OLAK")
                                ) {
                                    candidatePlaylists.add(playlist)
                                }
                            }
                        }
                    }
                }
            }

            songSeeds.map { seed ->
                launch(Dispatchers.IO) {
                    if (generation != loadGeneration.get()) return@launch
                    val endpoint = YouTube.next(WatchEndpoint(videoId = seed.id)).getOrNull()?.relatedEndpoint
                    if (endpoint != null) {
                        YouTube.related(endpoint).onSuccess { page ->
                            if (generation != loadGeneration.get()) return@onSuccess
                            page.playlists.forEach { playlist ->
                                if (playlist.author?.name != "YouTube Music" &&
                                    playlist.author?.name != "YouTube" &&
                                    playlist.author?.name != "Playlist" &&
                                    !playlist.id.startsWith("RD") &&
                                    !playlist.id.startsWith("OLAK")
                                ) {
                                    candidatePlaylists.add(playlist)
                                }
                            }
                        }
                    }
                }
            }
        }

        val uniqueCandidates = candidatePlaylists.distinctBy { it.id }.shuffled(Random(generationSeed)).take(5)
        val playlists = java.util.Collections.synchronizedList(mutableListOf<CommunityPlaylistItem>())

        coroutineScope {
            uniqueCandidates.map { playlist ->
                launch(Dispatchers.IO) {
                    if (generation != loadGeneration.get()) return@launch
                    YouTube.playlist(playlist.id).onSuccess { page ->
                        if (generation != loadGeneration.get()) return@onSuccess
                        val songs = page.songs.take(10)
                        if (songs.isNotEmpty()) {
                            val songCountText = page.playlist.songCountText ?: playlist.songCountText
                            val updatedPlaylist = playlist.copy(songCountText = songCountText)
                            playlists.add(CommunityPlaylistItem(updatedPlaylist, songs))
                        }
                    }
                }
            }.forEach { it.join() }
        }

        if (generation == loadGeneration.get() && playlists.isNotEmpty()) {
            communityPlaylists.value = playlists.shuffled(Random(generationSeed))
        }
    }

    /**
     * Phase 1: Reads all local DB data and immediately drops the loading indicator.
     * Guarantees the UI shows real content before any network call is made.
     */
    private suspend fun loadLocalDataPhase() = coroutineScope {
        val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)

        val quickPicksDeferred = async(Dispatchers.IO) {
            loadLocalQuickPicks(hideVideoSongs)
        }

        val forgottenFavoritesDeferred = async(Dispatchers.IO) {
            database.forgottenFavorites().first()
                .filterVideoSongs(hideVideoSongs).shuffled(Random(generationSeed)).take(20)
        }

        val fromTimeStamp = System.currentTimeMillis() - 86400000L * 7 * 2
        val keepListeningSongsDeferred = async(Dispatchers.IO) {
            database.mostPlayedSongs(fromTimeStamp, limit = 15, offset = 5).first()
                .filterVideoSongs(hideVideoSongs).shuffled(Random(generationSeed)).take(10)
        }
        val keepListeningAlbumsDeferred = async(Dispatchers.IO) {
            database.mostPlayedAlbums(fromTimeStamp, limit = 8, offset = 2).first()
                .filter { it.album.thumbnailUrl != null }.shuffled(Random(generationSeed)).take(5)
        }
        val keepListeningArtistsDeferred = async(Dispatchers.IO) {
            database.mostPlayedArtists(fromTimeStamp).first()
                .filter { it.artist.isYouTubeArtist && it.artist.thumbnailUrl != null }.shuffled(Random(generationSeed)).take(5)
        }

        val qp = quickPicksDeferred.await()
        val forgotten = forgottenFavoritesDeferred.await()
        val klSongs = keepListeningSongsDeferred.await()
        val klAlbums = keepListeningAlbumsDeferred.await()
        val klArtists = keepListeningArtistsDeferred.await()

        quickPicks.value = qp
        forgottenFavorites.value = forgotten
        keepListening.value = (klSongs + klAlbums + klArtists).shuffled(Random(generationSeed))

        allLocalItems.value = (quickPicks.value.orEmpty() + forgottenFavorites.value.orEmpty() + keepListening.value.orEmpty())
            .filter { it is Song || it is Album }
    }

    /**
     * Fetches all recommendation sources concurrently under enrichment concurrency limits.
     */
    private suspend fun loadSimilarRecommendations(generation: Int) {
        if (generation != loadGeneration.get()) return
        val hideExplicit = context.dataStore.get(HideExplicitKey, false)
        val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
        val fromTimeStamp = System.currentTimeMillis() - 86400000L * 7 * 2

        coroutineScope {
            val artistDeferreds = database.mostPlayedArtists(fromTimeStamp, limit = 15).first()
                .filter { it.artist.isYouTubeArtist }
                .shuffled(Random(generationSeed)).take(4)
                .map { artist ->
                    async(Dispatchers.IO) {
                        if (generation != loadGeneration.get()) return@async null
                        val items = mutableListOf<YTItem>()
                        YouTube.artist(artist.id).onSuccess { page ->
                            page.sections.takeLast(3).forEach { section -> items += section.items }
                        }
                        SimilarRecommendation(
                            title = artist,
                            items = items
                                .distinctBy { item -> item.id }
                                .filterExplicit(hideExplicit)
                                .filterVideoSongs(hideVideoSongs)
                                .shuffled(Random(generationSeed))
                                .take(12)
                                .ifEmpty { return@async null }
                        )
                    }
                }

            val songDeferreds = database.mostPlayedSongs(fromTimeStamp, limit = 15).first()
                .filter { it.album != null }
                .shuffled(Random(generationSeed)).take(3)
                .map { song ->
                    async(Dispatchers.IO) {
                        if (generation != loadGeneration.get()) return@async null
                        val endpoint = YouTube.next(WatchEndpoint(videoId = song.id)).getOrNull()?.relatedEndpoint
                            ?: return@async null
                        val page = YouTube.related(endpoint).getOrNull() ?: return@async null
                        SimilarRecommendation(
                            title = song,
                            items = (page.songs.shuffled(Random(generationSeed)).take(10) +
                                    page.albums.shuffled(Random(generationSeed)).take(5) +
                                    page.artists.shuffled(Random(generationSeed)).take(3) +
                                    page.playlists.shuffled(Random(generationSeed)).take(3))
                                .distinctBy { it.id }
                                .filterExplicit(hideExplicit)
                                .filterVideoSongs(hideVideoSongs)
                                .shuffled(Random(generationSeed))
                                .ifEmpty { return@async null }
                        )
                    }
                }

            val albumDeferreds = database.mostPlayedAlbums(fromTimeStamp, limit = 10).first()
                .filter { it.album.thumbnailUrl != null }
                .shuffled(Random(generationSeed)).take(2)
                .map { album ->
                    async(Dispatchers.IO) {
                        if (generation != loadGeneration.get()) return@async null
                        val items = mutableListOf<YTItem>()
                        YouTube.album(album.id).onSuccess { page ->
                            page.otherVersions.let { items += it }
                        }
                        album.artists.firstOrNull()?.id?.let { artistId ->
                            YouTube.artist(artistId).onSuccess { page ->
                                page.sections.lastOrNull()?.items?.let { items += it }
                            }
                        }
                        SimilarRecommendation(
                            title = album,
                            items = items
                                .distinctBy { it.id }
                                .filterExplicit(hideExplicit)
                                .filterVideoSongs(hideVideoSongs)
                                .shuffled(Random(generationSeed))
                                .take(10)
                                .ifEmpty { return@async null }
                        )
                    }
                }

            val results = (artistDeferreds + songDeferreds + albumDeferreds).awaitAll()
            if (generation == loadGeneration.get()) {
                val nonNullResults = results.filterNotNull()
                if (nonNullResults.isNotEmpty()) {
                    similarRecommendations.value = nonNullResults.shuffled(Random(generationSeed))
                }
            }
        }
    }

    /**
     * Phase 2: Fires network sections per section with timeouts and cancellation tracking.
     * Core visible sections are prioritized, while enrichment runs under a concurrency semaphore.
     */
    private suspend fun loadNetworkDataPhase(generation: Int) = coroutineScope {
        if (generation != loadGeneration.get()) return@coroutineScope
        val hideExplicit = context.dataStore.get(HideExplicitKey, false)
        val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
        val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)

        val homeJob = launch(Dispatchers.IO) {
            try {
                withTimeoutOrNull(10_000) {
                    YouTube.home().onSuccess { page ->
                        if (generation != loadGeneration.get()) return@onSuccess
                        val filtered = page.copy(
                            sections = page.sections.mapNotNull { section ->
                                val filteredItems = section.items
                                    .filterExplicit(hideExplicit)
                                    .filterVideoSongs(hideVideoSongs)
                                    .filterYoutubeShorts(hideYoutubeShorts)
                                if (filteredItems.isEmpty()) null else section.copy(items = filteredItems)
                            }
                        )
                        homePage.value = filtered
                    }.onFailure { reportException(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
            }
        }

        val exploreJob = launch(Dispatchers.IO) {
            try {
                withTimeoutOrNull(10_000) {
                    YouTube.explore().onSuccess { page ->
                        if (generation != loadGeneration.get()) return@onSuccess
                        explorePage.value = page.copy(
                            newReleaseAlbums = page.newReleaseAlbums.filterExplicit(hideExplicit)
                        )
                    }.onFailure { reportException(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
            }
        }

        val accountPlaylistsJob = if (YouTube.cookie != null) {
            launch(Dispatchers.IO) {
                try {
                    withTimeoutOrNull(10_000) {
                        loadAccountPlaylists(generation)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                }
            }
        } else null

        val enrichmentJobs = listOf(
            launch(Dispatchers.IO) {
                enrichmentSemaphore.withPermit {
                    try {
                        withTimeoutOrNull(10_000) {
                            enrichQuickPicks(generation)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportException(e)
                    }
                }
            },
            launch(Dispatchers.IO) {
                enrichmentSemaphore.withPermit {
                    try {
                        withTimeoutOrNull(10_000) {
                            getDailyDiscover(generation)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportException(e)
                    }
                }
            },
            launch(Dispatchers.IO) {
                enrichmentSemaphore.withPermit {
                    try {
                        withTimeoutOrNull(12_000) {
                            loadSimilarRecommendations(generation)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportException(e)
                    }
                }
            },
            launch(Dispatchers.IO) {
                enrichmentSemaphore.withPermit {
                    try {
                        withTimeoutOrNull(12_000) {
                            getCommunityPlaylists(generation)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportException(e)
                    }
                }
            }
        )

        // Wait for primary sections
        homeJob.join()
        exploreJob.join()
        accountPlaylistsJob?.join()

        updateAllYtItems()
        persistCurrentSnapshot(generation)

        // Wait for enrichment sections
        enrichmentJobs.joinAll()
        updateAllYtItems()
        persistCurrentSnapshot(generation)
    }

    private fun updateAllYtItems() {
        allYtItems.value = similarRecommendations.value?.flatMap { it.items }.orEmpty() +
                homePage.value?.sections?.flatMap { it.items }.orEmpty()
    }

    private suspend fun load(forceNetwork: Boolean = false): Job? {
        val generation = loadGeneration.incrementAndGet()
        paginationJob?.cancel()
        chipJob?.cancel()
        _isLoadingMore.value = false
        val contextKey = currentAccountContext
        generationSeed = System.currentTimeMillis()

        val hideExplicit = context.dataStore.get(HideExplicitKey, false)
        val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
        val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)

        // 1. Snapshot restoration
        val cachedSnapshot = homeSnapshotRepository.loadSnapshot(
            contextKey = contextKey,
            hideExplicit = hideExplicit,
            hideVideoSongs = hideVideoSongs,
            hideYoutubeShorts = hideYoutubeShorts,
        )

        if (generation != loadGeneration.get() || contextKey != currentAccountContext) return null
        if (cachedSnapshot != null) {
            applySnapshot(cachedSnapshot)
            isLocalDataReady.value = true
            isLoading.value = false
        } else if (!isLocalDataReady.value) {
            isLoading.value = true
        }

        // 2. Local DB Phase
        loadLocalDataPhase()
        if (generation != loadGeneration.get() || contextKey != currentAccountContext) return null
        isLocalDataReady.value = true
        isLoading.value = false

        // 3. Network Phase (if forced or snapshot absent or stale)
        val shouldFetchNetwork = forceNetwork || cachedSnapshot == null || !cachedSnapshot.isFresh()
        if (shouldFetchNetwork) {
            networkJob?.cancel()
            networkJob = viewModelScope.launch(Dispatchers.IO) {
                loadNetworkDataPhase(generation)
            }
            return networkJob
        }
        return null
    }

    private val _isLoadingMore = MutableStateFlow(false)
    private suspend fun loadFallbackCoversAndRemixes(generation: Int = loadGeneration.get()) {
        YouTube.searchSummary("music covers and remixes").onSuccess { result ->
            if (generation != loadGeneration.get()) return@onSuccess
            val songs = result.summaries.find { it.title == "Songs" }?.items?.filterIsInstance<SongItem>().orEmpty()
            val videos = result.summaries.find { it.title == "Videos" }?.items?.filterIsInstance<SongItem>().orEmpty()

            val combined = (songs + videos)
                .filter { !it.musicVideoType.toString().contains("PODCAST", ignoreCase = true) }
                .filter { (it.duration ?: 0) < 600 }
                .distinctBy { it.id }
                .shuffled(Random(generationSeed))

            if (combined.isNotEmpty()) {
                coversAndRemixes.value = HomePage.Section(
                    title = "Covers and remixes",
                    label = null,
                    thumbnail = null,
                    endpoint = null,
                    items = combined.take(20)
                )
            }
        }.onFailure { reportException(it) }
    }

    fun loadMoreYouTubeItems(continuation: String?) {
        if (continuation == null || _isLoadingMore.value) return
        val generation = loadGeneration.get()
        val owner = currentAccountContext
        _isLoadingMore.value = true
        paginationJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val hideExplicit = context.dataStore.get(HideExplicitKey, false)
                val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
                val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)
                val nextSections = YouTube.home(continuation).getOrNull() ?: return@launch
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                sessionMutex.withLock {
                    if (generation != loadGeneration.get() || owner != currentAccountContext) return@withLock
                    val cnrSection = nextSections.sections.find { it.title.contains("cover", true) && it.title.contains("remix", true) }
                    if (cnrSection != null && coversAndRemixes.value == null) {
                        val filtered = cnrSection.items.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs).filterYoutubeShorts(hideYoutubeShorts)
                        if (filtered.isNotEmpty()) coversAndRemixes.value = cnrSection.copy(items = filtered)
                    }
                    homePage.value = nextSections.copy(
                        chips = homePage.value?.chips,
                        sections = (homePage.value?.sections.orEmpty() + nextSections.sections).mapNotNull { section ->
                            if (section == cnrSection) return@mapNotNull null
                            val items = section.items.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs).filterYoutubeShorts(hideYoutubeShorts)
                            if (items.isEmpty()) null else section.copy(items = items)
                        },
                    )
                    updateAllYtItems()
                }
            } finally {
                if (generation == loadGeneration.get()) _isLoadingMore.value = false
            }
        }
    }

    fun toggleChip(chip: HomePage.Chip?) {
        chipJob?.cancel()
        if (chip == null || chip == selectedChip.value && previousHomePage.value != null) {
            homePage.value = previousHomePage.value
            previousHomePage.value = null
            selectedChip.value = null
            updateAllYtItems()
            return
        }
        if (selectedChip.value == null) previousHomePage.value = homePage.value
        val generation = loadGeneration.get()
        val owner = currentAccountContext
        chipJob = viewModelScope.launch(Dispatchers.IO) {
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
            val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)
            val nextSections = YouTube.home(params = chip.endpoint?.params).getOrNull() ?: return@launch
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            sessionMutex.withLock {
                if (generation != loadGeneration.get() || owner != currentAccountContext) return@withLock
                homePage.value = nextSections.copy(
                    chips = homePage.value?.chips,
                    sections = nextSections.sections.map { section ->
                        section.copy(items = section.items.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs).filterYoutubeShorts(hideYoutubeShorts))
                    },
                )
                selectedChip.value = chip
                updateAllYtItems()
            }
        }
    }

    private suspend fun loadAccountPlaylists(generation: Int = loadGeneration.get()) {
        if (generation != loadGeneration.get()) return
        val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)
        YouTube.library("FEmusic_liked_playlists").completed().onSuccess {
            if (generation != loadGeneration.get()) return@onSuccess
            accountPlaylists.value = it.items.filterIsInstance<PlaylistItem>()
                .filterNot { item -> item.id == "SE" }
                .filterYoutubeShorts(hideYoutubeShorts)
        }.onFailure {
            reportException(it)
        }
    }

    fun refresh() {
        if (isRefreshing.value) return
        isRefreshing.value = true
        refreshJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                load(forceNetwork = true)?.join()
            } finally {
                isRefreshing.value = false
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            syncUtils.tryAutoSync()
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            var firstContext = true
            context.dataStore.data
                .map { it[InnerTubeCookieKey] }
                .distinctUntilChanged()
                .collectLatest { cookie ->
                    val newContext = homeSnapshotRepository.getContextKey(cookie)
                    val isInitial = firstContext
                    firstContext = false
                    sessionMutex.withLock {
                        val oldContext = currentAccountContext
                        networkJob?.cancel()
                        accountJob?.cancel()
                        refreshJob?.cancel()
                        paginationJob?.cancel()
                        chipJob?.cancel()
                        loadGeneration.incrementAndGet()
                        currentAccountContext = newContext
                        clearRemoteContent()
                        YouTube.cookie = cookie
                        if (oldContext != "guest" && oldContext != newContext) {
                            homeSnapshotRepository.deleteSnapshot(oldContext)
                        }
                    }
                    load(forceNetwork = !isInitial)
                    if (!cookie.isNullOrBlank()) {
                        accountJob = viewModelScope.launch(Dispatchers.IO) {
                            withTimeoutOrNull(8_000) {
                                YouTube.accountInfo().onSuccess { info ->
                                    if (newContext == currentAccountContext) {
                                        accountName.value = info.name
                                        accountImageUrl.value = info.thumbnailUrl
                                    }
                                }.onFailure { if (it !is CancellationException) reportException(it) }
                            }
                        }
                    }
                }
        }

        // Run sync in separate coroutine with cooldown to avoid blocking UI
        viewModelScope.launch(Dispatchers.IO) {
            syncUtils.tryAutoSync()
        }

        // Listen for HideYoutubeShorts preference changes and reload account playlists
        viewModelScope.launch(Dispatchers.IO) {
            context.dataStore.data
                .map { it[HideYoutubeShortsKey] ?: false }
                .distinctUntilChanged()
                .collect {
                    if (YouTube.cookie != null && accountPlaylists.value != null) {
                        loadAccountPlaylists()
                    }
                }
        }
    }
}

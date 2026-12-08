/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.repositories

import android.content.Context
import com.music.innertube.models.Album
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.Artist
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.BrowseEndpoint
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.YTItem
import com.music.innertube.pages.ExplorePage
import com.music.innertube.pages.HomePage
import com.music.innertube.pages.MoodAndGenres
import com.music.vivi.db.entities.Album as DbAlbum
import com.music.vivi.db.entities.AlbumEntity
import com.music.vivi.db.entities.Artist as DbArtist
import com.music.vivi.db.entities.ArtistEntity
import com.music.vivi.db.entities.LocalItem
import com.music.vivi.db.entities.Song as DbSong
import com.music.vivi.db.entities.SongEntity
import com.music.vivi.models.SimilarRecommendation
import com.music.vivi.viewmodels.CommunityPlaylistItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class HomeItemDto(
    val itemType: String, // "song", "album", "artist", "playlist"
    val id: String,
    val title: String,
    val thumbnail: String? = null,
    val explicit: Boolean = false,
    val artists: List<ArtistDto> = emptyList(),
    val albumId: String? = null,
    val albumTitle: String? = null,
    val duration: Int? = null,
    val musicVideoType: String? = null,
    val playlistId: String? = null,
    val year: Int? = null,
    val songCountText: String? = null,
    val channelId: String? = null,
) {
    val isVideoSong: Boolean
        get() = musicVideoType != null && musicVideoType != "MUSIC_VIDEO_TYPE_ATV"
}

@Serializable
data class ArtistDto(
    val name: String,
    val id: String? = null,
)

@Serializable
data class HomePageChipDto(
    val title: String,
    val browseId: String? = null,
    val params: String? = null,
)

@Serializable
data class HomePageSectionDto(
    val title: String,
    val label: String? = null,
    val thumbnail: String? = null,
    val browseId: String? = null,
    val params: String? = null,
    val items: List<HomeItemDto> = emptyList(),
)

@Serializable
data class MoodAndGenreDto(
    val title: String,
    val stripeColor: Long,
    val browseId: String,
    val params: String? = null,
)

@Serializable
data class CommunityPlaylistItemDto(
    val playlist: HomeItemDto,
    val songs: List<HomeItemDto>,
)

@Serializable
data class SimilarRecommendationDto(
    val titleId: String,
    val titleType: String, // "song", "album", "artist"
    val titleName: String,
    val titleThumbnailUrl: String? = null,
    val titleAlbumId: String? = null,
    val items: List<HomeItemDto> = emptyList(),
)

@Serializable
data class HomeSnapshotDto(
    val version: Int = CURRENT_SNAPSHOT_VERSION,
    val accountContext: String,
    val language: String,
    val hideExplicit: Boolean,
    val hideVideoSongs: Boolean,
    val hideYoutubeShorts: Boolean,
    val timestamp: Long = System.currentTimeMillis(),
    val homePageSections: List<HomePageSectionDto> = emptyList(),
    val homePageChips: List<HomePageChipDto> = emptyList(),
    val exploreNewReleaseAlbums: List<HomeItemDto> = emptyList(),
    val exploreMoodAndGenres: List<MoodAndGenreDto> = emptyList(),
    val coversAndRemixes: HomePageSectionDto? = null,
    val communityPlaylists: List<CommunityPlaylistItemDto> = emptyList(),
    val similarRecommendations: List<SimilarRecommendationDto> = emptyList(),
    val accountPlaylists: List<HomeItemDto> = emptyList(),
    val sectionTimestamps: Map<String, Long> = emptyMap(),
) {
    fun isFresh(maxAgeMs: Long = 15 * 60 * 1000L): Boolean {
        return (System.currentTimeMillis() - timestamp) in 0..maxAgeMs
    }

    fun truncate(maxItemsPerSection: Int = 10): HomeSnapshotDto {
        return copy(
            homePageSections = homePageSections.take(8).map { it.copy(items = it.items.take(maxItemsPerSection)) },
            exploreNewReleaseAlbums = exploreNewReleaseAlbums.take(maxItemsPerSection),
            exploreMoodAndGenres = exploreMoodAndGenres.take(maxItemsPerSection),
            coversAndRemixes = coversAndRemixes?.copy(items = coversAndRemixes.items.take(maxItemsPerSection)),
            communityPlaylists = communityPlaylists.take(5).map { it.copy(songs = it.songs.take(maxItemsPerSection)) },
            similarRecommendations = similarRecommendations.take(5).map { it.copy(items = it.items.take(maxItemsPerSection)) },
            accountPlaylists = accountPlaylists.take(maxItemsPerSection),
        )
    }

    fun filterPreferences(
        hideExplicitPref: Boolean,
        hideVideoSongsPref: Boolean,
        hideYoutubeShortsPref: Boolean,
    ): HomeSnapshotDto {
        fun filterItem(item: HomeItemDto): Boolean {
            if (hideExplicitPref && item.explicit) return false
            if (hideVideoSongsPref && item.isVideoSong) return false
            if (hideYoutubeShortsPref && item.itemType == "playlist" &&
                (item.id.startsWith("SS") || item.playlistId?.startsWith("SS") == true)) return false
            return true
        }

        return copy(
            homePageSections = homePageSections.mapNotNull { section ->
                val filtered = section.items.filter(::filterItem)
                if (filtered.isEmpty()) null else section.copy(items = filtered)
            },
            exploreNewReleaseAlbums = exploreNewReleaseAlbums.filter(::filterItem),
            coversAndRemixes = coversAndRemixes?.let { section ->
                val filtered = section.items.filter(::filterItem)
                if (filtered.isEmpty()) null else section.copy(items = filtered)
            },
            communityPlaylists = communityPlaylists.mapNotNull { cp ->
                if (!filterItem(cp.playlist)) return@mapNotNull null
                val filteredSongs = cp.songs.filter(::filterItem)
                if (filteredSongs.isEmpty()) null else cp.copy(songs = filteredSongs)
            },
            similarRecommendations = similarRecommendations.mapNotNull { sr ->
                val filteredItems = sr.items.filter(::filterItem)
                if (filteredItems.isEmpty()) null else sr.copy(items = filteredItems)
            },
            accountPlaylists = accountPlaylists.filter(::filterItem),
        )
    }
}

const val CURRENT_SNAPSHOT_VERSION = 1
const val MAX_SNAPSHOT_BYTES = 1024 * 1024 // 1 MiB
const val MAX_CONTEXTS = 2

@Singleton
class HomeSnapshotRepository(
    private val snapshotDir: File,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        File(context.filesDir, "home_snapshots")
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun getContextKey(cookie: String?): String {
        if (cookie.isNullOrBlank()) return "guest"
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest(cookie.toByteArray(Charsets.UTF_8))
            "user_" + digest.take(8).joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            "user_" + cookie.hashCode().toString()
        }
    }

    suspend fun loadSnapshot(
        contextKey: String,
        hideExplicit: Boolean,
        hideVideoSongs: Boolean,
        hideYoutubeShorts: Boolean,
    ): HomeSnapshotDto? = withContext(Dispatchers.IO) {
        val file = File(snapshotDir, "snapshot_${contextKey}.json")
        if (!file.exists()) return@withContext null
        if (file.length() > MAX_SNAPSHOT_BYTES) {
            try { file.delete() } catch (_: Exception) {}
            return@withContext null
        }

        try {
            val jsonString = file.readText(Charsets.UTF_8)
            val snapshot = json.decodeFromString(HomeSnapshotDto.serializer(), jsonString)

            if (snapshot.version != CURRENT_SNAPSHOT_VERSION) {
                try { file.delete() } catch (_: Exception) {}
                return@withContext null
            }

            if (snapshot.accountContext != contextKey) {
                return@withContext null
            }

            snapshot.filterPreferences(hideExplicit, hideVideoSongs, hideYoutubeShorts)
        } catch (e: Exception) {
            try { file.delete() } catch (_: Exception) {}
            null
        }
    }

    suspend fun saveSnapshot(snapshot: HomeSnapshotDto): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!snapshotDir.exists()) {
                snapshotDir.mkdirs()
            }

            var jsonBytes = json.encodeToString(HomeSnapshotDto.serializer(), snapshot).toByteArray(Charsets.UTF_8)
            if (jsonBytes.size > MAX_SNAPSHOT_BYTES) {
                val truncated = snapshot.truncate(maxItemsPerSection = 10)
                jsonBytes = json.encodeToString(HomeSnapshotDto.serializer(), truncated).toByteArray(Charsets.UTF_8)
                if (jsonBytes.size > MAX_SNAPSHOT_BYTES) {
                    return@withContext false
                }
            }

            val targetFile = File(snapshotDir, "snapshot_${snapshot.accountContext}.json")
            val tempFile = File(snapshotDir, "snapshot_${snapshot.accountContext}.tmp")

            FileOutputStream(tempFile).use { fos ->
                fos.write(jsonBytes)
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Exception) {}
            }

            try {
                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: Exception) {
                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }

            enforceMaxContexts()
            true
        } catch (e: Exception) {
            false
        }
    }

    suspend fun deleteSnapshot(contextKey: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val targetFile = File(snapshotDir, "snapshot_${contextKey}.json")
            val tempFile = File(snapshotDir, "snapshot_${contextKey}.tmp")
            if (tempFile.exists()) tempFile.delete()
            if (targetFile.exists()) targetFile.delete() else false
        } catch (_: Exception) {
            false
        }
    }

    suspend fun clearAllSnapshots(): Boolean = withContext(Dispatchers.IO) {
        try {
            val files = snapshotDir.listFiles() ?: return@withContext true
            files.forEach { it.delete() }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun enforceMaxContexts() {
        try {
            val files = snapshotDir.listFiles { _, name ->
                name.startsWith("snapshot_") && name.endsWith(".json")
            } ?: return
            if (files.size > MAX_CONTEXTS) {
                files.sortedBy { it.lastModified() }
                    .take(files.size - MAX_CONTEXTS)
                    .forEach { it.delete() }
            }
        } catch (_: Exception) {}
    }
}

// Extension converters between Domain models and DTOs

fun YTItem.toDto(): HomeItemDto {
    return when (this) {
        is SongItem -> HomeItemDto(
            itemType = "song",
            id = id,
            title = title,
            thumbnail = thumbnail,
            explicit = explicit,
            artists = artists.map { ArtistDto(name = it.name, id = it.id) },
            albumId = album?.id,
            albumTitle = album?.name,
            duration = duration,
            musicVideoType = musicVideoType,
        )
        is AlbumItem -> HomeItemDto(
            itemType = "album",
            id = id,
            title = title,
            thumbnail = thumbnail,
            explicit = explicit,
            artists = artists?.map { ArtistDto(name = it.name, id = it.id) } ?: emptyList(),
            year = year,
            playlistId = playlistId,
        )
        is PlaylistItem -> HomeItemDto(
            itemType = "playlist",
            id = id,
            title = title,
            thumbnail = thumbnail,
            artists = author?.let { listOf(ArtistDto(name = it.name, id = it.id)) } ?: emptyList(),
            songCountText = songCountText,
        )
        is ArtistItem -> HomeItemDto(
            itemType = "artist",
            id = id,
            title = title,
            thumbnail = thumbnail,
            channelId = channelId,
        )
    }
}

fun HomeItemDto.toYTItem(): YTItem {
    return when (itemType) {
        "song" -> SongItem(
            id = id,
            title = title,
            artists = artists.map { Artist(name = it.name, id = it.id) },
            album = if (albumId != null || albumTitle != null) {
                Album(name = albumTitle.orEmpty(), id = albumId.orEmpty())
            } else null,
            duration = duration,
            musicVideoType = musicVideoType,
            thumbnail = thumbnail.orEmpty(),
            explicit = explicit,
        )
        "album" -> AlbumItem(
            browseId = id,
            playlistId = playlistId.orEmpty(),
            id = id,
            title = title,
            artists = artists.map { Artist(name = it.name, id = it.id) },
            year = year,
            thumbnail = thumbnail.orEmpty(),
            explicit = explicit,
        )
        "playlist" -> PlaylistItem(
            id = id,
            title = title,
            author = artists.firstOrNull()?.let { Artist(name = it.name, id = it.id) },
            songCountText = songCountText,
            thumbnail = thumbnail,
            playEndpoint = null,
            shuffleEndpoint = null,
            radioEndpoint = null,
        )
        "artist" -> ArtistItem(
            id = id,
            title = title,
            thumbnail = thumbnail,
            channelId = channelId,
            playEndpoint = null,
            shuffleEndpoint = null,
            radioEndpoint = null,
        )
        else -> SongItem(
            id = id,
            title = title,
            artists = artists.map { Artist(name = it.name, id = it.id) },
            thumbnail = thumbnail.orEmpty(),
            explicit = explicit,
        )
    }
}

fun HomePage.toSectionDtos(): List<HomePageSectionDto> {
    return sections.map { section ->
        HomePageSectionDto(
            title = section.title,
            label = section.label,
            thumbnail = section.thumbnail,
            browseId = section.endpoint?.browseId,
            params = section.endpoint?.params,
            items = section.items.map { it.toDto() },
        )
    }
}

fun HomePage.toChipDtos(): List<HomePageChipDto> {
    return chips?.map { chip ->
        HomePageChipDto(
            title = chip.title,
            browseId = chip.endpoint?.browseId,
            params = chip.endpoint?.params,
        )
    } ?: emptyList()
}

fun HomePageSectionDto.toSection(): HomePage.Section {
    return HomePage.Section(
        title = title,
        label = label,
        thumbnail = thumbnail,
        endpoint = if (browseId != null) BrowseEndpoint(browseId = browseId, params = params) else null,
        items = items.map { it.toYTItem() },
    )
}

fun HomePageChipDto.toChip(): HomePage.Chip {
    return HomePage.Chip(
        title = title,
        endpoint = if (browseId != null) BrowseEndpoint(browseId = browseId, params = params) else null,
        deselectEndPoint = null,
    )
}

fun ExplorePage.toNewReleaseDtos(): List<HomeItemDto> {
    return newReleaseAlbums.map { it.toDto() }
}

fun ExplorePage.toMoodAndGenreDtos(): List<MoodAndGenreDto> {
    return moodAndGenres.map { item ->
        MoodAndGenreDto(
            title = item.title,
            stripeColor = item.stripeColor,
            browseId = item.endpoint.browseId ?: "",
            params = item.endpoint.params,
        )
    }
}

fun toExplorePage(
    newReleases: List<HomeItemDto>,
    moodAndGenres: List<MoodAndGenreDto>,
): ExplorePage {
    return ExplorePage(
        newReleaseAlbums = newReleases.mapNotNull { it.toYTItem() as? AlbumItem },
        moodAndGenres = moodAndGenres.map {
            MoodAndGenres.Item(
                title = it.title,
                stripeColor = it.stripeColor,
                endpoint = BrowseEndpoint(browseId = it.browseId, params = it.params),
            )
        },
    )
}

fun CommunityPlaylistItem.toDto(): CommunityPlaylistItemDto {
    return CommunityPlaylistItemDto(
        playlist = playlist.toDto(),
        songs = songs.map { it.toDto() },
    )
}

fun CommunityPlaylistItemDto.toDomain(): CommunityPlaylistItem? {
    val ytPlaylist = playlist.toYTItem() as? PlaylistItem ?: return null
    val ytSongs = songs.mapNotNull { it.toYTItem() as? SongItem }
    return CommunityPlaylistItem(playlist = ytPlaylist, songs = ytSongs)
}

fun SimilarRecommendation.toDto(): SimilarRecommendationDto {
    val (type, id, name, thumb, albumId) = when (val t = title) {
        is DbArtist -> Quintuple("artist", t.id, t.title, t.thumbnailUrl, null)
        is DbAlbum -> Quintuple("album", t.id, t.title, t.thumbnailUrl, null)
        is DbSong -> Quintuple("song", t.id, t.title, t.thumbnailUrl, t.song.albumId)
        else -> Quintuple("unknown", t.id, t.title, t.thumbnailUrl, null)
    }
    return SimilarRecommendationDto(
        titleId = id,
        titleType = type,
        titleName = name,
        titleThumbnailUrl = thumb,
        titleAlbumId = albumId,
        items = items.map { it.toDto() },
    )
}

fun SimilarRecommendationDto.toDomain(): SimilarRecommendation {
    val localItem: LocalItem = when (titleType) {
        "artist" -> DbArtist(
            artist = ArtistEntity(id = titleId, name = titleName, thumbnailUrl = titleThumbnailUrl),
            songCount = 0,
        )
        "album" -> DbAlbum(
            album = AlbumEntity(
                id = titleId,
                title = titleName,
                thumbnailUrl = titleThumbnailUrl,
                songCount = 0,
                duration = 0,
            ),
            artists = emptyList(),
        )
        "song" -> DbSong(
            song = SongEntity(id = titleId, title = titleName, thumbnailUrl = titleThumbnailUrl, albumId = titleAlbumId),
            artists = emptyList(),
        )
        else -> DbArtist(
            artist = ArtistEntity(id = titleId, name = titleName, thumbnailUrl = titleThumbnailUrl),
            songCount = 0,
        )
    }
    return SimilarRecommendation(
        title = localItem,
        items = items.map { it.toYTItem() },
    )
}

private data class Quintuple<out A, out B, out C, out D, out E>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E,
)

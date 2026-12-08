/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.repositories

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeSnapshotRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var snapshotDir: File
    private lateinit var repository: HomeSnapshotRepository

    @Before
    fun setUp() {
        snapshotDir = tempFolder.newFolder("home_snapshots")
        repository = HomeSnapshotRepository(snapshotDir)
    }

    @Test
    fun getContextKeyProducesStableAndExpectedResults() {
        assertEquals("guest", repository.getContextKey(null))
        assertEquals("guest", repository.getContextKey(""))
        assertEquals("guest", repository.getContextKey("   "))

        val key1 = repository.getContextKey("test_cookie_1")
        val key2 = repository.getContextKey("test_cookie_1")
        val key3 = repository.getContextKey("test_cookie_2")

        assertEquals(key1, key2)
        assertTrue(key1.startsWith("user_"))
        assertFalse(key1 == key3)
        // Ensure raw cookie is not in context key
        assertFalse(key1.contains("test_cookie"))
    }

    @Test
    fun saveAndLoadSnapshotPreservesContent() = runBlocking {
        val snapshot = HomeSnapshotDto(
            version = CURRENT_SNAPSHOT_VERSION,
            accountContext = "user_123456",
            language = "es",
            hideExplicit = false,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
            homePageSections = listOf(
                HomePageSectionDto(
                    title = "Quick Picks",
                    items = listOf(
                        HomeItemDto(
                            itemType = "song",
                            id = "s1",
                            title = "Song One",
                            thumbnail = "https://example.com/s1.jpg",
                            artists = listOf(ArtistDto(name = "Artist One", id = "a1")),
                        )
                    )
                )
            ),
            exploreNewReleaseAlbums = listOf(
                HomeItemDto(
                    itemType = "album",
                    id = "alb1",
                    title = "Album One",
                    thumbnail = "https://example.com/alb1.jpg",
                    artists = listOf(ArtistDto(name = "Artist Two", id = "a2")),
                )
            ),
        )

        val saved = repository.saveSnapshot(snapshot)
        assertTrue(saved)

        val loaded = repository.loadSnapshot(
            contextKey = "user_123456",
            hideExplicit = false,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
        )

        assertNotNull(loaded)
        assertEquals("user_123456", loaded!!.accountContext)
        assertEquals(1, loaded.homePageSections.size)
        assertEquals("Quick Picks", loaded.homePageSections[0].title)
        assertEquals(1, loaded.homePageSections[0].items.size)
        assertEquals("Song One", loaded.homePageSections[0].items[0].title)
        assertEquals(1, loaded.exploreNewReleaseAlbums.size)
        assertEquals("Album One", loaded.exploreNewReleaseAlbums[0].title)
    }

    @Test
    fun loadSnapshotRejectsMismatchedAccountContext() = runBlocking {
        val snapshot = HomeSnapshotDto(
            accountContext = "user_account_a",
            language = "en",
            hideExplicit = false,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
        )
        repository.saveSnapshot(snapshot)

        // Requesting for different account returns null (no data leak)
        val loaded = repository.loadSnapshot(
            contextKey = "user_account_b",
            hideExplicit = false,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
        )
        assertNull(loaded)
    }

    @Test
    fun loadSnapshotFiltersExplicitAndVideoItemsWhenPreferencesSet() = runBlocking {
        val snapshot = HomeSnapshotDto(
            accountContext = "guest",
            language = "en",
            hideExplicit = false,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
            homePageSections = listOf(
                HomePageSectionDto(
                    title = "Shelf",
                    items = listOf(
                        HomeItemDto(itemType = "song", id = "s1", title = "Clean", explicit = false),
                        HomeItemDto(itemType = "song", id = "s2", title = "Explicit", explicit = true),
                        HomeItemDto(itemType = "song", id = "s3", title = "Video", musicVideoType = "MUSIC_VIDEO_TYPE_UGC"),
                    )
                )
            )
        )
        repository.saveSnapshot(snapshot)

        // When hideExplicit is true, explicit songs must be filtered out
        val loadedExplicitFiltered = repository.loadSnapshot(
            contextKey = "guest",
            hideExplicit = true,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
        )
        assertNotNull(loadedExplicitFiltered)
        assertEquals(1, loadedExplicitFiltered!!.homePageSections.size)
        val itemsAfterExplicit = loadedExplicitFiltered.homePageSections[0].items
        assertEquals(2, itemsAfterExplicit.size)
        assertTrue(itemsAfterExplicit.none { it.id == "s2" })

        // When hideVideoSongs is true, video songs must be filtered out
        val loadedVideoFiltered = repository.loadSnapshot(
            contextKey = "guest",
            hideExplicit = false,
            hideVideoSongs = true,
            hideYoutubeShorts = false,
        )
        assertNotNull(loadedVideoFiltered)
        val itemsAfterVideo = loadedVideoFiltered!!.homePageSections[0].items
        assertEquals(2, itemsAfterVideo.size)
        assertTrue(itemsAfterVideo.none { it.id == "s3" })
    }

    @Test
    fun loadSnapshotHandlesCorruptAndTruncatedFilesSafely() = runBlocking {
        val corruptFile = File(snapshotDir, "snapshot_guest.json")
        corruptFile.writeText("{ incomplete json ...")

        val loaded = repository.loadSnapshot(
            contextKey = "guest",
            hideExplicit = false,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
        )
        assertNull(loaded)
        // Corrupt file should be cleaned up
        assertFalse(corruptFile.exists())
    }

    @Test
    fun deleteSnapshotRemovesFileOnLogout() = runBlocking {
        val snapshot = HomeSnapshotDto(
            accountContext = "user_old_acc",
            language = "es",
            hideExplicit = false,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
        )
        repository.saveSnapshot(snapshot)
        assertTrue(File(snapshotDir, "snapshot_user_old_acc.json").exists())

        val deleted = repository.deleteSnapshot("user_old_acc")
        assertTrue(deleted)
        assertFalse(File(snapshotDir, "snapshot_user_old_acc.json").exists())
    }

    @Test
    fun maxContextsEnforcedAtTwo() = runBlocking {
        repository.saveSnapshot(HomeSnapshotDto(accountContext = "ctx1", language = "es", hideExplicit = false, hideVideoSongs = false, hideYoutubeShorts = false))
        Thread.sleep(20)
        repository.saveSnapshot(HomeSnapshotDto(accountContext = "ctx2", language = "es", hideExplicit = false, hideVideoSongs = false, hideYoutubeShorts = false))
        Thread.sleep(20)
        repository.saveSnapshot(HomeSnapshotDto(accountContext = "ctx3", language = "es", hideExplicit = false, hideVideoSongs = false, hideYoutubeShorts = false))

        val files = snapshotDir.listFiles { _, name -> name.startsWith("snapshot_") && name.endsWith(".json") }
        assertNotNull(files)
        assertTrue(files!!.size <= 2)
        // The oldest ctx1 should have been evicted
        assertFalse(File(snapshotDir, "snapshot_ctx1.json").exists())
        assertTrue(File(snapshotDir, "snapshot_ctx3.json").exists())
    }

    @Test
    fun similarRecommendationAndCommunityPlaylistConversionsRoundTrip() {
        val similarDto = SimilarRecommendationDto(
            titleId = "artist_id_1",
            titleType = "artist",
            titleName = "Daft Punk",
            titleThumbnailUrl = "https://example.com/daft.jpg",
            items = listOf(
                HomeItemDto(itemType = "song", id = "s10", title = "One More Time", thumbnail = "https://example.com/omt.jpg")
            )
        )
        val domainSimilar = similarDto.toDomain()
        assertEquals("Daft Punk", domainSimilar.title.title)
        assertEquals("artist_id_1", domainSimilar.title.id)
        assertEquals(1, domainSimilar.items.size)
        assertEquals("One More Time", domainSimilar.items[0].title)

        val commDto = CommunityPlaylistItemDto(
            playlist = HomeItemDto(itemType = "playlist", id = "pl1", title = "Synthwave 80s", songCountText = "45 songs"),
            songs = listOf(
                HomeItemDto(itemType = "song", id = "s20", title = "Resonance")
            )
        )
        val domainComm = commDto.toDomain()
        assertNotNull(domainComm)
        assertEquals("Synthwave 80s", domainComm!!.playlist.title)
        assertEquals("45 songs", domainComm.playlist.songCountText)
        assertEquals(1, domainComm.songs.size)
        assertEquals("Resonance", domainComm.songs[0].title)
    }

    @Test
    fun snapshotExcludesPrivateCredentialsAndLiveStreamUrls() = runBlocking {
        val snapshot = HomeSnapshotDto(
            accountContext = repository.getContextKey("SAPISID=sensitive_auth_cookie_value;"),
            language = "es",
            hideExplicit = false,
            hideVideoSongs = false,
            hideYoutubeShorts = false,
            homePageSections = listOf(
                HomePageSectionDto(
                    title = "Recent",
                    items = listOf(
                        HomeItemDto(itemType = "song", id = "s1", title = "Song", thumbnail = "https://lh3.googleusercontent.com/cover.jpg")
                    )
                )
            )
        )
        repository.saveSnapshot(snapshot)

        val file = File(snapshotDir, "snapshot_${snapshot.accountContext}.json")
        assertTrue(file.exists())
        val content = file.readText()

        // Verify strictly no sensitive auth cookies or tokens exist in JSON
        assertFalse(content.contains("sensitive_auth_cookie_value"))
        assertFalse(content.contains("SAPISID"))
        assertFalse(content.contains("googlevideo.com"))
    }
    @Test
    fun cachedShortsAreFilteredAfterPreferenceChangesOffline() = runBlocking {
        val shorts = HomeItemDto(itemType = "playlist", id = "SS_short", title = "Shorts")
        val regular = HomeItemDto(itemType = "playlist", id = "PL_music", title = "Music")
        val snapshot = HomeSnapshotDto(
            accountContext = "guest", language = "es", hideExplicit = false,
            hideVideoSongs = false, hideYoutubeShorts = false,
            homePageSections = listOf(HomePageSectionDto(title = "Playlists", items = listOf(shorts, regular))),
            accountPlaylists = listOf(shorts, regular),
        )
        assertTrue(repository.saveSnapshot(snapshot))
        val restored = repository.loadSnapshot("guest", false, false, true)!!
        assertEquals(listOf("PL_music"), restored.homePageSections.single().items.map { it.id })
        assertEquals(listOf("PL_music"), restored.accountPlaylists.map { it.id })
    }

}

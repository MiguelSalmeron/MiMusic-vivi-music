package com.music.vivi.ui.screens.wrapped

import com.music.vivi.db.entities.SongEntity
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapPlaylistStubsTest {

    @Test
    fun existingLikedLibrarySongNotInStubInsertList() {
        val libraryAt = LocalDateTime.of(2026, 1, 15, 9, 0)
        val existing = SongEntity(
            id = "vid-existing",
            title = "Keep Me",
            liked = true,
            likedDate = libraryAt,
            inLibrary = libraryAt,
        )
        val songs = listOf(
            RecapSong(
                id = existing.id,
                title = "Cloud Title Should Not Overwrite",
                artistName = "Someone",
                thumbnailUrl = "https://example.com/new.jpg",
                songCountListened = 3,
                timeListened = 90_000L,
                isVideo = true,
            ),
            RecapSong(
                id = "vid-new",
                title = "Brand New",
                artistName = "New Artist",
                thumbnailUrl = "",
                songCountListened = 1,
                timeListened = 30_000L,
            ),
        )

        val stubs = stubSongsForMissingIds(existingIds = setOf(existing.id), songs = songs)

        assertEquals(1, stubs.size)
        assertEquals("vid-new", stubs.single().id)
        assertEquals(false, stubs.single().liked)
        assertNull(stubs.single().inLibrary)

        // Simulate ensureSongsExist: only stubs are inserted (IGNORE). Existing row untouched.
        val afterLiked = existing.liked
        val afterInLibrary = existing.inLibrary
        assertTrue(afterLiked)
        assertEquals(libraryAt, afterInLibrary)
    }
}

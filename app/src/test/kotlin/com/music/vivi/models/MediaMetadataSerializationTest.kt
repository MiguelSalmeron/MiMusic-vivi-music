package com.music.vivi.models

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.ObjectStreamClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaMetadataSerializationTest {
    @Test
    fun serialVersionIsPinnedSoPersistedQueuesSurviveUpgrades() {
        assertEquals(1L, ObjectStreamClass.lookup(MediaMetadata::class.java).serialVersionUID)
    }

    @Test
    fun playlistOriginSurvivesQueueSerialization() {
        val original = MediaMetadata(
            id = "song-1",
            title = "Song",
            artists = listOf(MediaMetadata.Artist("artist-1", "Artist")),
            duration = 180,
            playlistKey = "remote:PL123",
            playlistName = "Chill",
            playlistThumbnailUrl = "https://example.com/cover.jpg",
        )

        val bytes = ByteArrayOutputStream().also { output ->
            ObjectOutputStream(output).use { it.writeObject(original) }
        }.toByteArray()

        val restored = ObjectInputStream(ByteArrayInputStream(bytes))
            .use { it.readObject() as MediaMetadata }

        assertEquals(original, restored)
        assertEquals("remote:PL123", restored.playlistKey)
        assertEquals("Chill", restored.playlistName)
        assertEquals("https://example.com/cover.jpg", restored.playlistThumbnailUrl)
    }

    @Test
    fun nullOriginSurvivesQueueSerializationPreservingNulls() {
        val original = MediaMetadata(
            id = "song-2",
            title = "Song Without Origin",
            artists = listOf(MediaMetadata.Artist("artist-2", "Artist 2")),
            duration = 200,
            playlistKey = null,
            playlistName = null,
            playlistThumbnailUrl = null,
        )

        val bytes = ByteArrayOutputStream().also { output ->
            ObjectOutputStream(output).use { it.writeObject(original) }
        }.toByteArray()

        val restored = ObjectInputStream(ByteArrayInputStream(bytes))
            .use { it.readObject() as MediaMetadata }

        assertEquals(original, restored)
        assertNull(restored.playlistKey)
        assertNull(restored.playlistName)
        assertNull(restored.playlistThumbnailUrl)
    }

    @Test
    fun mediaMetadataWithUpdatedOriginPreservesAllOtherFields() {
        val original = MediaMetadata(
            id = "song-1",
            title = "Song",
            artists = listOf(MediaMetadata.Artist("artist-1", "Artist")),
            duration = 180,
            explicit = true,
        )
        val updated = original.copy(
            playlistKey = "local:10",
            playlistName = "Favorites",
            playlistThumbnailUrl = "https://example.com/cover.jpg",
        )

        assertEquals("song-1", updated.id)
        assertEquals("Song", updated.title)
        assertEquals(true, updated.explicit)
        assertEquals("local:10", updated.playlistKey)
        assertEquals("Favorites", updated.playlistName)
        assertEquals("https://example.com/cover.jpg", updated.playlistThumbnailUrl)
    }
}

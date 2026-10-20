package com.music.vivi.db

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseSchemaTest {
    private fun schema(version: Int): String {
        val relative = "schemas/com.music.vivi.db.InternalDatabase/$version.json"
        return sequenceOf(File(relative), File("app/$relative"))
            .first(File::isFile)
            .readText()
    }

    @Test
    fun version35AddsArtworkWithoutHistoryIndices() {
        val schema = schema(35)

        assertTrue(schema.contains("\"tableName\": \"artwork\""))
        assertFalse(schema.contains("index_event_songId_timestamp"))
        assertFalse(schema.contains("index_playlist_song_map_playlistId_position"))
    }

    @Test
    fun version36AddsQueryIndices() {
        val schema = schema(36)

        assertTrue(schema.contains("index_event_songId_timestamp"))
        assertTrue(schema.contains("index_playlist_song_map_playlistId_position"))
        assertTrue(schema.contains("index_playlist_song_map_playlistId_songId"))
    }
}

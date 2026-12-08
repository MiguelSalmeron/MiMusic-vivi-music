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
    fun version37AddsRecapRecord() {
        val schema = schema(37)

        assertTrue(schema.contains("\"tableName\": \"recap_record\""))
        assertTrue(schema.contains("\"columnName\": \"periodKey\""))
        assertTrue(schema.contains("\"columnName\": \"openedAt\""))
        assertTrue(schema.contains("\"columnName\": \"completedAt\""))
        assertTrue(schema.contains("\"columnName\": \"lastPageIndex\""))
        assertTrue(schema.contains("\"columnName\": \"lastPageUpdatedAt\""))
        assertTrue(schema.contains("\"columnName\": \"playlistId\""))
        assertTrue(schema.contains("\"columnName\": \"notifiedAt\""))
    }

    @Test
    fun version36AddsQueryIndices() {
        val schema = schema(36)

        assertTrue(schema.contains("index_event_songId_timestamp"))
        assertTrue(schema.contains("index_playlist_song_map_playlistId_position"))
        assertTrue(schema.contains("index_playlist_song_map_playlistId_songId"))
    }

    @Test
    fun version38AddsPlaylistOriginAndEventPlaylistKey() {
        val schema = schema(38)

        assertTrue(schema.contains("\"tableName\": \"playlist_origin\""))
        assertTrue(schema.contains("\"columnName\": \"playlistKey\""))
        assertTrue(schema.contains("index_event_playlistKey_timestamp"))
    }

    @Test
    fun version39SeparatesPreviewFromClosedRecapReads() {
        val schema = schema(39)

        assertTrue(schema.contains("\"columnName\": \"previewOpenedAt\""))
        assertTrue(schema.contains("\"columnName\": \"previewCompletedAt\""))
    }

    @Test
    fun version40AddsDownloadHealth() {
        val schema = schema(40)

        assertTrue(schema.contains("\"tableName\": \"download_health\""))
        assertTrue(schema.contains("\"columnName\": \"songId\""))
        assertTrue(schema.contains("\"columnName\": \"status\""))
        assertTrue(schema.contains("\"columnName\": \"checkedAt\""))
    }
}

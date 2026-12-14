package com.music.vivi.mimusic

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ListenEventDraftOutboxTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun deserializesLegacyOutboxEventWithoutNewFields() {
        val legacy = """
            {
              "id": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
              "videoId": "N-6ZE_1avDo",
              "title": "Boys Don't Cry",
              "artist": "The Cure",
              "playedMs": 71251,
              "listenedAtMs": 1765692517000,
              "contextType": "playlist",
              "contextId": "PL123",
              "deviceLabel": "phone"
            }
        """.trimIndent()

        val draft = json.decodeFromString(MimusicCloud.ListenEventDraft.serializer(), legacy)
        assertEquals("N-6ZE_1avDo", draft.videoId)
        assertEquals("phone", draft.deviceLabel)
        assertNull(draft.deviceId)
        assertNull(draft.artistId)
        assertNull(draft.albumId)
        assertNull(draft.albumTitle)
        assertNull(draft.thumbnailUrl)
        assertNull(draft.contextName)
        assertFalse(draft.isVideo)
    }

    @Test
    fun deserializesLegacyOutboxEnvelope() {
        val legacy = """
            {
              "session": null,
              "events": [
                {
                  "id": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                  "videoId": "AqbjY02-ya0",
                  "title": "Song",
                  "artist": "Artist",
                  "playedMs": 30000,
                  "listenedAtMs": 1765692517000,
                  "deviceLabel": "phone"
                }
              ]
            }
        """.trimIndent()

        @kotlinx.serialization.Serializable
        data class Outbox(
            val session: MimusicCloud.PendingSession? = null,
            val events: List<MimusicCloud.ListenEventDraft> = emptyList(),
        )

        val box = json.decodeFromString(Outbox.serializer(), legacy)
        assertEquals(1, box.events.size)
        assertNull(box.events[0].deviceId)
        assertFalse(box.events[0].isVideo)
    }
}

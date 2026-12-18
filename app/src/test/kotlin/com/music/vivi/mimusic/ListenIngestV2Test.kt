package com.music.vivi.mimusic

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ListenIngestV2Test {
    private val id = "aaaabbbb-cccc-4ddd-8eee-ffffffffffff"
    private val sample = MimusicCloud.ListenEventDraft(
        id, "abcdefghijk", "Title", "AJR", 30000, 1767225600000L,
        artistId = "LAabcdefgh", albumId = "  ",
    )
    private val batch = listOf(MimusicCloud.ListenUpload(sample, true))

    @Test fun legacyPayloadHasNoAccountAndCleansInvalidIds() {
        val row = MimusicCloud.buildIngestPayload(batch).getValue("p_events").jsonArray.single().jsonObject
        assertFalse("user_id" in row)
        assertEquals(JsonPrimitive(true), row["is_legacy"])
        assertEquals(JsonNull, row["artist_id"])
        assertEquals(JsonNull, row["album_id"])
        assertEquals(JsonPrimitive("2026-01-01T00:00:00Z"), row["listened_at"])
        val canonical = sample.copy(artistId = "UCabcdefghijklmnopqrstuv", albumId = "MPREb_valid")
        val clean = MimusicCloud.buildListenEventRow("a", canonical, true)
        assertEquals(JsonPrimitive(canonical.artistId), clean["artist_id"])
        assertEquals(JsonPrimitive(canonical.albumId), clean["album_id"])
    }

    @Test fun rejectsAuxiliaryEvents() {
        for (ms in listOf(0, -1)) {
            assertThrows(IllegalArgumentException::class.java) {
                MimusicCloud.buildIngestPayload(listOf(MimusicCloud.ListenUpload(sample.copy(playedMs = ms), true)))
            }
        }
    }

    @Test fun receiptMustMatchBatchAndCounters() {
        val receipt = """{"received":1,"inserted":0,"duplicates":1,"rejected":0,
            "results":[{"position":0,"id":"$id","status":"duplicate","remote_id":"$id","reason":null,"retryable":false}]}"""
        assertEquals(1, MimusicCloud.parseIngestReceipt(receipt, batch).duplicates)
        for (bad in listOf(
            receipt.replace("position\":0", "position\":1"),
            receipt.replace(id, "99999999-1111-4444-8888-123456789abc"),
            receipt.replace("duplicates\":1", "duplicates\":0"),
            "0",
        )) {
            assertTrue(runCatching { MimusicCloud.parseIngestReceipt(bad, batch) }.isFailure)
        }
    }
}

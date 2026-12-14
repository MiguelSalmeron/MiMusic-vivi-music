package com.music.vivi.mimusic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenEventRowLegacyTest {

    private val draft = MimusicCloud.ListenEventDraft(
        id = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
        videoId = "vid",
        title = "Title",
        artist = "Artist",
        playedMs = 30_000,
        listenedAtMs = 1_765_692_517_000L,
        deviceLabel = "phone",
        deviceId = "dev-1",
        artistId = "UC123",
        albumId = "MPR123",
        albumTitle = "Album",
        thumbnailUrl = "https://example.com/t.jpg",
        contextName = "My Playlist",
        isVideo = true,
    )

    @Test
    fun metaRowIncludesCloudRecapsColumns() {
        val row = MimusicCloud.buildListenEventRow("user-1", draft, includeMeta = true)
        for (col in MimusicCloud.CLOUD_RECAPS_LISTEN_COLUMNS) {
            assertTrue("expected $col", col in row)
        }
    }

    @Test
    fun legacyRowOmitsCloudRecapsColumns() {
        val row = MimusicCloud.buildListenEventRow("user-1", draft, includeMeta = false)
        for (col in MimusicCloud.CLOUD_RECAPS_LISTEN_COLUMNS) {
            assertFalse("legacy must omit $col", col in row)
        }
        assertTrue("id" in row)
        assertTrue("listened_at" in row)
        assertTrue("device_label" in row)
    }
}

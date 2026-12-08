package com.music.vivi.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CachedPlaybackTest {
    @Test
    fun completeDownloadUsesItsRemainingBytes() {
        assertEquals(1_000L, cachedRequestLength(0, -1, 1_000))
        assertEquals(100L, cachedRequestLength(900, -1, 1_000))
    }

    @Test
    fun boundedRequestDoesNotRequireBytesPastCachedEnd() {
        assertEquals(100L, cachedRequestLength(900, 512, 1_000))
    }

    @Test
    fun readingAtCachedEndDoesNotRequireAnotherByte() {
        assertEquals(0L, cachedRequestLength(1_000, -1, 1_000))
        assertEquals(0L, cachedRequestLength(1_000, 512, 1_000))
    }

    @Test
    fun readingPastCachedEndCannotBeServedLocally() {
        assertNull(cachedRequestLength(1_001, -1, 1_000))
        assertNull(cachedRequestLength(1_001, 512, 1_000))
    }

    @Test
    fun unknownResourceLengthDoesNotAssumeFullChunkIsCached() {
        assertNull(cachedRequestLength(0, -1, null))
        assertNull(cachedRequestLength(0, -1, -1))
    }

    @Test
    fun boundedRequestCanUseCacheWithoutResourceLength() {
        assertEquals(128L, cachedRequestLength(900, 128, null))
        assertEquals(128L, cachedRequestLength(900, 128, -1))
    }

    @Test
    fun boundedRequestWithinCachedEndKeepsLength() {
        assertEquals(64L, cachedRequestLength(900, 64, 1_000))
    }
}

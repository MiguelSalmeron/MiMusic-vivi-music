package com.music.vivi.artwork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkUrlNormalizerTest {
    @Test
    fun youtubeVariantsShareResourceKey() {
        val jpeg = "https://i.ytimg.com/vi/video123/hqdefault.jpg"
        val webp = "https://i.ytimg.com/vi_webp/video123/maxresdefault.webp"

        assertEquals("youtube:video123", ArtworkUrlNormalizer.canonical(jpeg))
        assertEquals(ArtworkUrlNormalizer.resourceKey(jpeg), ArtworkUrlNormalizer.resourceKey(webp))
    }

    @Test
    fun googleResizeVariantsShareResourceKey() {
        val small = "https://lh3.googleusercontent.com/cover-id=w120-h120-l90-rj"
        val large = "https://lh3.googleusercontent.com/cover-id=w1200-h1200-p-l90-rj"

        assertEquals(ArtworkUrlNormalizer.resourceKey(small), ArtworkUrlNormalizer.resourceKey(large))
    }

    @Test
    fun youtubeCandidatesIncludeFallbacksWithoutDuplicates() {
        val source = "https://i.ytimg.com/vi/video123/hqdefault.jpg"
        val candidates = ArtworkUrlNormalizer.downloadCandidates(source)

        assertEquals("https://i.ytimg.com/vi/video123/maxresdefault.jpg", candidates.first())
        assertTrue(source in candidates)
        assertEquals(candidates.distinct(), candidates)
    }

    @Test
    fun unrelatedUrlsRemainDistinct() {
        val first = "https://cdn.example.com/one.jpg"
        val second = "https://cdn.example.com/two.jpg"

        assertEquals(first, ArtworkUrlNormalizer.canonical(first))
        assertNotEquals(ArtworkUrlNormalizer.resourceKey(first), ArtworkUrlNormalizer.resourceKey(second))
    }

    @Test
    fun onlyHttpSourcesAreRemote() {
        assertTrue(ArtworkUrlNormalizer.isRemote("HTTPS://example.com/cover.jpg"))
        assertTrue(ArtworkUrlNormalizer.isRemote("http://example.com/cover.jpg"))
        assertFalse(ArtworkUrlNormalizer.isRemote("content://app/artwork/cover.jpg"))
        assertFalse(ArtworkUrlNormalizer.isRemote(null))
    }
}

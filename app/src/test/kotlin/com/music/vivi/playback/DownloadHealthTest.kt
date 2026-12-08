package com.music.vivi.playback

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.NavigableSet
import java.util.TreeSet

class DownloadHealthTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeContentMetadata(private val length: Long) : ContentMetadata {
        override fun get(key: String, defaultValue: ByteArray?): ByteArray? = defaultValue
        override fun get(key: String, defaultValue: String?): String? = defaultValue
        override fun get(key: String, defaultValue: Long): Long {
            return if (key == ContentMetadata.KEY_CONTENT_LENGTH) length else defaultValue
        }
        override fun contains(key: String): Boolean = key == ContentMetadata.KEY_CONTENT_LENGTH
    }

    private class FakeCache(
        private val metadata: ContentMetadata,
        private val spans: NavigableSet<CacheSpan>,
    ) : Cache {
        val removedSpans = mutableListOf<CacheSpan>()

        override fun getContentMetadata(key: String): ContentMetadata = metadata
        override fun getCachedSpans(key: String): NavigableSet<CacheSpan> = spans
        override fun removeSpan(span: CacheSpan) {
            removedSpans.add(span)
            spans.remove(span)
        }

        // Unused Cache methods for this test
        override fun getUid(): Long = 1L
        override fun release() {}
        override fun addListener(key: String, listener: Cache.Listener): NavigableSet<CacheSpan> = TreeSet()
        override fun removeListener(key: String, listener: Cache.Listener) {}
        override fun getCacheSpace(): Long = 0L
        override fun startReadWrite(key: String, position: Long, length: Long): CacheSpan = error("stub")
        override fun startReadWriteNonBlocking(key: String, position: Long, length: Long): CacheSpan? = null
        override fun startFile(key: String, position: Long, length: Long): File = error("stub")
        override fun commitFile(file: File, length: Long) {}
        override fun releaseHoleSpan(holeSpan: CacheSpan) {}
        override fun applyContentMetadataMutations(key: String, mutations: androidx.media3.datasource.cache.ContentMetadataMutations) {}
        override fun getKeys(): Set<String> = emptySet()
        override fun getCachedLength(key: String, position: Long, length: Long): Long = 0L
        override fun getCachedBytes(key: String, position: Long, length: Long): Long = 0L
        override fun isCached(key: String, position: Long, length: Long): Boolean = false
        override fun removeResource(key: String) {}
    }

    @Test
    fun completeValidDownloadIsReadyOffline() {
        val file = tempFolder.newFile("span_complete.vivi").apply {
            writeBytes(ByteArray(1000))
        }
        val span = CacheSpan("song_1", 0L, 1000L, 12345L, file)
        val cache = FakeCache(FakeContentMetadata(1000L), TreeSet<CacheSpan>().apply { add(span) })

        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId = "song_1",
            cache = cache,
            download = null,
            isDownloadedFlag = true,
        )

        assertEquals(DownloadHealthStatus.READY_OFFLINE, result.status)
        assertEquals(DownloadHealthReason.NONE, result.reason)
        assertEquals(1000L, result.bytesCached)
        assertEquals(1000L, result.contentLength)
        assertTrue(result.status.isPlayableOffline)
    }

    @Test
    fun missingCacheFilesNeedsRepair() {
        val cache = FakeCache(FakeContentMetadata(1000L), TreeSet())

        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId = "song_1",
            cache = cache,
            download = null,
            isDownloadedFlag = true,
        )

        assertEquals(DownloadHealthStatus.NEEDS_REPAIR, result.status)
        assertEquals(DownloadHealthReason.MISSING_FILES, result.reason)
        assertFalse(result.status.isPlayableOffline)
        assertTrue(result.status.needsAttention)
    }

    @Test
    fun deletedSpanFileOnDiskNeedsRepair() {
        val nonExistentFile = File(tempFolder.root, "deleted.vivi")
        val span = CacheSpan("song_1", 0L, 1000L, 12345L, nonExistentFile)
        val cache = FakeCache(FakeContentMetadata(1000L), TreeSet<CacheSpan>().apply { add(span) })

        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId = "song_1",
            cache = cache,
            download = null,
            isDownloadedFlag = true,
        )

        assertEquals(DownloadHealthStatus.NEEDS_REPAIR, result.status)
        assertEquals(DownloadHealthReason.SPAN_FILE_MISSING, result.reason)
    }

    @Test
    fun truncatedSpanFileOnDiskNeedsRepair() {
        val file = tempFolder.newFile("truncated.vivi").apply {
            writeBytes(ByteArray(400)) // only 400 bytes on disk while span declares 1000
        }
        val span = CacheSpan("song_1", 0L, 1000L, 12345L, file)
        val cache = FakeCache(FakeContentMetadata(1000L), TreeSet<CacheSpan>().apply { add(span) })

        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId = "song_1",
            cache = cache,
            download = null,
            isDownloadedFlag = true,
        )

        assertEquals(DownloadHealthStatus.NEEDS_REPAIR, result.status)
        assertEquals(DownloadHealthReason.SPAN_FILE_TRUNCATED, result.reason)
    }

    @Test
    fun gapBetweenSpansNeedsRepair() {
        val file1 = tempFolder.newFile("span1.vivi").apply { writeBytes(ByteArray(400)) }
        val file2 = tempFolder.newFile("span2.vivi").apply { writeBytes(ByteArray(400)) }
        val span1 = CacheSpan("song_1", 0L, 400L, 12345L, file1)
        val span2 = CacheSpan("song_1", 600L, 400L, 12346L, file2) // hole from 400 to 600
        val cache = FakeCache(FakeContentMetadata(1000L), TreeSet<CacheSpan>().apply {
            add(span1)
            add(span2)
        })

        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId = "song_1",
            cache = cache,
            download = null,
            isDownloadedFlag = true,
        )

        assertEquals(DownloadHealthStatus.NEEDS_REPAIR, result.status)
        assertEquals(DownloadHealthReason.GAP_IN_SPANS, result.reason)
    }

    @Test
    fun truncatedEndNeedsRepair() {
        val file = tempFolder.newFile("short.vivi").apply { writeBytes(ByteArray(800)) }
        val span = CacheSpan("song_1", 0L, 800L, 12345L, file)
        val cache = FakeCache(FakeContentMetadata(1000L), TreeSet<CacheSpan>().apply { add(span) })

        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId = "song_1",
            cache = cache,
            download = null,
            isDownloadedFlag = true,
        )

        assertEquals(DownloadHealthStatus.NEEDS_REPAIR, result.status)
        assertEquals(DownloadHealthReason.TRUNCATED_END, result.reason)
    }

    @Test
    fun unknownLengthNeedsVerification() {
        val file = tempFolder.newFile("any.vivi").apply { writeBytes(ByteArray(500)) }
        val span = CacheSpan("song_1", 0L, 500L, 12345L, file)
        val cache = FakeCache(FakeContentMetadata(-1L), TreeSet<CacheSpan>().apply { add(span) })

        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId = "song_1",
            cache = cache,
            download = null,
            isDownloadedFlag = true,
        )

        assertEquals(DownloadHealthStatus.NEEDS_VERIFICATION, result.status)
        assertEquals(DownloadHealthReason.UNKNOWN_LENGTH, result.reason)
    }

    @Test
    fun notDownloadedWhenNoRequest() {
        val cache = FakeCache(FakeContentMetadata(-1L), TreeSet())

        val result = DownloadHealthDiagnostics.diagnoseDownloadHealth(
            songId = "song_1",
            cache = cache,
            download = null,
            isDownloadedFlag = false,
        )

        assertEquals(DownloadHealthStatus.NOT_DOWNLOADED, result.status)
        assertEquals(DownloadHealthReason.NOT_REQUESTED, result.reason)
    }

    @Test
    fun purgeInvalidSpansRemovesOnlyCorruptedFiles() {
        val validFile = tempFolder.newFile("valid.vivi").apply { writeBytes(ByteArray(300)) }
        val brokenFile = File(tempFolder.root, "missing.vivi")
        val validSpan = CacheSpan("song_1", 0L, 300L, 1L, validFile)
        val brokenSpan = CacheSpan("song_1", 300L, 300L, 2L, brokenFile)

        val set = TreeSet<CacheSpan>().apply {
            add(validSpan)
            add(brokenSpan)
        }
        val cache = FakeCache(FakeContentMetadata(600L), set)

        val removedCount = DownloadHealthDiagnostics.purgeInvalidSpans(cache, "song_1")

        assertEquals(1, removedCount)
        assertEquals(listOf(brokenSpan), cache.removedSpans)
        assertEquals(1, set.size)
        assertTrue(set.contains(validSpan))
    }
    @Test
    fun previouslyVerifiedFileIsRejectedAfterPhysicalTruncation() {
        val file = tempFolder.newFile().apply { writeBytes(ByteArray(100)) }
        val cache = FakeCache(FakeContentMetadata(100L), TreeSet<CacheSpan>().apply {
            add(CacheSpan("s", 0, 100, 1, file))
        })
        val ready = DownloadHealthDiagnostics.diagnoseDownloadHealth("s", cache, null, true)
        assertEquals(DownloadHealthStatus.READY_OFFLINE, ready.status)
        assertTrue(!ready.generation.isNullOrBlank())
        file.writeBytes(ByteArray(10))
        val damaged = DownloadHealthDiagnostics.diagnoseDownloadHealth("s", cache, null, true)
        assertEquals(DownloadHealthStatus.NEEDS_REPAIR, damaged.status)
        assertEquals(DownloadHealthReason.SPAN_FILE_TRUNCATED, damaged.reason)
    }

    @Test
    fun automaticTransferStopsReadingBytesWhenWifiDisappears() {
        var reads = 0
        var wifi = true
        val upstream = object : androidx.media3.datasource.DataSource {
            override fun addTransferListener(listener: androidx.media3.datasource.TransferListener) {}
            override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long = 10
            override fun getUri(): android.net.Uri? = null
            override fun close() {}
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                reads++
                return 1
            }
        }
        val guarded = RepairDataSource(upstream) { wifi }
        assertEquals(1, guarded.read(ByteArray(1), 0, 1))
        wifi = false
        try {
            guarded.read(ByteArray(1), 0, 1)
            org.junit.Assert.fail("Mobile network must not receive automatic repair traffic")
        } catch (_: java.io.IOException) {}
        assertEquals(1, reads)
        wifi = true
        assertEquals(1, guarded.read(ByteArray(1), 0, 1))
        assertEquals(2, reads)
    }

}

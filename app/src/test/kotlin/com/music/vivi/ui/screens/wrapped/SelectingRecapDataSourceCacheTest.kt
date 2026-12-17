package com.music.vivi.ui.screens.wrapped

import com.music.vivi.mimusic.MimusicTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectingRecapDataSourceCacheTest {

    private class FakeRecapDataSource(
        var boundsValue: RecapBounds? = null,
        var summaryValue: RecapSummary = RecapSummary(0, 0, 0, 0, 0, emptyList(), emptyList()),
        var shouldFail: Boolean = false,
    ) : RecapDataSource {
        val summaryCalls = AtomicInteger(0)
        val boundsCalls = AtomicInteger(0)

        override suspend fun summary(period: RecapPeriod, hideVideos: Boolean, detailed: Boolean): RecapSummary {
            summaryCalls.incrementAndGet()
            if (shouldFail) error("simulated cloud failure")
            return summaryValue
        }

        override suspend fun top(
            kind: RecapTopKind,
            period: RecapPeriod,
            limit: Int,
            offset: Int,
            hideVideos: Boolean,
        ): List<RecapTopItem> = emptyList()

        override suspend fun bounds(): RecapBounds? {
            boundsCalls.incrementAndGet()
            if (shouldFail) error("simulated cloud failure")
            return boundsValue
        }
    }

    private fun closedWeek(): RecapPeriod.Week = RecapPeriod.Week(
        startDate = LocalDate.of(2026, 1, 5),
        now = LocalDateTime.of(2026, 2, 15, 12, 0),
        firstDay = DayOfWeek.MONDAY,
    )

    @Test
    fun needsBackfillIsNotPinnedInCacheAndClearCacheAppliesBackfillImmediately() = runBlocking {
        val period = closedWeek()
        val jan1Ms = MimusicTime.roomWallClockToUtcMillis(LocalDateTime.of(2026, 1, 1, 0, 0))
        val feb1Ms = MimusicTime.roomWallClockToUtcMillis(LocalDateTime.of(2026, 2, 1, 0, 0))
        val feb10Ms = MimusicTime.roomWallClockToUtcMillis(LocalDateTime.of(2026, 2, 10, 0, 0))

        val roomSummary = RecapSummary(totalPlayTimeMs = 120_000, plays = 4, uniqueSongs = 3, 2, 2, emptyList(), emptyList())
        val cloudSummary = RecapSummary(totalPlayTimeMs = 360_000, plays = 12, uniqueSongs = 8, 5, 4, emptyList(), emptyList())

        val room = FakeRecapDataSource(boundsValue = RecapBounds(jan1Ms, feb10Ms, 40), summaryValue = roomSummary)
        val cloud = FakeRecapDataSource(boundsValue = RecapBounds(feb1Ms, feb10Ms, 10), summaryValue = cloudSummary)
        val clock = AtomicLong(1_000_000L)

        val selector = SelectingRecapDataSource(
            room = room,
            cloudDataSourceProvider = { cloud },
            cloudRecapsEnabledProvider = { true },
            currentUserIdProvider = { "user-1" },
            nowMs = { clock.get() },
        )

        // Before backfill: Room has older history than Cloud → needsBackfill = true.
        val before = selector.select(period, hideVideos = false, detailed = false, useCache = true)
        assertTrue(before.needsBackfill)
        assertSame(room, before.source)
        assertEquals(120_000L, before.summary.totalPlayTimeMs)

        // Backfill finishes: cloud bounds now reach Jan 1, and clearCache() is called.
        cloud.boundsValue = RecapBounds(jan1Ms, feb10Ms, 50)
        selector.clearCache()

        val after = selector.select(period, hideVideos = false, detailed = false, useCache = true)
        assertFalse("needsBackfill must clear after backfill + clearCache()", after.needsBackfill)
        assertSame(cloud, after.source)
        assertEquals(360_000L, after.summary.totalPlayTimeMs)
    }

    @Test
    fun clearCacheInvalidatesCachedClosedPeriodAndResetsCloudCooldown() = runBlocking {
        val period = closedWeek()
        val jan1Ms = MimusicTime.roomWallClockToUtcMillis(LocalDateTime.of(2026, 1, 1, 0, 0))
        val feb10Ms = MimusicTime.roomWallClockToUtcMillis(LocalDateTime.of(2026, 2, 10, 0, 0))

        val room = FakeRecapDataSource(boundsValue = RecapBounds(null, null, 0))
        val cloud = FakeRecapDataSource(
            boundsValue = RecapBounds(jan1Ms, feb10Ms, 20),
            summaryValue = RecapSummary(300_000, 10, 6, 3, 2, emptyList(), emptyList()),
        )
        val clock = AtomicLong(1_000_000L)

        val selector = SelectingRecapDataSource(
            room = room,
            cloudDataSourceProvider = { cloud },
            cloudRecapsEnabledProvider = { true },
            currentUserIdProvider = { "user-1" },
            nowMs = { clock.get() },
        )

        // First two calls hit cache (summaryCalls stays 1).
        selector.select(period, hideVideos = false, detailed = false, useCache = true)
        selector.select(period, hideVideos = false, detailed = false, useCache = true)
        assertEquals(1, cloud.summaryCalls.get())

        // clearCache() forces a fresh read.
        selector.clearCache()
        selector.select(period, hideVideos = false, detailed = false, useCache = true)
        assertEquals(2, cloud.summaryCalls.get())

        // Simulate cloud failure → enters 60s cooldown (localOnly = true).
        selector.clearCache()
        cloud.shouldFail = true
        val fallback = selector.select(period, hideVideos = false, detailed = false, useCache = true)
        assertTrue(fallback.localOnly)

        // Cloud recovers + clearCache() resets cooldown immediately without waiting 60s.
        cloud.shouldFail = false
        selector.clearCache()
        val recovered = selector.select(period, hideVideos = false, detailed = false, useCache = true)
        assertFalse(recovered.localOnly)
        assertSame(cloud, recovered.source)
    }

    @Test
    fun switchingAccountIsolatesCacheAndCloudOnlyBoundsWorkWithEmptyRoom() = runBlocking {
        val period = closedWeek()
        val jan1Ms = MimusicTime.roomWallClockToUtcMillis(LocalDateTime.of(2026, 1, 1, 0, 0))
        val feb10Ms = MimusicTime.roomWallClockToUtcMillis(LocalDateTime.of(2026, 2, 10, 0, 0))

        val room = FakeRecapDataSource(boundsValue = RecapBounds(null, null, 0))
        val cloud = FakeRecapDataSource(
            boundsValue = RecapBounds(jan1Ms, feb10Ms, 25),
            summaryValue = RecapSummary(111_000, 5, 5, 2, 2, emptyList(), emptyList()),
        )
        val cloudOn = AtomicBoolean(true)
        val userId = AtomicReference("user-A")

        val selector = SelectingRecapDataSource(
            room = room,
            cloudDataSourceProvider = { cloud },
            cloudRecapsEnabledProvider = { cloudOn.get() },
            currentUserIdProvider = { userId.get() },
        )

        // Empty Room + cloud enabled → bounds() returns cloud bounds (C-08 Hub fix).
        val bounds = selector.bounds()
        assertEquals(jan1Ms, bounds?.firstAtMs)
        assertEquals(25, bounds?.plays)

        val selA = selector.select(period, hideVideos = false, detailed = false, useCache = true)
        assertEquals(111_000L, selA.summary.totalPlayTimeMs)

        // Switch user without leaking User A's cached summary.
        userId.set("user-B")
        cloud.summaryValue = RecapSummary(999_000, 30, 15, 7, 5, emptyList(), emptyList())
        val selB = selector.select(period, hideVideos = false, detailed = false, useCache = true)
        assertEquals(999_000L, selB.summary.totalPlayTimeMs)
    }
}

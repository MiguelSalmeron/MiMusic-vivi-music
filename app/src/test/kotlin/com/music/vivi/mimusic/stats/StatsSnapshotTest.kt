package com.music.vivi.mimusic.stats

import com.music.vivi.ui.screens.wrapped.*
import com.music.vivi.ui.screens.stats.percent
import java.nio.file.Files
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StatsSnapshotTest {
    @Test fun offlineOnlyLegacyBlocksCache() {
        with(SourceSelectionPolicy) {
            assertEquals(SourceSelectionPolicy.Source.SNAPSHOT, select(true, false, false, true, true))
            assertEquals(SourceSelectionPolicy.Source.ROOM, select(true, true, true, true, true))
            assertEquals(SourceSelectionPolicy.Source.FETCH, select(true, false, false, true, false))
            assertEquals(SourceSelectionPolicy.Source.ROOM, select(false, false, true, true, false))
            assertEquals(SourceSelectionPolicy.Source.ROOM, select(true, false, false, false, true))
        }
    }

    @Test fun filteredRpcKeepsGlobalShares() {
        val summary = mapCloudSummary(Json.parseToJsonElement("""{"total_ms":30001,"plays":1,"unique_songs":1,
            "daily":[{"day":"2026-12-15","ms":30001}],"hourly":[{"hour":12,"ms":30001}],
            "by_device":[{"device":"phone","ms":30001},{"device":"desktop","ms":90003}]}""").jsonObject)
        assertEquals(25, summary.percent("phone"))
        assertEquals(30001L, summary.totalPlayTimeMs)
        assertEquals(summary.totalPlayTimeMs, summary.daily.single().second)
        assertEquals(summary.totalPlayTimeMs, summary.hourly.single().second)
    }

    @Test fun isolationExpiryInvalidationAndPurge() {
        val dir = Files.createTempDirectory("stats").toFile()
        try {
            val store = StatsSnapshotStore(dir)
            val key = StatsKey("a", "2026-01-01", "2027-01-01", "UTC", null, false)
            val value = StatsSnapshot(key, 1234, RecapSummary(1, 1, 1, 1, 1),
                RecapTopKind.entries.associateWith { emptyList() }, RecapBounds(1, 1, 1))
            val epoch = store.generation()
            assertTrue(store.publish(value, epoch))
            assertEquals(value, StatsSnapshotStore(dir).read(key))
            for (other in listOf(key.copy(uid="b"), key.copy(zone="America/Managua"), key.copy(device="phone"),
                key.copy(exclude=true), key.copy(contract="2"), key.copy(from="2026-02-01"), key.copy(to="2026-11-01"))) {
                assertNull(store.read(other))
            }
            assertTrue(value.fresh(301233, false))
            assertFalse(value.fresh(301234, false))
            assertTrue(value.fresh(301234, true))
            assertFalse(value.fresh(86401234, true))
            store.invalidate()
            assertFalse(store.publish(value, epoch))
            assertEquals(0L, store.read(key)?.saved)
            store.purge()
            assertNull(store.read(key))
        } finally { dir.deleteRecursively() }
    }
}

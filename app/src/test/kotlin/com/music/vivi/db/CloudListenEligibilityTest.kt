package com.music.vivi.db

import com.music.vivi.mimusic.stats.SourceSelectionPolicy
import com.music.vivi.mimusic.stats.SourceSelectionPolicy.Source
import java.sql.DriverManager
import java.sql.Statement
import org.junit.Assert.*
import org.junit.Test

class CloudListenEligibilityTest {
    private fun fixture(test: Statement.() -> Unit) {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use {
                it.execute("CREATE TABLE song(id TEXT PRIMARY KEY, isLocal INTEGER)")
                it.execute("""CREATE TABLE event(songId TEXT, owner_user_id TEXT, is_legacy INTEGER,
                    playTime INTEGER, synced_user_id TEXT, sync_rejected_reason TEXT)""")
                it.test()
            }
        }
    }

    private fun Statement.count(sql: String) = executeQuery(sql).use { it.next(); it.getInt(1) }
    private fun Statement.blocked() = count(AUTHORIZED_BACKFILL.replace(":uid", "'A'")) == 1

    @Test fun onlyAuthorizedLegacyForCurrentOwnerBlocksCloud() = fixture {
        execute("INSERT INTO song VALUES('Ab9_x-y1234',0)")
        execute("""INSERT INTO event VALUES
            ('Ab9_x-y1234',NULL,1,40000,NULL,NULL),
            ('Ab9_x-y1234','B',1,40000,NULL,NULL),
            ('Ab9_x-y1234','A',0,40000,NULL,NULL),
            ('Ab9_x-y1234','A',1,40000,'A',NULL),
            ('Ab9_x-y1234','A',1,40000,NULL,'invalid'),
            ('Ab9_x-y1234','A',1,0,NULL,NULL)""")
        assertEquals(Source.FETCH, SourceSelectionPolicy.select(true, blocked(), false, false, false))
        assertEquals(Source.SNAPSHOT, SourceSelectionPolicy.select(true, blocked(), false, true, true))
        assertEquals(1, executeUpdate("UPDATE event SET owner_user_id='A' WHERE owner_user_id IS NULL AND $CLOUD_LISTEN"))
        assertEquals(Source.ROOM, SourceSelectionPolicy.select(true, blocked(), true, true, false))
    }

    @Test fun localFilesNeverEnterInventoryQueueOrCoverage() = fixture {
        execute("""INSERT INTO song VALUES ('content://a',0),('file://abcd',0),('abcdefghijk',1),
            ('abc.defghij',0),('short',0),('abcdefghijkl',0)""")
        execute("INSERT INTO event SELECT id,'A',1,45000,NULL,NULL FROM song")
        execute("INSERT INTO event SELECT id,NULL,1,45000,NULL,NULL FROM song")
        assertFalse(blocked())
        assertEquals(0, count("SELECT count(*) FROM event WHERE $CLOUD_LISTEN"))
        assertEquals(0, count("SELECT count(*) FROM event WHERE owner_user_id='A' AND $CLOUD_LISTEN"))
        assertEquals(0, executeUpdate("UPDATE event SET owner_user_id='A' WHERE owner_user_id IS NULL AND $CLOUD_LISTEN"))
        assertEquals(12, count("SELECT count(*) FROM event"))
    }
}

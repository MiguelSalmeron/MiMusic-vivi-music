package com.music.vivi.utils

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class BackupIntegrityTest {
    @Test fun stagedChecks() {
        BackupIntegrity.verifyCheckpoint(0, -1, -1)
        BackupIntegrity.verifyCheckpoint(0, 4, 4)
        assertTrue(runCatching { BackupIntegrity.verifyCheckpoint(1, 4, 4) }.isFailure)
        assertTrue(runCatching { BackupIntegrity.verifyCheckpoint(0, 4, 3) }.isFailure)
        for (version in 40..41) BackupIntegrity.verifyDatabase(version, "ok", false)
        assertTrue(runCatching { BackupIntegrity.verifyDatabase(42, "ok", false) }.isFailure)
        assertTrue(runCatching { BackupIntegrity.verifyDatabase(41, "corrupt", false) }.isFailure)
        assertTrue(runCatching { BackupIntegrity.verifyDatabase(41, "ok", true) }.isFailure)
    }

    @Test fun interruptedSwapRestoresOldGeneration() {
        val root = Files.createTempDirectory("restore").toFile()
        try {
            val db = root.resolve("song.db").apply { writeText("old") }
            val wal = root.resolve("song.db-wal").apply { writeText("pending") }
            val files = root.resolve("files").apply { mkdirs() }
            val ready = root.resolve("restore-ready").apply { mkdirs() }
            ready.resolve("song.db").writeText("new")
            RestoreCoordinator.swap(root, db, files)
            assertFalse(wal.exists())
            assertEquals("new", db.readText())
            root.resolve("restore-applying").apply { mkdirs() }.resolve("song.db").writeText("new")
            RestoreCoordinator.swap(root, db, files)
            assertEquals("old", db.readText())
            assertEquals("pending", wal.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun stagedForeignKeyViolationWithHealthyPages() {
        java.sql.DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use { sql ->
                sql.execute("PRAGMA foreign_keys=OFF")
                sql.execute("PRAGMA user_version=41")
                sql.execute("CREATE TABLE song(id TEXT PRIMARY KEY)")
                sql.execute("CREATE TABLE event(songId TEXT REFERENCES song(id))")
                sql.execute("INSERT INTO event VALUES ('missing')")
                val version = sql.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) }
                val integrity = sql.executeQuery("PRAGMA integrity_check").use { it.next(); it.getString(1) }
                val violations = sql.executeQuery("PRAGMA foreign_key_check").use { it.next() }
                assertEquals("ok", integrity)
                assertTrue(violations)
                assertThrows(IllegalStateException::class.java) {
                    BackupIntegrity.verifyDatabase(version, integrity, violations)
                }
            }
        }
    }
}

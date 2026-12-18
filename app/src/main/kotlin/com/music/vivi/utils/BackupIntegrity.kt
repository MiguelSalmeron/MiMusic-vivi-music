package com.music.vivi.utils

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SimpleSQLiteQuery
import com.music.vivi.artwork.ArtworkBackup
import com.music.vivi.db.InternalDatabase
import com.music.vivi.db.MusicDatabase
import com.music.vivi.viewmodels.BackupRestoreViewModel.Companion.SETTINGS_FILENAME
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking

object BackupIntegrity {
    internal fun verifyCheckpoint(busy: Int, frames: Int, copied: Int) {
        check(busy == 0 && frames == copied && frames >= -1) { "Incomplete WAL checkpoint" }
    }

    private fun checkpoint(db: MusicDatabase, mode: String) {
        db.checkpoint(SimpleSQLiteQuery("PRAGMA wal_checkpoint($mode)")).use {
            check(it.moveToFirst() && it.columnCount == 3)
            verifyCheckpoint(it.getInt(0), it.getInt(1), it.getInt(2))
        }
    }

    internal fun verifyDatabase(version: Int, integrity: String?, violations: Boolean) {
        check(version in 40..41 && integrity == "ok" && !violations) { "Invalid backup database" }
    }

    private fun validate(file: File): Int {
        check(file.isFile && file.length() > 0)
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY) {
            error("Corrupt staged database")
        }.use { db ->
            val integrity = db.rawQuery("PRAGMA integrity_check", null).use {
                if (it.moveToFirst() && it.count == 1) it.getString(0) else null
            }
            val violations = db.rawQuery("PRAGMA foreign_key_check", null).use { it.moveToFirst() }
            val version = db.rawQuery("PRAGMA user_version", null).use { check(it.moveToFirst()); it.getInt(0) }
            verifyDatabase(version, integrity, violations)
            version
        }
    }

    @Synchronized fun snapshot(db: MusicDatabase, target: File) {
        val connection = db.openHelper.writableDatabase
        val source = File(checkNotNull(connection.path))
        checkpoint(db, "FULL")
        checkpoint(db, "TRUNCATE")
        connection.beginTransactionNonExclusive()
        try {
            check(File(source.path + "-wal").length() == 0L) { "Concurrent WAL writer" }
            source.copyTo(target, overwrite = true)
            connection.setTransactionSuccessful()
        } finally {
            connection.endTransaction()
        }
        check(validate(target) == 41)
    }

    fun export(context: Context, db: MusicDatabase, target: File) {
        val copy = File.createTempFile("backup-", ".db", context.cacheDir)
        try {
            snapshot(db, copy)
            ZipOutputStream(target.outputStream().buffered()).use { zip ->
                val settings = context.filesDir.resolve("datastore/$SETTINGS_FILENAME")
                if (settings.isFile) {
                    zip.putNextEntry(ZipEntry(SETTINGS_FILENAME))
                    settings.inputStream().buffered().use { runBlocking { AutoBackupHelper.sanitizePreferences(it, zip) } }
                    zip.closeEntry()
                }
                zip.putNextEntry(ZipEntry(InternalDatabase.DB_NAME))
                copy.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                ArtworkBackup.write(context, zip)
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            copy.delete()
        }
    }

    fun stage(context: Context, input: InputStream, stage: File) {
        val tempName = "restore-${java.util.UUID.randomUUID()}.db"
        val temp = context.getDatabasePath(tempName)
        temp.parentFile?.mkdirs()
        try {
            val seen = mutableSetOf<String>()
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    check(seen.add(entry.name))
                    when (entry.name) {
                        InternalDatabase.DB_NAME -> temp.outputStream().use { zip.copyTo(it) }
                        SETTINGS_FILENAME -> stage.resolve(SETTINGS_FILENAME).outputStream().use {
                            runBlocking { AutoBackupHelper.sanitizePreferences(zip, it) }
                        }
                        else -> if (!entry.isDirectory && entry.name.startsWith(ArtworkBackup.PREFIX)) {
                            check(ArtworkBackup.restore(context, entry.name, zip, stage))
                        }
                    }
                    zip.closeEntry()
                }
            }
            validate(temp)
            val room = InternalDatabase.buildBuilder(context, useBoundedPools = false, name = tempName).build()
            try {
                snapshot(MusicDatabase(room), stage.resolve(InternalDatabase.DB_NAME))
            } finally {
                room.close()
            }
        } finally {
            context.deleteDatabase(tempName)
        }
    }
}

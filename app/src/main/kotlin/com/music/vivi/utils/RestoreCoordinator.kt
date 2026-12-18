package com.music.vivi.utils

import android.content.Context
import com.music.vivi.db.InternalDatabase
import com.music.vivi.playback.MusicService.Companion.PERSISTENT_QUEUE_FILE
import com.music.vivi.viewmodels.BackupRestoreViewModel.Companion.SETTINGS_FILENAME
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

object RestoreCoordinator {
    private const val DB = InternalDatabase.DB_NAME

    fun publish(context: Context, stage: File) {
        check(stage.resolve(DB).isFile)
        Files.move(stage.toPath(), context.noBackupFilesDir.resolve("restore-ready").toPath(), ATOMIC_MOVE)
    }

    internal fun swap(root: File, db: File, files: File) {
        val ready = root.resolve("restore-ready")
        val applying = root.resolve("restore-applying")
        val previous = root.resolve("restore-previous")
        val rollback = applying.exists()
        if (!rollback && !ready.exists()) return
        val stage = if (rollback) applying else ready
        check(stage.resolve(DB).isFile)
        val targets = mutableMapOf(DB to db, "queue" to files.resolve(PERSISTENT_QUEUE_FILE))
        for (suffix in listOf("-wal", "-shm", "-journal")) targets[DB + suffix] = File(db.path + suffix)
        if (stage.resolve(SETTINGS_FILENAME).isFile) targets[SETTINGS_FILENAME] = files.resolve("datastore/$SETTINGS_FILENAME")
        stage.resolve("artwork/user").walkTopDown().filter(File::isFile).forEach {
            val name = it.relativeTo(stage).path
            targets[name] = files.resolve(name)
        }
        if (!rollback) {
            check(previous.deleteRecursively())
            for ((key, target) in targets) if (target.isFile) target.copyTo(previous.resolve(key))
            Files.move(ready.toPath(), applying.toPath(), ATOMIC_MOVE)
        }
        for ((key, target) in targets) {
            val source = (if (rollback) previous else applying).resolve(key)
            if (source.exists()) {
                target.parentFile?.mkdirs()
                val tmp = File(target.path + ".restore")
                source.copyTo(tmp, overwrite = true)
                Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } else check(!target.exists() || target.delete())
        }
        val done = root.resolve("restore-done")
        check(done.deleteRecursively())
        Files.move(applying.toPath(), done.toPath(), ATOMIC_MOVE)
        done.deleteRecursively()
    }

    fun recoverBeforeOpen(context: Context) =
        swap(context.noBackupFilesDir, context.getDatabasePath(DB), context.filesDir)
}

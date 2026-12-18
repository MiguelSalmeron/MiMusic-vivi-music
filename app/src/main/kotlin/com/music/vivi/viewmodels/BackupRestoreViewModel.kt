/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.viewmodels

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import com.music.vivi.utils.BackupIntegrity
import com.music.vivi.utils.RestoreCoordinator
import com.music.vivi.mimusic.MimusicListenSyncWorker
import androidx.lifecycle.ViewModel
import com.music.vivi.MainActivity
import com.music.vivi.R
import com.music.vivi.db.MusicDatabase
import com.music.vivi.db.entities.ArtistEntity
import com.music.vivi.db.entities.Song
import com.music.vivi.db.entities.SongEntity
import com.music.vivi.extensions.div
import com.music.vivi.mimusic.MimusicListenBackfill
import com.music.vivi.mimusic.MimusicPresence
import com.music.vivi.mimusic.MimusicSync
import com.music.vivi.playback.MusicService
import com.music.vivi.utils.reportException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import kotlin.system.exitProcess

data class CsvImportState(
    val previewRows: List<List<String>> = emptyList(),
    val artistColumnIndex: Int = 0,
    val titleColumnIndex: Int = 1,
    val urlColumnIndex: Int = -1,
    val hasHeader: Boolean = true,
)

data class ConvertedSongLog(
    val title: String,
    val artists: String,
)

@HiltViewModel
class BackupRestoreViewModel @Inject constructor(
    val database: MusicDatabase,
) : ViewModel() {
    fun backup(context: Context, uri: Uri) = viewModelScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val tmp = File.createTempFile("manual-", ".backup", context.cacheDir)
                try {
                    BackupIntegrity.export(context, database, tmp)
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                        tmp.inputStream().use { it.copyTo(output) }
                    }
                } finally {
                    tmp.delete()
                }
            }
        }
        result.exceptionOrNull()?.let { reportException(it) }
        Toast.makeText(context, if (result.isSuccess) R.string.backup_create_success else R.string.backup_create_failed, Toast.LENGTH_SHORT).show()
    }

    data class Request(val uri: Uri? = null, val file: File? = null)
    val requestedRestore = kotlinx.coroutines.flow.MutableStateFlow<Request?>(null)
    private var restoring = false

    fun restore(context: Context, uri: Uri) { requestedRestore.value = Request(uri = uri) }
    fun restoreFromFile(context: Context, file: File) { requestedRestore.value = Request(file = file) }

    fun confirmRestore(context: Context, request: Request, count: Long, duration: Long, stop: () -> Unit) {
        if (restoring) return
        restoring = true
        requestedRestore.value = null
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val stage = java.nio.file.Files.createTempDirectory(context.noBackupFilesDir.toPath(), "staging-").toFile()
                    try {
                        val input = request.file?.inputStream() ?: context.contentResolver.openInputStream(checkNotNull(request.uri))
                        checkNotNull(input).use { BackupIntegrity.stage(context, it, stage) }
                        withContext(Dispatchers.Main) {
                            stop()
                            MimusicSync.stopSessionTicker()
                            MimusicPresence.stopRealtime()
                            MimusicPresence.setPauseHandler(null)
                            context.stopService(Intent(context, MusicService::class.java))
                        }
                        MimusicListenSyncWorker.suspendForRestore(context)
                        MimusicSync.awaitCaptures()
                        val now = database.listenInventory(null).first()
                        check(now.atRisk == count && now.riskMs == duration)
                        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        val restart = android.app.PendingIntent.getActivity(context, 87, intent,
                            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_CANCEL_CURRENT)
                        val alarm = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
                        alarm.set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 1000L, restart)
                        RestoreCoordinator.publish(context, stage)
                        try { database.close() } finally { exitProcess(0) }
                    } finally {
                        stage.deleteRecursively()
                    }
                }
            } catch (e: Exception) {
                restoring = false
                MimusicListenSyncWorker.restoring = false
                MimusicListenSyncWorker.enqueue(context)
                reportException(e)
                Toast.makeText(context, R.string.restore_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun previewCsvFile(context: Context, uri: Uri): CsvImportState {
        val previewRows = mutableListOf<List<String>>()
        val csvState: CsvImportState
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val lines = stream.bufferedReader().readLines()
                val rowsToPreview = lines.take(6).map { parseCsvLine(it) }
                previewRows.addAll(rowsToPreview)

                val hasHeader = lines.isNotEmpty() && lines[0].contains(",")
                csvState = CsvImportState(
                    previewRows = previewRows,
                    hasHeader = hasHeader,
                )
                return csvState
            }
        }.onFailure {
            reportException(it)
            Toast.makeText(context, "Failed to preview CSV file", Toast.LENGTH_SHORT).show()
        }
        return CsvImportState()
    }

    fun importPlaylistFromCsv(
        context: Context,
        uri: Uri,
        columnMapping: CsvImportState,
        onProgress: (Int) -> Unit = {},
        onLogUpdate: (List<ConvertedSongLog>) -> Unit = {},
    ): ArrayList<Song> {
        val songs = arrayListOf<Song>()
        val recentLogs = mutableListOf<ConvertedSongLog>()

        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val lines = stream.bufferedReader().readLines()
                val startIndex = if (columnMapping.hasHeader) 1 else 0
                val totalLines = lines.size - startIndex

                lines.drop(startIndex).forEachIndexed { index, line ->
                    val parts = parseCsvLine(line)

                    if (parts.isNotEmpty()) {
                        if (columnMapping.artistColumnIndex < parts.size && columnMapping.titleColumnIndex < parts.size) {
                            val title = parts[columnMapping.titleColumnIndex].trim()
                            val artistStr = parts[columnMapping.artistColumnIndex].trim()
                            val url = if (columnMapping.urlColumnIndex >= 0 && columnMapping.urlColumnIndex < parts.size) {
                                parts[columnMapping.urlColumnIndex].trim()
                            } else {
                                ""
                            }

                            if (title.isNotEmpty() && artistStr.isNotEmpty()) {
                                val artists = artistStr.split(";", ",").map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .map { ArtistEntity(id = "", name = it) }

                                val mockSong = Song(
                                    song = SongEntity(
                                        id = "",
                                        title = title,
                                    ),
                                    artists = artists,
                                )
                                songs.add(mockSong)

                                // Update log with last 3 songs
                                val logEntry = ConvertedSongLog(
                                    title = title,
                                    artists = artists.joinToString(", ") { it.name },
                                )
                                recentLogs.add(0, logEntry)
                                if (recentLogs.size > 3) {
                                    recentLogs.removeAt(recentLogs.size - 1)
                                }
                                onLogUpdate(recentLogs.toList())
                            }
                        }
                    }

                    // Update progress
                    val progress = ((index + 1) * 100) / totalLines
                    onProgress(progress.coerceIn(0, 99))
                }
            }
        }.onFailure {
            reportException(it)
            Timber.tag("CSV_IMPORT").e(it, "CSV import failed")
            Toast.makeText(
                context,
                "Failed to import CSV file",
                Toast.LENGTH_SHORT
            ).show()
        }

        if (songs.isEmpty()) {
            Toast.makeText(
                context,
                "No songs found. Invalid file, or perhaps no song matches were found.",
                Toast.LENGTH_SHORT
            ).show()
        }
        return songs
    }

    fun importPlaylistFromCsv(context: Context, uri: Uri): ArrayList<Song> {
        // Legacy method for compatibility
        return importPlaylistFromCsv(context, uri, CsvImportState())
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        var current = StringBuilder()
        var inQuotes = false

        for (char in line) {
            when {
                char == '"' -> inQuotes = !inQuotes
                char == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current = StringBuilder()
                }
                else -> current.append(char)
            }
        }
        result.add(current.toString())
        return result.map { it.trim().trim('"') }
    }

    fun loadM3UOnline(
        context: Context,
        uri: Uri,
    ): ArrayList<Song> {
        val songs = ArrayList<Song>()

        runCatching {
            context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
                val lines = stream.bufferedReader().readLines()
                if (lines.first().startsWith("#EXTM3U")) {
                    lines.forEachIndexed { _, rawLine ->
                        if (rawLine.startsWith("#EXTINF:")) {
                            // maybe later write this to be more efficient
                            val artists =
                                rawLine.substringAfter("#EXTINF:").substringAfter(',').substringBefore(" - ").split(';')
                            val title = rawLine.substringAfter("#EXTINF:").substringAfter(',').substringAfter(" - ")

                            val mockSong = Song(
                                song = SongEntity(
                                    id = "",
                                    title = title,
                                ),
                                artists = artists.map { ArtistEntity("", it) },
                            )
                            songs.add(mockSong)

                        }
                    }
                }
            }
        }

        if (songs.isEmpty()) {
            Toast.makeText(
                context,
                "No songs found. Invalid file, or perhaps no song matches were found.",
                Toast.LENGTH_SHORT
            ).show()
        }
        return songs
    }

    companion object {
        const val SETTINGS_FILENAME = "settings.preferences_pb"

        internal fun deleteSqliteSidecars(dbFile: File) {
            listOf("-wal", "-shm", "-journal").forEach { suffix ->
                val sidecar = File("${dbFile.path}$suffix")
                if (sidecar.exists() && !sidecar.delete()) {
                    Timber.tag("RESTORE").w("Could not delete SQLite sidecar: %s", sidecar.name)
                }
            }
        }
    }
}

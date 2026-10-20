package com.music.vivi.vivimusic.updater.downloadmanager

import android.content.Context
import android.os.Environment
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.music.vivi.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import java.util.zip.ZipFile
import com.music.vivi.constants.AutoBackupEnabledKey
import com.music.vivi.constants.AutoBackupBeforeUpdateKey
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get
import com.music.vivi.utils.AutoBackupHelper
import timber.log.Timber

class UpdateDownloadWorker(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val apkUrl = inputData.getString("apk_url") ?: return@withContext Result.failure()
        val version = inputData.getString("version") ?: "unknown"
        val fileSize = inputData.getString("file_size") ?: ""
        setForeground(DownloadNotificationManager.foregroundInfo(context, version, fileSize))

        if (runAttemptCount == 0) {
            try {
                val autoBackupEnabled = context.dataStore[AutoBackupEnabledKey] ?: true
                val backupBeforeUpdate = context.dataStore[AutoBackupBeforeUpdateKey] ?: true
                if (autoBackupEnabled && backupBeforeUpdate) {
                    Timber.tag("UpdateDownloadWorker").d("Auto backup enabled. Creating backup before update.")
                    AutoBackupHelper.performBackup(context, "before_update")
                }
            } catch (e: Exception) {
                Timber.tag("UpdateDownloadWorker").e(e, "Failed to perform auto backup before update")
            }
        }

        DownloadNotificationManager.showDownloadStarting(version, fileSize)

        try {
            val url = URL(apkUrl)
            val downloadDir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "vivi_updates",
            ).apply(File::mkdirs)
            val isZip = apkUrl.contains("nightly.link") || apkUrl.endsWith(".zip")
            val downloadId = Integer.toUnsignedString(apkUrl.hashCode(), 16)
            val partialFile = File(
                downloadDir,
                if (isZip) "vivi_$downloadId.zip.part" else "vivi_$downloadId.apk.part",
            )
            downloadDir.listFiles()
                ?.filter { it.isFile && it.extension == "part" && it != partialFile }
                ?.forEach(File::delete)
            var existingBytes = partialFile.takeIf(File::isFile)?.length() ?: 0L
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                if (existingBytes > 0) connection.setRequestProperty("Range", "bytes=$existingBytes-")
                connection.connect()

                val responseCode = connection.responseCode
                if (responseCode == 416 && existingBytes > 0) {
                    partialFile.delete()
                    return@withContext retryOrFail(
                        version,
                        context.getString(R.string.server_error, responseCode.toString()),
                    )
                }
                if (responseCode !in setOf(HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL)) {
                    return@withContext retryOrFail(
                        version,
                        context.getString(R.string.server_error, responseCode.toString()),
                        responseCode == 408 || responseCode == 429 || responseCode >= 500,
                    )
                }

                if (responseCode == HttpURLConnection.HTTP_OK && existingBytes > 0) {
                    partialFile.delete()
                    existingBytes = 0
                }
                if (responseCode == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0) {
                    val rangeStart = connection.getHeaderField("Content-Range")
                        ?.let { CONTENT_RANGE.find(it)?.groupValues?.getOrNull(1)?.toLongOrNull() }
                    if (rangeStart != existingBytes) {
                        partialFile.delete()
                        return@withContext retryOrFail(version, "Invalid partial response")
                    }
                }

                val responseLength = connection.contentLengthLong
                val fileLength = if (responseLength > 0) responseLength + existingBytes else -1
                if (fileLength > MAX_DOWNLOAD_BYTES) throw IOException("Update file too large")

                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var totalBytesRead = existingBytes
                connection.inputStream.use { inputStream ->
                    FileOutputStream(partialFile, existingBytes > 0).use { outputStream ->
                        while (true) {
                            if (isStopped) return@withContext Result.retry()
                            val bytesRead = inputStream.read(buffer)
                            if (bytesRead < 0) break
                            totalBytesRead += bytesRead
                            if (totalBytesRead > MAX_DOWNLOAD_BYTES) throw IOException("Update file too large")
                            outputStream.write(buffer, 0, bytesRead)

                            if (fileLength > 0) {
                                val progress = (totalBytesRead.toFloat() / fileLength.toFloat() * 100)
                                    .toInt()
                                    .coerceIn(0, 100)
                                DownloadNotificationManager.updateDownloadProgress(progress, version)
                                setProgress(workDataOf("progress" to progress.toFloat() / 100f))
                            }
                        }
                        outputStream.flush()
                    }
                }
            } finally {
                connection.disconnect()
            }

            val finalFile = if (isZip) {
                val targetApkFile = File(downloadDir, "vivi.apk")
                var extracted = false
                try {
                    ZipInputStream(partialFile.inputStream()).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory && entry.name.endsWith(".apk")) {
                                FileOutputStream(targetApkFile).use { fos ->
                                    copyLimited(zis, fos)
                                }
                                extracted = true
                                break
                            }
                            entry = zis.nextEntry
                        }
                    }
                } catch (e: Exception) {
                    throw IOException(e.message ?: "Failed to extract zip file", e)
                } finally {
                    partialFile.delete()
                }
                if (!extracted) {
                    throw IOException("Could not find APK in zip")
                }
                targetApkFile
            } else {
                val targetApkFile = File(downloadDir, "vivi.apk")
                if (targetApkFile.exists()) targetApkFile.delete()
                if (!partialFile.renameTo(targetApkFile)) {
                    partialFile.copyTo(targetApkFile, overwrite = true)
                    partialFile.delete()
                }
                targetApkFile
            }

            if (!isValidApk(finalFile)) {
                finalFile.delete()
                throw IOException("Downloaded APK is invalid")
            }

            if (version.startsWith("nightly-r")) {
                val runNumberString = version.removePrefix("nightly-r")
                val runNumber = runNumberString.toIntOrNull()
                if (runNumber != null) {
                    val sharedPreferences = context.getSharedPreferences("update_settings", Context.MODE_PRIVATE)
                    sharedPreferences.edit().putInt("last_installed_nightly_run", runNumber).apply()
                }
            }

            DownloadNotificationManager.showDownloadComplete(version, finalFile.absolutePath)

            Result.success(workDataOf("file_path" to finalFile.absolutePath))
        } catch (e: Exception) {
            if (isStopped) Result.retry()
            else retryOrFail(version, e.message ?: context.getString(R.string.download_failed))
        }
    }

    private fun retryOrFail(version: String, message: String, retryable: Boolean = true): Result {
        if (retryable && runAttemptCount < MAX_RETRIES) return Result.retry()
        DownloadNotificationManager.showDownloadFailed(version, message)
        return Result.failure()
    }

    private fun copyLimited(input: ZipInputStream, output: FileOutputStream) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_DOWNLOAD_BYTES) throw IOException("Extracted APK too large")
            output.write(buffer, 0, read)
        }
    }

    private fun isValidApk(file: File): Boolean = runCatching {
        file.isFile && file.length() > 0 && ZipFile(file).use {
            it.getEntry("AndroidManifest.xml") != null
        }
    }.getOrDefault(false)

    private companion object {
        const val MAX_RETRIES = 5
        const val MAX_DOWNLOAD_BYTES = 1024L * 1024 * 1024
        val CONTENT_RANGE = Regex("bytes\\s+(\\d+)-\\d+/(?:\\d+|\\*)", RegexOption.IGNORE_CASE)
    }
}

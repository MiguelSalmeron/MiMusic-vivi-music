package com.music.vivi.mimusic.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object BetaUpdateInstaller {
    private const val TAG = "MIMUSIC"
    private const val APK_FILE = "mimusic-beta.apk"

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .build()

    suspend fun downloadAndInstall(context: Context, asset: BetaApkAsset): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val out = File(context.cacheDir, APK_FILE)
                if (out.exists()) out.delete()

                val req = Request.Builder()
                    .url(asset.downloadUrl)
                    .header("User-Agent", "MIMUSIC-Android-Updater")
                    .get()
                    .build()
                http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("download ${res.code}")
                    val body = res.body ?: error("empty body")
                    out.outputStream().use { dest -> body.byteStream().copyTo(dest) }
                }

                val digest = asset.digest
                if (digest.isNullOrBlank()) {
                    Timber.tag(TAG).i("sin digest")
                } else {
                    val expected = normalizeSha256(digest) ?: error("digest inválido")
                    val actual = sha256Hex(out)
                    if (!expected.equals(actual, ignoreCase = true)) {
                        out.delete()
                        error("digest no coincide")
                    }
                }

                withContext(Dispatchers.Main) {
                    promptInstall(context, out)
                }
            }
        }

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openUnknownSourcesSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun promptInstall(context: Context, apk: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            openUnknownSourcesSettings(context)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun normalizeSha256(digest: String): String? {
        val t = digest.trim()
        val hex = when {
            t.startsWith("sha256:", ignoreCase = true) -> t.substringAfter(':')
            t.matches(Regex("[0-9a-fA-F]{64}")) -> t
            else -> return null
        }
        return hex.lowercase().takeIf { it.length == 64 }
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { b -> "%02x".format(b) }
    }
}

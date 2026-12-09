package com.music.vivi.ui.utils

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import com.music.vivi.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal suspend fun shareBitmapAsPng(context: Context, bitmap: Bitmap, filePrefix: String) {
    val uri = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "images").apply { mkdirs() }
        val file = File.createTempFile("mimusic-$filePrefix-", ".png", directory)
        try {
            file.outputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
            FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }

    withContext(Dispatchers.Main.immediate) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(filePrefix, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, context.getString(R.string.share))
        if (context !is Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}

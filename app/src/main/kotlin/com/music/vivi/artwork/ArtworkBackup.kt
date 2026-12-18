package com.music.vivi.artwork

import android.content.Context
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ArtworkBackup {
    const val PREFIX = "artwork/user/"

    fun write(context: Context, output: ZipOutputStream) {
        val root = context.filesDir.resolve("artwork/user")
        if (!root.isDirectory) return
        root.walkTopDown().filter(File::isFile).forEach { file ->
            val relative = file.relativeTo(root).invariantSeparatorsPath
            output.putNextEntry(ZipEntry("$PREFIX$relative"))
            file.inputStream().buffered().use { it.copyTo(output) }
            output.closeEntry()
        }
    }

    fun restore(context: Context, entryName: String, input: InputStream, base: File = context.filesDir): Boolean {
        if (!entryName.startsWith(PREFIX)) return false
        val relative = entryName.removePrefix(PREFIX)
        if (!USER_ARTWORK_PATH.matches(relative)) return false
        val root = base.resolve("artwork/user").apply(File::mkdirs)
        val target = root.resolve(relative)
        val rootPath = root.canonicalFile.toPath()
        val targetPath = target.canonicalFile.toPath()
        if (!targetPath.startsWith(rootPath)) return false
        target.parentFile?.mkdirs()
        val temp = File.createTempFile("restore-", ".tmp", root)
        return try {
            temp.outputStream().buffered().use { output -> copyLimited(input, output) }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Invalid artwork data")
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            temp.delete()
        }
    }

    private fun copyLimited(input: InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_USER_BYTES) throw IOException("Artwork too large")
            output.write(buffer, 0, read)
        }
    }

    private val USER_ARTWORK_PATH = Regex("playlist/[0-9a-f]{64}\\.img")
    private const val MAX_USER_BYTES = 16L * 1024 * 1024
}

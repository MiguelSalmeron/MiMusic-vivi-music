package com.music.vivi.artwork

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import coil3.map.Mapper
import coil3.request.Options
import java.io.File

class ArtworkFileStore(
    private val context: Context,
) {
    val rootDir: File = context.filesDir.resolve("artwork")
    val remoteDir: File = rootDir.resolve("remote")
    val userDir: File = rootDir.resolve("user")
    val tempDir: File = rootDir.resolve("tmp")

    init {
        remoteDir.mkdirs()
        userDir.mkdirs()
        tempDir.mkdirs()
    }

    fun remoteFile(resourceKey: String): File {
        val safeKey = resourceKey.takeIf(RESOURCE_KEY::matches)
            ?: ArtworkUrlNormalizer.resourceKey("resource:$resourceKey")
        return remoteDir.resolve("$safeKey.img")
    }

    fun remoteFileForUrl(url: String): File = remoteFile(ArtworkUrlNormalizer.resourceKey(url))

    fun resolveRemote(url: String): File? {
        if (!ArtworkUrlNormalizer.isRemote(url)) return null
        val file = remoteFileForUrl(url).takeIf(File::isFile) ?: return null
        val now = System.currentTimeMillis()
        if (now - file.lastModified() > ACCESS_TOUCH_INTERVAL_MS) file.setLastModified(now)
        return file
    }

    fun userPlaylistFile(playlistId: String): File =
        userDir.resolve("playlist").apply(File::mkdirs)
            .resolve("${ArtworkUrlNormalizer.resourceKey(playlistId)}.img")

    fun storedFile(relativePath: String): File? = runCatching {
        val root = rootDir.canonicalFile
        root.resolve(relativePath).canonicalFile.takeIf { it.toPath().startsWith(root.toPath()) }
    }.getOrNull()

    fun contentUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)

    fun resolveUri(sourceUrl: String?): Uri? = sourceUrl?.let { url ->
        resolveRemote(url)?.let(::contentUri) ?: Uri.parse(url)
    }

    private companion object {
        const val ACCESS_TOUCH_INTERVAL_MS = 6L * 60 * 60 * 1000
        val RESOURCE_KEY = Regex("[0-9a-f]{64}")
    }
}

class OfflineArtworkStringMapper(
    private val store: ArtworkFileStore,
) : Mapper<String, File> {
    override fun map(data: String, options: Options): File? = store.resolveRemote(data)
}

class OfflineArtworkUriMapper(
    private val store: ArtworkFileStore,
) : Mapper<coil3.Uri, File> {
    override fun map(data: coil3.Uri, options: Options): File? = store.resolveRemote(data.toString())
}

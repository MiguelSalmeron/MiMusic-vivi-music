package com.music.vivi.mimusic.stats

import com.music.vivi.ui.screens.wrapped.RecapTopKind
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class StatsSnapshotStore(private val root: File) {
    private var epoch = 0L
    @Synchronized fun generation() = epoch
    private fun file(key: StatsKey): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(Json.encodeToString(key).toByteArray())
        return root.resolve(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(hash))
    }
    @Synchronized fun read(key: StatsKey): StatsSnapshot? {
        val file = file(key)
        if (!file.isFile) return null
        return runCatching { Json.decodeFromString<StatsSnapshot>(file.readText()) }.getOrNull()
            ?.takeIf { it.key == key && it.rankings.keys.containsAll(RecapTopKind.entries) }
            ?.let { if (file.lastModified() == 0L) it.copy(saved = 0) else it }
    }
    @Synchronized fun lastBounds(uid: String, exclude: Boolean): com.music.vivi.ui.screens.wrapped.RecapBounds? =
        root.listFiles().orEmpty().sortedByDescending { it.lastModified() }.firstNotNullOfOrNull { file ->
            runCatching { Json.decodeFromString<StatsSnapshot>(file.readText()) }.getOrNull()
                ?.takeIf { it.key.uid == uid && it.key.device == null && it.key.exclude == exclude && it.key.contract == "1.1" }
                ?.bounds
        }

    @Synchronized fun publish(value: StatsSnapshot, generation: Long): Boolean {
        if (generation != epoch) return false
        root.mkdirs()
        val tmp = File.createTempFile("snapshot", ".part", root)
        try {
            tmp.writeText(Json.encodeToString(value))
            Files.move(tmp.toPath(), file(value.key).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            return true
        } finally { tmp.delete() }
    }
    @Synchronized fun invalidate() {
        epoch++
        root.listFiles()?.forEach { it.setLastModified(0) }
    }
    @Synchronized fun purge() {
        epoch++
        root.deleteRecursively()
    }
}

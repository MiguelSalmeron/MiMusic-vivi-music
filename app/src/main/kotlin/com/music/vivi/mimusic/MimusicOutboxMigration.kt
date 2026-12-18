package com.music.vivi.mimusic

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

internal class MimusicOutboxMigration(private val original: File, private val root: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val drainMutex = Mutex()
    private fun key(uid: String) = UUID.nameUUIDFromBytes(uid.toByteArray()).toString()
    private fun session(uid: String) = root.resolve("resume-${key(uid)}.json")
    private fun pending(uid: String) = root.resolve("drain-${key(uid)}.json")
    private fun write(file: File, text: String) {
        root.mkdirs()
        val tmp = File.createTempFile("pending", ".part", root)
        try {
            FileOutputStream(tmp).use {
                it.write(text.toByteArray())
                it.fd.sync()
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    @Synchronized fun readSession(uid: String): MimusicCloud.PendingSession? =
        session(uid).takeIf(File::exists)?.let { json.decodeFromString<MimusicCloud.PendingSession>(it.readText()) }

    @Synchronized fun preserve(uid: String, value: MimusicCloud.PendingSession) {
        if ((readSession(uid)?.clientUpdatedAtMs ?: Long.MIN_VALUE) <= value.clientUpdatedAtMs) {
            write(session(uid), json.encodeToString(value))
        }
    }

    @Synchronized fun acknowledged(uid: String, value: MimusicCloud.PendingSession) {
        if ((readSession(uid)?.clientUpdatedAtMs ?: Long.MAX_VALUE) <= value.clientUpdatedAtMs) {
            session(uid).delete()
        }
    }

    fun archived() = root.listFiles()?.any { it.name.startsWith("archive-") } == true

    private fun archive(file: File) {
        root.mkdirs()
        Files.move(file.toPath(), root.resolve("archive-${UUID.randomUUID()}.json").toPath(), StandardCopyOption.ATOMIC_MOVE)
        timber.log.Timber.tag("MIMUSIC").w("Legacy queue archived for manual recovery")
    }

    @Synchronized fun prepare(owner: String?, device: String?) {
        for (file in listOf(original, File(original.path + ".tmp"))) {
            if (!file.exists()) continue
            if (owner == null) {
                archive(file)
                continue
            }
            val data = runCatching { json.parseToJsonElement(file.readText()).jsonObject }.getOrNull()
            if (data == null || data.keys.any { it != "session" && it != "events" }) {
                archive(file)
                continue
            }
            val saved = runCatching {
                data["session"]?.takeUnless { it is JsonNull }?.let { json.decodeFromJsonElement<MimusicCloud.PendingSession>(it) }
            }
            if (saved.isFailure) {
                archive(file)
                continue
            }
            saved.getOrNull()?.let { preserve(owner, it) }
            val drafts = runCatching {
                data["events"]?.let { json.decodeFromJsonElement<List<MimusicCloud.ListenEventDraft>>(it) }.orEmpty()
            }.getOrNull()
            if (drafts == null || drafts.any {
                    it.playedMs <= 0 || (it.deviceId != null && it.deviceId != device) ||
                        runCatching { UUID.fromString(it.id).toString() }.getOrNull() != it.id
                }) {
                archive(file)
                continue
            }
            if (drafts.isNotEmpty()) {
                val combined = (readDrafts(owner) + drafts).distinct()
                write(pending(owner), json.encodeToString(combined))
                Files.move(file.toPath(), root.resolve("source-${key(owner)}-${UUID.randomUUID()}.json").toPath(), StandardCopyOption.ATOMIC_MOVE)
            } else check(file.delete())
        }
    }

    fun readDrafts(uid: String): List<MimusicCloud.ListenEventDraft> =
        pending(uid).takeIf(File::exists)?.let { json.decodeFromString<List<MimusicCloud.ListenEventDraft>>(it.readText()) } ?: emptyList()

    suspend fun drain(uid: String, local: (String) -> Boolean = { false }, send: suspend (List<MimusicCloud.ListenUpload>) -> MimusicCloud.IngestReceipt) = drainMutex.withLock {
        val (excluded, eligible) = readDrafts(uid).partition {
            !Regex("[A-Za-z0-9_-]{11}").matches(it.videoId) || local(it.videoId)
        }
        var remaining = eligible
        if (excluded.isNotEmpty()) {
            write(root.resolve("archive-${key(uid)}-${UUID.randomUUID()}.json"), json.encodeToString(excluded))
            if (remaining.isEmpty()) check(pending(uid).delete())
            else write(pending(uid), json.encodeToString(remaining))
        }
        while (remaining.isNotEmpty()) {
            val batch = remaining.take(500).map { MimusicCloud.ListenUpload(it, true) }
            val result = send(batch)
            check(result.results.size == batch.size)
            val rejected = mutableSetOf<String>()
            val acknowledged = mutableSetOf<String>()
            val retry = ListenDelivery.apply(result) { id, reason ->
                if (reason != null) rejected.add(id)
                acknowledged.add(id)
            }
            if (rejected.isNotEmpty()) {
                write(root.resolve("archive-${key(uid)}-${UUID.randomUUID()}.json"),
                    json.encodeToString(batch.filter { it.draft.id in rejected }.map { it.draft }))
            }
            remaining = remaining.take(batch.size).filterNot { it.id in acknowledged } + remaining.drop(batch.size)
            if (remaining.isEmpty()) check(pending(uid).delete())
            else write(pending(uid), json.encodeToString(remaining))
            check(!retry) { "Legacy receipt pending" }
        }
        root.listFiles()?.filter { it.name.startsWith("source-${key(uid)}-") }?.forEach { check(it.delete()) }
        Unit
    }
}

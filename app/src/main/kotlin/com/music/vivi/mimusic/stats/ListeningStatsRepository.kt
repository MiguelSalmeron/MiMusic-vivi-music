package com.music.vivi.mimusic.stats

import android.content.Context
import com.music.vivi.mimusic.*
import com.music.vivi.ui.screens.wrapped.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ListeningStatsRepository(context: Context, private val provider: () -> MimusicCloud) {
    private val app = context.applicationContext
    private val store = MimusicSync.snapshotStore(app)
    private val locks = Array(8) { Mutex() }
    private var owner = provider().accountId()
    @Synchronized fun invalidate() {
        val uid = provider().accountId()
        if (uid == null || owner != uid) store.purge()
        owner = uid
    }
    init {
        if (owner == null) store.purge()
        MimusicSync.addRecapInvalidationListener { invalidate() }
    }

    suspend fun bounds(exclude: Boolean): RecapBounds? = withContext(Dispatchers.IO) {
        val uid = provider().accountId() ?: return@withContext null
        if (pendingLegacy(uid)) return@withContext null
        val remote = withTimeoutOrNull(5000L) { CloudRecapDataSource(provider(), exclude = exclude).bounds() }
        if (uid != provider().accountId()) null else remote ?: store.lastBounds(uid, exclude)
    }

    suspend fun pendingLegacy(uid: String) = withContext(Dispatchers.IO) {
        MimusicListenBackfill.database(app).openHelper.readableDatabase.query(
            "SELECT 1 FROM event WHERE is_legacy=1 AND playTime>0 AND synced_user_id IS NULL AND sync_rejected_reason IS NULL AND (owner_user_id IS NULL OR owner_user_id=?) LIMIT 1",
            arrayOf(uid),
        ).use { it.moveToFirst() }
    }

    suspend fun snapshot(period: RecapPeriod, exclude: Boolean, device: String?, cachedOnly: Boolean = false): StatsSnapshot? =
        withContext(Dispatchers.IO) {
            val uid = provider().accountId() ?: return@withContext null
            val range = period.cloudRange()
            val key = StatsKey(uid, range.from, range.to, range.tz, device, exclude)
            val generation = store.generation()
            val cached = store.read(key)
            val policy = SourceSelectionPolicy.select(true, pendingLegacy(uid),
                cached?.fresh(System.currentTimeMillis(), period.closedForStats()) == true, cached != null, cachedOnly)
            if (provider().accountId() != uid) return@withContext null
            when (policy) {
                SourceSelectionPolicy.Source.ROOM -> null
                SourceSelectionPolicy.Source.SNAPSHOT -> cached
                SourceSelectionPolicy.Source.FETCH -> locks[key.hashCode() and 7].withLock {
                    if (provider().accountId() != uid || generation != store.generation()) return@withLock null
                    store.read(key)?.takeIf { it.fresh(System.currentTimeMillis(), period.closedForStats()) }?.let { return@withLock it }
                    val remote = CloudRecapDataSource(provider(), device, exclude)
                    val result = try {
                        withTimeoutOrNull(15000L) {
                            val summary = remote.summary(period, exclude)
                            val bounds = async { checkNotNull(remote.bounds()) }
                            val rows = RecapTopKind.entries.associateWith { kind ->
                                async {
                                    if (summary.plays == 0) emptyList() else remote.fetchTop(kind, period,
                                        if (kind == RecapTopKind.SONG) 50 else 20, 0, exclude, true, device)
                                }
                            }.mapValues { it.value.await() }
                            check(summary.plays == 0 || rows.getValue(RecapTopKind.SONG).isNotEmpty())
                            check(period.cloudRange().tz == key.zone)
                            StatsSnapshot(key, System.currentTimeMillis(), summary, rows, bounds.await())
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { null }
                    if (provider().accountId() != uid || generation != store.generation()) return@withLock null
                    if (result != null) runCatching { store.publish(result, generation) }
                    result ?: cached
                }
            }
        }
}

package com.music.vivi.mimusic.stats

object SourceSelectionPolicy {
    enum class Source { ROOM, SNAPSHOT, FETCH }

    fun select(enabled: Boolean, authorizedBackfillPending: Boolean, fresh: Boolean, cached: Boolean, offline: Boolean) = when {
        !enabled || authorizedBackfillPending -> Source.ROOM
        cached && (fresh || offline) -> Source.SNAPSHOT
        offline -> Source.ROOM
        else -> Source.FETCH
    }
}

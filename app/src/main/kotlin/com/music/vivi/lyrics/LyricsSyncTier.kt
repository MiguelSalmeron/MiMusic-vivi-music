/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.lyrics

enum class LyricsSyncTier(val priority: Int) {
    WORD_SYNCED(4),
    LINE_SYNCED(3),
    ORIGINAL_RETIMED(2),
    PLAIN(1),
    NONE(0),
}

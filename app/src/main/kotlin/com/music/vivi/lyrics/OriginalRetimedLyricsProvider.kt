/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.lyrics

import android.content.Context
import com.music.lrclib.SpeedEditRetimer
import com.music.vivi.constants.EnableSpeedEditRetimingKey
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get

object OriginalRetimedLyricsProvider : LyricsProvider {
    override val name = "OriginalRetimed"

    override fun isEnabled(context: Context): Boolean =
        context.dataStore[EnableSpeedEditRetimingKey] ?: true

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        duration: Int,
        album: String?,
    ): Result<String> = SpeedEditRetimer.getRetimedLyrics(
        title = title,
        artist = artist,
        durationSec = duration,
    )
}

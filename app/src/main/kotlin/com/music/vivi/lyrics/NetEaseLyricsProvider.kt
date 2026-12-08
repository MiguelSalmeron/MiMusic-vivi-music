/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.lyrics

import android.content.Context
import com.music.netease.NetEase
import com.music.vivi.constants.EnableNetEaseLyricsKey
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.get

object NetEaseLyricsProvider : LyricsProvider {
    override val name = "NetEase"

    override fun isEnabled(context: Context): Boolean =
        context.dataStore[EnableNetEaseLyricsKey] ?: true

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        duration: Int,
        album: String?,
    ): Result<String> = NetEase.getLyrics(
        title = title,
        artist = artist,
        durationSec = duration,
    )
}

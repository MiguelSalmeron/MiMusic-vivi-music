package com.music.vivi.lyrics

import okhttp3.OkHttpClient

object LyricsNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

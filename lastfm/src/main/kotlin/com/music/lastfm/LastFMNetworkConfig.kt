package com.music.lastfm

import okhttp3.OkHttpClient

object LastFMNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

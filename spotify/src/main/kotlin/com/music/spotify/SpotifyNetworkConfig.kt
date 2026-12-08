package com.music.spotify

import okhttp3.OkHttpClient

object SpotifyNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

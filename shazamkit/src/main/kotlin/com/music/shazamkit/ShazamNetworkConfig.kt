package com.music.shazamkit

import okhttp3.OkHttpClient

object ShazamNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

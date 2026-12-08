package com.music.jiosaavn

import okhttp3.OkHttpClient

object SaavnNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

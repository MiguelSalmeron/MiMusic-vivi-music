package com.music.innertube

import okhttp3.OkHttpClient

object InnerTubeNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

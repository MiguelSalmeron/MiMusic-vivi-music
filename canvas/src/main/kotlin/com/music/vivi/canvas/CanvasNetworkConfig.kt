package com.music.vivi.canvas

import okhttp3.OkHttpClient

object CanvasNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

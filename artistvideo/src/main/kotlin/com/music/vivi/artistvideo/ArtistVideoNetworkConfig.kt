package com.music.vivi.artistvideo

import okhttp3.OkHttpClient

object ArtistVideoNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

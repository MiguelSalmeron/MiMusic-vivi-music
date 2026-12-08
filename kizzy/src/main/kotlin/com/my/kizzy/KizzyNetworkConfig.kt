package com.my.kizzy

import okhttp3.OkHttpClient

object KizzyNetworkConfig {
    @Volatile
    var okHttpClient: OkHttpClient? = null
}

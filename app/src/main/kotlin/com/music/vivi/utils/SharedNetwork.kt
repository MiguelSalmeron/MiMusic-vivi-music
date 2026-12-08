package com.music.vivi.utils

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Process-wide OkHttpClient holding a single bounded ConnectionPool and Dispatcher.
 * Derive feature/module clients via `newBuilder()` or Ktor `engine { preconfigured = SharedNetwork.baseClient }`
 * so sockets, TLS sessions, and worker threads are shared across modules instead of spawning ~30 separate pools.
 */
object SharedNetwork {
    val baseClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 3, TimeUnit.MINUTES))
            .dispatcher(dispatcher)
            .retryOnConnectionFailure(true)
            .build()
    }
}

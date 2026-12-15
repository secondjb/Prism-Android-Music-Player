package com.secondjb.prism.core.network

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared singleton OkHttpClient for the entire application.
 * Reuses a single Dispatcher thread pool and ConnectionPool across Coil image loading,
 * Deezer artist artwork lookups, LRCLIB lyrics fetching, update checks, and LAN WebSocket sync.
 */
object PrismHttpClient {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Derived client for long-lived WebSocket connections, sharing the underlying
     * ConnectionPool and Dispatcher while disabling read timeouts and enabling heartbeats
     * aligned with the desktop server's 3s ping / 7s activity timeout.
     */
    val webSocketClient: OkHttpClient by lazy {
        client.newBuilder()
            .pingInterval(4, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }
}

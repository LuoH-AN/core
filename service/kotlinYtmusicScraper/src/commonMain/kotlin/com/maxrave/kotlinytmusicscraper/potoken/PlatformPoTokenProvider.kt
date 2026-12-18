package com.maxrave.kotlinytmusicscraper.potoken

import io.ktor.client.engine.ProxyConfig

internal expect class PlatformPoTokenProvider() {
    val isSupported: Boolean

    suspend fun getPoToken(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult?

    suspend fun invalidate()

    fun updateProxy(proxy: ProxyConfig?)
}

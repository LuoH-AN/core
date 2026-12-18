package com.maxrave.kotlinytmusicscraper.potoken

import io.ktor.client.engine.ProxyConfig

internal actual class PlatformPoTokenProvider actual constructor() {
    actual val isSupported: Boolean = false

    actual suspend fun getPoToken(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult? = null

    actual suspend fun invalidate() {}

    actual fun updateProxy(proxy: ProxyConfig?) {}
}

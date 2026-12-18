package com.maxrave.media3.network

import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.repository.StreamRepository
import com.maxrave.domain.utils.YouTubeStreamUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import kotlin.time.Duration.Companion.seconds

/**
 * Network-level OkHttp interceptor that attaches YouTube Music web headers and session cookies
 * for trusted HTTPS YouTube / GoogleVideo `/videoplayback` endpoints, and strips `Cookie`
 * (and blocks untrusted redirects) on every other hop.
 *
 * Installed as a network interceptor so it runs after [HttpLoggingInterceptor] (keeping session
 * cookies out of header logs) and on every redirect hop individually.
 */
internal class YouTubeMediaAuthInterceptor(
    private val streamRepository: StreamRepository,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url.toString()
        val builder = request.newBuilder()

        if (YouTubeStreamUrl.isTrustedPlaybackEndpoint(url)) {
            builder.header("Accept-Encoding", "identity")
            val headers = streamRepository.getStreamHeaders(url)
            if (headers.isEmpty()) {
                builder.removeHeader("Cookie")
                builder.removeHeader("Origin")
                builder.removeHeader("Referer")
            } else {
                headers.forEach { (name, value) ->
                    builder.header(name, value)
                }
            }
        } else {
            if (request.header("Cookie") != null) {
                throw IOException("Refused untrusted redirect from authenticated YouTube media stream: ${request.url.host}")
            }
            builder.removeHeader("Cookie")
        }

        return chain.proceed(builder.build())
    }
}

internal fun DataStoreManager.toMediaProxy(): Proxy? =
    getJVMProxy()?.let {
        Proxy(
            when (it.type) {
                DataStoreManager.ProxyType.PROXY_TYPE_HTTP -> Proxy.Type.HTTP
                DataStoreManager.ProxyType.PROXY_TYPE_SOCKS -> Proxy.Type.SOCKS
            },
            InetSocketAddress(it.host, it.port),
        )
    }

internal fun buildMediaOkHttpClient(
    proxy: Proxy?,
    streamRepository: StreamRepository,
    logHeaders: Boolean,
): OkHttpClient =
    OkHttpClient
        .Builder()
        .connectTimeout(30.seconds)
        .readTimeout(30.seconds)
        .proxy(proxy)
        .apply {
            if (logHeaders) {
                addInterceptor(
                    HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.HEADERS
                        redactHeader("Cookie")
                        redactHeader("Authorization")
                    },
                )
            }
        }.addNetworkInterceptor(YouTubeMediaAuthInterceptor(streamRepository))
        .build()

package com.maxrave.kotlinytmusicscraper.extractor

import com.maxrave.common.ITAG
import com.maxrave.domain.utils.YouTubeStreamUrl
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient
import com.maxrave.kotlinytmusicscraper.utils.YOUTUBE_MUSIC_ORIGIN
import com.maxrave.kotlinytmusicscraper.utils.youtubeMusicAuthorization
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.Proxy

internal fun List<Pair<Int, String>>.hasRequiredItags(): Boolean {
    val itags = this.mapTo(HashSet()) { it.first }
    val hasAudio = ITAG.AUDIO.any { it in itags }
    val hasVideo = ITAG.VIDEO.any { it in itags }
    return hasAudio && hasVideo
}

internal fun List<Pair<Int, String>>.hasAudioItag(): Boolean = this.any { it.first in ITAG.AUDIO }

private val streamHealthCheckClient: OkHttpClient by lazy {
    OkHttpClient
        .Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}

/**
 * Pick one random URL whose itag belongs to [ITAG.AUDIO] or [ITAG.VIDEO] and HEAD it. Returns true
 * only when the response code is in the 200..299 range. Attaches YouTube Music web headers and the
 * active session cookie for trusted YouTube/GoogleVideo `/videoplayback` endpoints and validates
 * every redirect hop so cookies are never sent to untrusted hosts.
 */
internal fun List<Pair<Int, String>>.headCheckRandomStream(cookie: String? = null): Boolean {
    val required = ITAG.AUDIO + ITAG.VIDEO
    val candidate = this.filter { it.first in required }.randomOrNull() ?: return false
    return runCatching {
        val startedTrusted = YouTubeStreamUrl.isTrustedPlaybackEndpoint(candidate.second)
        var currentUrl = candidate.second
        repeat(6) {
            val builder =
                okhttp3.Request
                    .Builder()
                    .head()
                    .url(currentUrl)
            if (YouTubeStreamUrl.isTrustedPlaybackEndpoint(currentUrl)) {
                builder
                    .header("User-Agent", YouTubeClient.WEB_REMIX.userAgent)
                    .header("Accept", "*/*")
                    .header("Origin", YOUTUBE_MUSIC_ORIGIN)
                    .header("Referer", YouTubeClient.WEB_REMIX.referer ?: "$YOUTUBE_MUSIC_ORIGIN/")
                cookie?.takeIf(String::isNotBlank)?.let { builder.header("Cookie", it) }
            }
            streamHealthCheckClient.newCall(builder.build()).execute().use { response ->
                val code = response.code
                if (code in 300..399) {
                    val location = response.header("Location") ?: return@runCatching false
                    if (startedTrusted && !YouTubeStreamUrl.isTrustedPlaybackEndpoint(location)) {
                        return@runCatching false
                    }
                    currentUrl = location
                    return@repeat
                }
                return@runCatching code in 200..299
            }
        }
        false
    }.getOrDefault(false)
}

class BraveNewPipeDownloaderImpl(
    proxy: Proxy?,
) : Downloader() {
    @Volatile
    var cookie: String? = null

    private val client =
        OkHttpClient
            .Builder()
            .proxy(proxy)
            .build()

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val response = client.newCall(buildOkHttpRequest(request)).execute()

        if (response.code == 429) {
            response.close()
            throw ReCaptchaException("reCaptcha Challenge requested", request.url())
        }

        val body = response.body?.string()
        return Response(
            response.code,
            response.message,
            response.headers.toMultimap(),
            body,
            response.request.url.toString(),
        )
    }

    private fun buildOkHttpRequest(request: Request): okhttp3.Request {
        val url = request.url()
        val headers = request.headers()
        val builder =
            okhttp3.Request
                .Builder()
                .method(request.httpMethod(), request.dataToSend()?.toRequestBody())
                .url(url)
                .addHeader("User-Agent", YouTubeClient.USER_AGENT_WEB)

        headers.forEach { (headerName, headerValueList) ->
            if (headerValueList.size > 1) {
                builder.removeHeader(headerName)
                headerValueList.forEach { headerValue ->
                    builder.addHeader(headerName, headerValue)
                }
            } else if (headerValueList.size == 1) {
                builder.header(headerName, headerValueList[0])
            }
        }

        val activeCookie = cookie?.takeIf(String::isNotBlank)
        val hasCookie = headers.keys.any { it.equals("Cookie", ignoreCase = true) }
        val effectiveUserAgent =
            headers.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
                ?: YouTubeClient.USER_AGENT_WEB
        if (activeCookie != null && !hasCookie && effectiveUserAgent.startsWith("Mozilla/")) {
            val origin =
                when {
                    url.startsWith("https://music.youtube.com/") -> YOUTUBE_MUSIC_ORIGIN
                    url.startsWith("https://www.youtube.com/") -> "https://www.youtube.com"
                    else -> null
                }
            if (origin != null) {
                builder.header("Cookie", activeCookie)
                builder.header("Origin", origin)
                youtubeMusicAuthorization(activeCookie, origin = origin)?.let { auth ->
                    builder.header("Authorization", auth)
                }
            }
        }
        return builder.build()
    }
}

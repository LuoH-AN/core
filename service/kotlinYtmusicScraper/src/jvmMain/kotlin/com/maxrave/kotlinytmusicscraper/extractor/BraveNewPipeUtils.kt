/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file). In short:
 * - Do not use this code in closed-source or non-GPL software. Any software
 *   that includes it and is distributed must be released, with its full
 *   source code, under the GPL v3.
 * - Keep this notice intact and show "Based on SimpMusic by maxrave-dev"
 *   in the app's About or Credits screen.
 * - Give modified versions a different name, application ID and icon, and do
 *   not use the SimpMusic name or logo.
 * - Do not use this code to train, fine-tune or evaluate AI models.
 *
 * Violations will be reported, including DMCA takedown notices to the
 * hosting service or app store.
 */

package com.maxrave.kotlinytmusicscraper.extractor

import com.maxrave.common.ITAG
import com.maxrave.domain.utils.YouTubeStreamUrl
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient
import com.maxrave.kotlinytmusicscraper.utils.YOUTUBE_MUSIC_ORIGIN
import com.maxrave.kotlinytmusicscraper.utils.youtubeMusicAuthorization
import com.maxrave.ktorext.network.applyAppNetwork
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
        .applyAppNetwork()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}

/**
 * Pick one random URL whose itag belongs to [ITAG.AUDIO] or [ITAG.VIDEO] and probe it. Returns true
 * only when the response code is in the 200..299 range. Attaches client-appropriate headers for
 * trusted YouTube/GoogleVideo `/videoplayback` endpoints (omitting web Origin/Cookie on anonymous
 * device clients like VISIONOS/ANDROID_VR), validates every redirect hop, and falls back to a
 * bounded Range GET if HEAD returns 403/405.
 */
internal fun List<Pair<Int, String>>.headCheckRandomStream(cookie: String? = null): Boolean {
    val required = ITAG.AUDIO + ITAG.VIDEO
    val candidate = this.filter { it.first in required }.randomOrNull() ?: return false
    return runCatching {
        val startedTrusted = YouTubeStreamUrl.isTrustedPlaybackEndpoint(candidate.second)
        var currentUrl = candidate.second
        fun applyProbeHeaders(
            builder: okhttp3.Request.Builder,
            url: String,
        ) {
            builder.header("Accept-Encoding", "identity")
            if (!YouTubeStreamUrl.isTrustedPlaybackEndpoint(url)) return
            val clientParam =
                Regex("""[?&]c=([^&]+)""", RegexOption.IGNORE_CASE)
                    .find(url)
                    ?.groupValues
                    ?.get(1)
                    ?.uppercase()
            if (
                !YouTubeStreamUrl.requiresYouTubeCookie(url) &&
                (clientParam == "VISIONOS" || clientParam == "ANDROID_VR" || clientParam == "TVHTML5_SIMPLY")
            ) {
                return
            }
            builder
                .header("User-Agent", YouTubeClient.METROLIST_WEB_REMIX.userAgent)
                .header("Accept", "*/*")
                .header("Origin", YOUTUBE_MUSIC_ORIGIN)
                .header("Referer", "$YOUTUBE_MUSIC_ORIGIN/")
            cookie?.takeIf(String::isNotBlank)?.let { builder.header("Cookie", it) }
        }

        repeat(6) {
            val builder =
                okhttp3.Request
                    .Builder()
                    .head()
                    .url(currentUrl)
            applyProbeHeaders(builder, currentUrl)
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
                if (code in 200..299) return@runCatching true
                if (code == 403 || code == 405) {
                    val rangeBuilder =
                        okhttp3.Request
                            .Builder()
                            .get()
                            .url(currentUrl)
                            .header("Range", "bytes=0-0")
                    applyProbeHeaders(rangeBuilder, currentUrl)
                    return@runCatching streamHealthCheckClient.newCall(rangeBuilder.build()).execute().use { getResp ->
                        getResp.code in 200..299
                    }
                }
                return@runCatching false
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
            .applyAppNetwork()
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

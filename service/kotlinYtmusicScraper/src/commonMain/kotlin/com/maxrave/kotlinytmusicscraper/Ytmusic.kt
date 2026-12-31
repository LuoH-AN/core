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

package com.maxrave.kotlinytmusicscraper

import com.maxrave.domain.extension.now
import com.maxrave.domain.utils.YouTubeStreamUrl
import com.maxrave.kotlinytmusicscraper.cipher.FaradayCipherEngine
import com.maxrave.kotlinytmusicscraper.cipher.decipherMediaFormats
import com.maxrave.kotlinytmusicscraper.cipher.decipherWebAudioFormats
import com.maxrave.kotlinytmusicscraper.extractor.ExtractSource
import com.maxrave.kotlinytmusicscraper.extractor.Extractor
import com.maxrave.kotlinytmusicscraper.extractor.audioTrackRank
import com.maxrave.kotlinytmusicscraper.extractor.contentLengthOf
import com.maxrave.kotlinytmusicscraper.models.Context
import com.maxrave.kotlinytmusicscraper.models.SongItem
import com.maxrave.kotlinytmusicscraper.models.WatchEndpoint
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.ANDROID
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.IOS
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.METROLIST_ANDROID_KIDS
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.METROLIST_IOS_PRODUCER
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.METROLIST_VISIONOS_0_1
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.METROLIST_WEB_CREATOR
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.METROLIST_WEB_REMIX
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.TVHTML5
import com.maxrave.kotlinytmusicscraper.models.YouTubeClient.Companion.WEB_REMIX
import com.maxrave.kotlinytmusicscraper.potoken.PlatformPoTokenProvider
import com.maxrave.kotlinytmusicscraper.potoken.PoTokenResult
import com.maxrave.kotlinytmusicscraper.models.YouTubeLocale
import com.maxrave.kotlinytmusicscraper.models.body.AccountMenuBody
import com.maxrave.kotlinytmusicscraper.models.body.BrowseBody
import com.maxrave.kotlinytmusicscraper.models.body.CreateCommentBody
import com.maxrave.kotlinytmusicscraper.models.body.CreateCommentReplyBody
import com.maxrave.kotlinytmusicscraper.models.body.CreatePlaylistBody
import com.maxrave.kotlinytmusicscraper.models.body.EditPlaylistBody
import com.maxrave.kotlinytmusicscraper.models.body.FormData
import com.maxrave.kotlinytmusicscraper.models.body.GetQueueBody
import com.maxrave.kotlinytmusicscraper.models.body.GetSearchSuggestionsBody
import com.maxrave.kotlinytmusicscraper.models.body.LikeBody
import com.maxrave.kotlinytmusicscraper.models.body.SubscribeBody
import com.maxrave.kotlinytmusicscraper.models.body.NextBody
import com.maxrave.kotlinytmusicscraper.models.body.PerformCommentActionBody
import com.maxrave.kotlinytmusicscraper.models.body.PlayerBody
import com.maxrave.kotlinytmusicscraper.models.body.ResolveUrlBody
import com.maxrave.kotlinytmusicscraper.models.body.SearchBody
import com.maxrave.kotlinytmusicscraper.models.response.DownloadProgress
import com.maxrave.kotlinytmusicscraper.models.response.PlayerResponse
import com.maxrave.kotlinytmusicscraper.models.response.RemoteConfig
import com.maxrave.kotlinytmusicscraper.utils.YOUTUBE_MUSIC_ORIGIN
import com.maxrave.kotlinytmusicscraper.utils.parseCookieString
import com.maxrave.kotlinytmusicscraper.utils.sha1
import com.maxrave.kotlinytmusicscraper.utils.youtubeMusicAuthorization
import com.maxrave.ktorext.curl.CurlLogger
import com.maxrave.ktorext.encoding.brotli
import com.maxrave.ktorext.getEngine
import com.maxrave.logger.Logger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.ProxyConfig
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.contentnegotiation.exclude
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.logging.DEFAULT
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.headers
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.takeFrom
import io.ktor.http.userAgent
import io.ktor.serialization.kotlinx.json.json
import io.ktor.serialization.kotlinx.protobuf.protobuf
import io.ktor.serialization.kotlinx.xml.xml
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.io.readByteArray
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import nl.adaptivity.xmlutil.XmlDeclMode
import nl.adaptivity.xmlutil.serialization.XML
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use
import kotlin.random.Random
import kotlin.time.ExperimentalTime

private const val TAG = "YouTubeScraperClient"
private const val DOWNLOAD_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
private const val DEFAULT_PARALLEL_DOWNLOADS = 4
private const val CHUNK_SIZE = 1024L * 1024L // 1MB per chunk
private const val MAX_MEDIA_REDIRECTS = 5
private const val PO_TOKEN_WAIT_TIMEOUT_MS = 18_000L
private val AUDIO_CONTENT_RANGE_REGEX = Regex("""bytes (\d+)-(\d+)/(\d+)""")
private val SW_VISITOR_DATA_REGEX = Regex("""^Cg[t|s]""")

internal data class MetrolistExtractOutcome(
    val response: PlayerResponse,
    val sourceLabel: String,
    val isLiveDetected: Boolean = false,
)

// PipePipe's CONTENT_PLAYBACK_NONCE_ALPHABET.
private const val PLAYBACK_NONCE_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

class Ytmusic {
    val normalJson =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }
    private var httpClient = createClient()
    private var downloadClient: HttpClient? = null
    private var mediaProbeClient: HttpClient? = null
    private val poTokenProvider = PlatformPoTokenProvider()
    private val visitorDataMutex = Mutex()
    private var cachedAnonymousVisitorData: String? = null

    private fun getDownloadClient(): HttpClient =
        downloadClient ?: HttpClient(getEngine()) {
            expectSuccess = false
            followRedirects = false
            if (proxy != null) {
                engine {
                    proxy = this@Ytmusic.proxy
                }
            }
            // Disable logging for download - significantly improves performance
            // Note: Don't install Logging plugin for download client
        }.also { downloadClient = it }

    private fun getMediaProbeClient(): HttpClient =
        mediaProbeClient ?: HttpClient(getEngine()) {
            expectSuccess = false
            followRedirects = false
            if (proxy != null) {
                engine {
                    proxy = this@Ytmusic.proxy
                }
            }
        }.also { mediaProbeClient = it }

    var cookiePath: Path? = null

    var locale =
        YouTubeLocale(
            gl = getCountry(),
            hl = getLanguage(),
        )
    var visitorData: String? = null
    var dataSyncId: String? = null
    private var poTokenChallengeRequestKey = "O43z0dpjhgX20SCx4KAo"
    var cookie: String? = null
        set(value) {
            field = value
            extractor.logIn(value)
        }

    var pageId: String? = null

    // Index of the Google account inside the browser session the cookie came from
    // (the `authuser` query param on youtube.com). A brand channel's pageId is only
    // valid together with the authuser that owns it; sending 0 for a channel of the
    // second signed-in account makes YouTube answer as if not logged in.
    var authUser: Int = 0

    // TIDAL credentials. Empty until CommonRepositoryImpl pushes the values fetched from the
    // remote config (cached in DataStore). Deliberately NOT hard-coded in source — while
    // empty, TIDAL metadata lookups fail silently until the first successful fetch.
    var tidalClientId: String = ""
    var tidalClientSecret: String = ""

    var proxy: ProxyConfig? = null
        set(value) {
            if (field == value) return
            field = value
            httpClient.close()
            httpClient = createClient()
            downloadClient?.close()
            downloadClient = null
            mediaProbeClient?.close()
            mediaProbeClient = null
            poTokenProvider.updateProxy(value)
        }

    private val extractor = Extractor()

    init {
        extractor.init()
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun createClient() =
        HttpClient(getEngine()) {
            expectSuccess = true
            install(CurlLogger) {
                logger = { Logger.d(TAG, it) }
            }
            // Every rejected sign-in on this client lands in the app log in one place. Host and path
            // only: the query and headers carry the cookie and the account.
            HttpResponseValidator {
                handleResponseExceptionWithRequest { cause, request ->
                    val status =
                        (cause as? ClientRequestException)?.response?.status
                            ?: return@handleResponseExceptionWithRequest
                    if (status == HttpStatusCode.Unauthorized || status == HttpStatusCode.Forbidden) {
                        Logger.w("Auth", "YouTube: ${request.url.host}${request.url.encodedPath} answered ${status.value}")
                    }
                }
            }
            install(HttpRedirect) {
                checkHttpMethod = false
                allowHttpsDowngrade = true
            }
            install(Logging) {
                logger = io.ktor.client.plugins.logging.Logger.DEFAULT
                level = LogLevel.ALL
            }
            install(ContentNegotiation) {
                protobuf()
                json(
                    normalJson,
                )
                xml(
                    format =
                        XML {
                            xmlDeclMode = XmlDeclMode.Charset
                            autoPolymorphic = true
                        },
                    contentType = ContentType.Text.Xml,
                )
            }

            install(ContentEncoding) {
                brotli(1.0F)
                gzip(0.9F)
                deflate(0.8F)
            }

            if (proxy != null) {
                engine {
                    proxy = this@Ytmusic.proxy
                }
            }

            defaultRequest {
                url("https://music.youtube.com/youtubei/v1/")
            }
        }

    internal fun HttpRequestBuilder.mask(value: String = "*") = header("X-Goog-FieldMask", value)

    private fun HttpRequestBuilder.ytClient(
        client: YouTubeClient,
        setLogin: Boolean = false,
        isUsingReferer: Boolean = true,
        customCookie: String? = null,
    ) {
        contentType(ContentType.Application.Json)
        headers {
            append("X-Goog-Api-Format-Version", "1")
            append("X-YouTube-Client-Name", "${client.xClientName ?: 1}")
            append("X-YouTube-Client-Version", client.clientVersion)
            append("X-Goog-Authuser", authUser.toString())
            pageId?.let {
                append("X-Goog-Pageid", it)
            }
            append("x-origin", YOUTUBE_MUSIC_ORIGIN)
            if (client.referer != null && isUsingReferer) {
                append("Referer", client.referer)
            }
            if (setLogin) {
                val cookie = customCookie ?: this@Ytmusic.cookie
                cookie?.let { cookie ->
                    append(HttpHeaders.Cookie, cookie)
                    youtubeMusicAuthorization(cookie)?.let { authorization ->
                        append(HttpHeaders.Origin, YOUTUBE_MUSIC_ORIGIN)
                        append(HttpHeaders.Authorization, authorization)
                    }
                }
            }
        }
        userAgent(client.userAgent)
        parameter("prettyPrint", false)
    }

    fun getNewPipePlayer(videoId: String): List<Pair<Int, String>> = extractor.newPipePlayer(videoId)

    fun getLiveHlsUrl(videoId: String): String? = extractor.liveHlsUrl(videoId)

    fun mergeAudioVideoDownload(filePath: String): DownloadProgress = extractor.mergeAudioVideoDownload(filePath)

    fun saveAudioWithThumbnail(
        filePath: String,
        track: SongItem,
    ) = extractor.saveAudioWithThumbnail(filePath, track)

    suspend fun search(
        client: YouTubeClient,
        query: String? = null,
        params: String? = null,
        continuation: String? = null,
    ) = httpClient.post("search") {
        ytClient(client, true)
        setBody(
            SearchBody(
                context = client.toContext(locale, visitorData),
                query = query,
                params = params,
            ),
        )
        parameter("continuation", continuation)
        parameter("ctoken", continuation)
    }

    suspend fun returnYouTubeDislike(videoId: String) =
        httpClient.get("https://returnyoutubedislikeapi.com/Votes?videoId=$videoId") {
            contentType(ContentType.Application.Json)
        }

    suspend fun ghostRequest(
        videoId: String,
        playlistId: String?,
    ) = httpClient
        .get(
            "https://www.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1"
                .let {
                    if (playlistId != null) "$it&list=$playlistId" else it
                },
        ) {
            headers {
                header("Connection", "close")
                header("Host", "www.youtube.com")
                header("Cookie", if (cookie.isNullOrEmpty()) "PREF=hl=en&tz=UTC; SOCS=CAI" else cookie)
                header("Sec-Fetch-Mode", "navigate")
                header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/94.0.4606.71 Safari/537.36",
                )
            }
        }

    private fun HttpRequestBuilder.poHeader() {
        headers {
            header("accept", "*/*")
            header("origin", "https://www.youtube.com")
            header("content-type", "application/json+protobuf")
            header("priority", "u=1, i")
            header("referer", "https://www.youtube.com/")
            header("sec-ch-ua", "\"Microsoft Edge\";v=\"131\", \"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\"")
            header("sec-ch-ua-mobile", "?0")
            header("sec-ch-ua-platform", "\"macOS\"")
            header("sec-fetch-dest", "empty")
            header("sec-fetch-mode", "cors")
            header("sec-fetch-site", "cross-site")
            header(
                "user-agent",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0",
            )
            header("x-goog-api-key", "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw")
            header("x-user-agent", "grpc-web-javascript/0.1")
        }
    }

    suspend fun createPoTokenChallenge() =
        httpClient.post(
            "https://jnn-pa.googleapis.com/\$rpc/google.internal.waa.v1.Waa/Create",
        ) {
            poHeader()
            setBody("[\"$poTokenChallengeRequestKey\"]")
        }

    suspend fun generatePoToken(challenge: String) =
        httpClient.post(
            "https://jnn-pa.googleapis.com/\$rpc/google.internal.waa.v1.Waa/GenerateIT",
        ) {
            poHeader()
            setBody("[\"$poTokenChallengeRequestKey\", \"$challenge\"]")
        }

//    curl 'https://jnn-pa.googleapis.com/$rpc/google.internal.waa.v1.Waa/Create' \
//    -H 'accept: */*' \
//    -H 'accept-language: vi,en;q=0.9,en-GB;q=0.8,en-US;q=0.7' \
//    -H 'content-type: application/json+protobuf' \
//    -H 'origin: https://www.youtube.com' \
//    -H 'priority: u=1, i' \
//    -H 'referer: https://www.youtube.com/' \
//    -H 'sec-ch-ua: "Microsoft Edge";v="131", "Chromium";v="131", "Not_A Brand";v="24"' \
//    -H 'sec-ch-ua-mobile: ?0' \
//    -H 'sec-ch-ua-platform: "macOS"' \
//    -H 'sec-fetch-dest: empty' \
//    -H 'sec-fetch-mode: cors' \
//    -H 'sec-fetch-site: cross-site' \
//    -H 'user-agent: Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0' \
//    -H 'x-goog-api-key: AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw' \
//    -H 'x-user-agent: grpc-web-javascript/0.1' \
//    --data-raw '["O43z0dpjhgX20SCx4KAo"]'

    /**
     * The player request a live broadcast is resolved with, made as the YouTube Android app: its HLS
     * playlist plays on without a PoToken. Measured 2026-10-01 on two live stations — every other
     * client stops somewhere:
     *  - WEB_REMIX, WEB, web_safari, MWEB: the playlists load, every segment is refused (403).
     *  - IOS 21.26.4, TVHTML5: no HLS at all.
     *  - ANDROID_VR 1.65.10: plays, then every segment past ~30 s is refused while the playlist
     *    keeps refreshing — mpv sits on "loading" for good.
     *  - ANDROID 21.26.364: 130 s straight, segments 200 throughout.
     * The client takes no cookies, so the session is left out, and so is its visitorData: see
     * [anonymousVisitorData].
     *
     * @param anonymousVisitorData a visitor id fetched without the session, so a request that carries
     * no cookie is not tied to the signed-in account either. The ANDROID_VR client this replaced was
     * refused outright (LOGIN_REQUIRED) with the session's own visitor id; ANDROID takes either.
     */
    suspend fun liveStreamPlayer(
        videoId: String,
        anonymousVisitorData: String,
    ) = httpClient.post("https://www.youtube.com/youtubei/v1/player") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.UserAgent, ANDROID.userAgent)
            header("X-YouTube-Client-Name", "${ANDROID.xClientName}")
            header("X-YouTube-Client-Version", ANDROID.clientVersion)
            header("X-Goog-Visitor-Id", anonymousVisitorData)
            setBody(
                PlayerBody(
                    context = ANDROID.toContext(locale, anonymousVisitorData),
                    videoId = videoId,
                    playlistId = null,
                    cpn = null,
                ),
            )
            parameter("prettyPrint", false)
        }

    /**
     * A VISIONOS player request exactly as [shape]'s extractor sends it on Android and Desktop (see
     * [VisionOsShape]). The shape iOS sent before (www.youtube.com, a Safari user agent, the
     * sw.js_data visitor id) was answered with "Sign in to confirm you're not a bot" on 2026-12-16
     * whenever its visitor id was missing.
     */
    internal suspend fun nativePlayer(
        shape: VisionOsShape,
        videoId: String,
        cpn: String,
    ): HttpResponse {
        val visitorData =
            visionOsPost(shape, shape.visitorIdUrl, shape.visitorIdAcceptLanguage, visitorData = null, query = emptyList()) {}
                .body<JsonObject>()["responseContext"]
                ?.jsonObject
                ?.get("visitorData")
                ?.jsonPrimitive
                ?.contentOrNull
                ?: error("Could not get visitorData")
        return visionOsPost(
            shape,
            "https://youtubei.googleapis.com/youtubei/v1/player",
            shape.playerAcceptLanguage,
            visitorData = visitorData,
            query = listOf("t" to playbackNonce(12), "id" to videoId),
        ) {
            put("videoId", videoId)
            put("cpn", cpn)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
    }

    // prepareJsonBuilder + the mobile POST, field for field; the Accept-Language is what the
    // extractor's Request adds from the call's localization.
    private suspend fun visionOsPost(
        shape: VisionOsShape,
        url: String,
        acceptLanguage: String,
        visitorData: String?,
        query: List<Pair<String, String>>,
        fields: JsonObjectBuilder.() -> Unit,
    ) = httpClient.post(url) {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.UserAgent, shape.userAgent)
        header("X-Goog-Api-Format-Version", "2")
        header(HttpHeaders.AcceptLanguage, acceptLanguage)
        parameter("prettyPrint", false)
        query.forEach { (name, value) -> parameter(name, value) }
        setBody(
            buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "VISIONOS")
                        put("clientVersion", shape.clientVersion)
                        put("clientScreen", "WATCH")
                        put("platform", "MOBILE")
                        visitorData?.let { put("visitorData", it) }
                        put("deviceMake", "Apple")
                        put("deviceModel", shape.deviceModel)
                        put("osName", "visionOS")
                        put("osVersion", shape.osVersion)
                        put("hl", shape.hl)
                        put("gl", shape.gl)
                        put("utcOffsetMinutes", 0)
                    }
                    putJsonObject("request") {
                        putJsonArray("internalExperimentFlags") {}
                        put("useSsl", true)
                    }
                    putJsonObject("user") {
                        put("lockedSafetyMode", false)
                    }
                }
                fields()
            },
        )
    }

    /**
     * The status a HEAD request for [url] answers with, or null when it could not be sent. Android's
     * `headCheckRandomStream` takes only 2xx as healthy.
     */
    internal suspend fun headStatus(url: String): Int? =
        try {
            httpClient.head(url).status.value
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            null
        }

    /**
     * PipePipe's own server decoder, the tier Android falls back to when the device cannot solve a
     * challenge (`YoutubeJavaScriptPlayerManager.fetchLatestPlayerMetadata`, PipePipeExtractor
     * 78e6f0d162): the player id and signature timestamp YouTube serves now.
     */
    internal suspend fun pipePipeLatestPlayer(): Pair<String, Int>? =
        try {
            val json =
                httpClient
                    .get("https://api.pipepipe.dev/decoder/latest-player") {
                        header(HttpHeaders.UserAgent, "PipePipe/4.9.0")
                        header(HttpHeaders.AcceptLanguage, "en-GB, en;q=0.9")
                    }.body<JsonObject>()
            val player = json["player"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
            val timestamp = json["signatureTimestamp"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            if (player != null && timestamp != null) player to timestamp else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Logger.w(TAG, "pipepipe.dev latest-player failed: ${e.message}")
            null
        }

    /**
     * `YoutubeApiDecoder.decodeBatch`'s server call: every `n` and signature of [playerId] solved in one
     * GET. Answers (signatures, n parameters), or null unless every value came back, as PipePipe throws
     * then.
     */
    internal suspend fun pipePipeDecode(
        playerId: String,
        signatures: List<String>,
        nParameters: List<String>,
    ): Pair<Map<String, String>, Map<String, String>>? {
        val sigs = signatures.distinct()
        val ns = nParameters.distinct()
        if (sigs.isEmpty() && ns.isEmpty()) return emptyMap<String, String>() to emptyMap()
        return try {
            val url =
                buildString {
                    append("https://api.pipepipe.dev/decoder/decode?player=").append(playerId)
                    if (ns.isNotEmpty()) append("&n=").append(ns.joinToString(",") { it.encodeURLParameter() })
                    if (sigs.isNotEmpty()) append("&sig=").append(sigs.joinToString(",") { it.encodeURLParameter() })
                }
            val json =
                httpClient
                    .get(url) {
                        header(HttpHeaders.UserAgent, "PipePipe/5.6.1")
                        header(HttpHeaders.AcceptLanguage, "en-GB, en;q=0.9")
                    }.body<JsonObject>()
            if (json["type"]?.jsonPrimitive?.contentOrNull != "result") return null
            val responses = json["responses"]?.jsonArray ?: return null
            // The n answers come first, then the signatures, as the URL asked for them.
            var index = 0
            fun answers(wanted: List<String>): Map<String, String>? {
                if (wanted.isEmpty()) return emptyMap()
                val item = responses.getOrNull(index++)?.jsonObject ?: return null
                if (item["type"]?.jsonPrimitive?.contentOrNull != "result") return null
                val data = item["data"]?.jsonObject ?: return null
                return wanted.associateWith { data[it]?.jsonPrimitive?.contentOrNull?.takeIf { v -> v.isNotEmpty() } ?: return null }
            }
            val nAnswers = answers(ns) ?: return null
            val sigAnswers = answers(sigs) ?: return null
            sigAnswers to nAnswers
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Logger.w(TAG, "pipepipe.dev decode failed: ${e.message}")
            null
        }
    }

    private fun playbackNonce(length: Int): String =
        (1..length).map { PLAYBACK_NONCE_ALPHABET[Random.nextInt(PLAYBACK_NONCE_ALPHABET.length)] }.joinToString("")

    suspend fun noLogInPlayer(
        videoId: String,
        cookie: String,
        visitorData: String?,
        poToken: String,
    ) = httpClient.post("https://www.youtube.com/youtubei/v1/player") {
        accept(ContentType.Application.Json)
        contentType(ContentType.Application.Json)
        header("Host", "www.youtube.com")
        header("Origin", "https://www.youtube.com")
        header("Sec-Fetch-Mode", "navigate")
        header(HttpHeaders.UserAgent, IOS.userAgent)
        header(
            "Set-Cookie",
            cookie,
        )
        header("X-Goog-Visitor-Id", visitorData ?: this@Ytmusic.visitorData)
        header("X-YouTube-Client-Name", IOS.clientName)
        header("X-YouTube-Client-Version", IOS.clientVersion)
        setBody(
            PlayerBody(
                context = IOS.toContext(locale, null),
                playlistId = null,
                cpn = null,
                videoId = videoId,
                playbackContext = PlayerBody.PlaybackContext(),
                serviceIntegrityDimensions =
                    PlayerBody.ServiceIntegrityDimensions(
                        poToken = poToken,
                    ),
            ),
        )
        parameter("prettyPrint", false)
    }

    suspend fun getSimpMusicChart() =
        httpClient.get("https://chart.simpmusic.org/api/playlists") {
            accept(ContentType.Application.Json)
            contentType(ContentType.Application.Json)
        }

    suspend fun test403Error(url: String): Boolean = !is403Url(url)

    suspend fun player(
        client: YouTubeClient,
        videoId: String,
        playlistId: String?,
        cpn: String?,
        signatureTimestamp: Int? = null,
    ) = httpClient.post("player") {
        ytClient(client, setLogin = true)
        setBody(
            PlayerBody(
                context =
                    client.toContext(locale, visitorData).let {
                        if (client == TVHTML5) {
                            it.copy(
                                thirdParty =
                                    Context.ThirdParty(
                                        embedUrl = "https://www.youtube.com/watch?v=$videoId",
                                    ),
                            )
                        } else {
                            it
                        }
                    },
                videoId = videoId,
                playlistId = playlistId,
                cpn = cpn,
                playbackContext =
                    PlayerBody.PlaybackContext(
                        contentPlaybackContext =
                            PlayerBody.PlaybackContext.ContentPlaybackContext(
                                signatureTimestamp = signatureTimestamp ?: 20073,
                            ),
                    ),
//                serviceIntegrityDimensions =
//                    if (poToken != null) {
//                        PlayerBody.ServiceIntegrityDimensions(
//                            poToken = poToken,
//                        )
//                    } else {
//                        null
//                    },
            ),
        )
    }

    internal fun hasAuthenticatedSession(): Boolean = cookie?.let { youtubeMusicAuthorization(it) } != null

    /**
     * Request headers for trusted YouTube and GoogleVideo `/videoplayback` media endpoints over
     * HTTPS port 443, following Metrolist's per-client header policy:
     * - Private uploads (youtube.com host) always send YouTube Music web headers and session cookie.
     * - Anonymous device clients (VISIONOS, ANDROID_VR, TVHTML5_SIMPLY) omit web Origin/Cookie so
     *   GVS does not reject tokenless URLs for mismatched client headers.
     * - WEB_CREATOR uses studio.youtube.com Origin/Referer; WEB_REMIX and other web/TV clients use
     *   music.youtube.com Origin/Referer plus the signed-in session cookie when available.
     *
     * Returns an empty map for any untrusted URL so session cookies are never sent off-origin.
     */
    fun mediaRequestHeaders(url: String): Map<String, String> {
        if (!YouTubeStreamUrl.isTrustedPlaybackEndpoint(url)) return emptyMap()
        if (YouTubeStreamUrl.requiresYouTubeCookie(url)) {
            return buildMap {
                put(HttpHeaders.UserAgent, METROLIST_WEB_REMIX.userAgent)
                put(HttpHeaders.Accept, "*/*")
                put(HttpHeaders.Origin, YOUTUBE_MUSIC_ORIGIN)
                put(HttpHeaders.Referrer, "$YOUTUBE_MUSIC_ORIGIN/")
                cookie?.takeIf(String::isNotBlank)?.let { put(HttpHeaders.Cookie, it) }
            }
        }
        val clientParam = runCatching { Url(url).parameters["c"]?.uppercase() }.getOrNull()
        if (clientParam == "VISIONOS" || clientParam == "ANDROID_VR" || clientParam == "TVHTML5_SIMPLY") {
            return emptyMap()
        }
        if (clientParam == "ANDROID_KIDS") {
            return mapOf(
                HttpHeaders.UserAgent to METROLIST_ANDROID_KIDS.userAgent,
                HttpHeaders.Accept to "*/*",
            )
        }
        if (clientParam == "IOS_PRODUCER") {
            return mapOf(
                HttpHeaders.UserAgent to METROLIST_IOS_PRODUCER.userAgent,
                HttpHeaders.Accept to "*/*",
            )
        }
        if (clientParam == "WEB_CREATOR") {
            return buildMap {
                put(HttpHeaders.UserAgent, METROLIST_WEB_CREATOR.userAgent)
                put(HttpHeaders.Accept, "*/*")
                put(HttpHeaders.Origin, "https://studio.youtube.com")
                put(HttpHeaders.Referrer, "https://studio.youtube.com/")
                cookie?.takeIf(String::isNotBlank)?.let { put(HttpHeaders.Cookie, it) }
            }
        }
        return buildMap {
            put(HttpHeaders.UserAgent, METROLIST_WEB_REMIX.userAgent)
            put(HttpHeaders.Accept, "*/*")
            put(HttpHeaders.Origin, YOUTUBE_MUSIC_ORIGIN)
            put(HttpHeaders.Referrer, "$YOUTUBE_MUSIC_ORIGIN/")
            cookie?.takeIf(String::isNotBlank)?.let { put(HttpHeaders.Cookie, it) }
        }
    }

    private suspend fun ensureVisitorData(): String? {
        visitorData?.takeIf(String::isNotBlank)?.let { return it }
        cachedAnonymousVisitorData?.takeIf(String::isNotBlank)?.let { return it }
        return visitorDataMutex.withLock {
            visitorData?.takeIf(String::isNotBlank)?.let { return@withLock it }
            cachedAnonymousVisitorData?.takeIf(String::isNotBlank)?.let { return@withLock it }
            runCatching {
                val raw = getSwJsData().bodyAsText()
                val jsonText = if (raw.length > 5) raw.substring(5) else raw
                Json
                    .parseToJsonElement(jsonText)
                    .jsonArray[0]
                    .jsonArray[2]
                    .jsonArray
                    .first { (it as? JsonPrimitive)?.content?.let(SW_VISITOR_DATA_REGEX::containsMatchIn) == true }
                    .jsonPrimitive
                    .content
            }.getOrNull()?.also { fetched ->
                cachedAnonymousVisitorData = fetched
            }
        }
    }

    private suspend fun metrolistPlayerRequest(
        client: YouTubeClient,
        videoId: String,
        playlistId: String?,
        cpn: String,
        signatureTimestamp: Int? = null,
        poToken: String? = null,
        requestVisitorData: String? = null,
        setLogin: Boolean = false,
    ): PlayerResponse? {
        val (endpoint, origin, referer) =
            when {
                client.useMusicPlayerEndpoint || client.clientName == "WEB_REMIX" -> {
                    Triple("https://music.youtube.com/youtubei/v1/player", YOUTUBE_MUSIC_ORIGIN, "$YOUTUBE_MUSIC_ORIGIN/")
                }

                client.clientName == "WEB_CREATOR" -> {
                    Triple("https://studio.youtube.com/youtubei/v1/player", "https://studio.youtube.com", "https://studio.youtube.com/")
                }

                else -> {
                    Triple("https://www.youtube.com/youtubei/v1/player", "https://www.youtube.com", "https://www.youtube.com/")
                }
            }
        val activeCookie = cookie?.takeIf(String::isNotBlank)
        val useAuth = setLogin && client.loginSupported && activeCookie != null
        return runCatching {
            val response =
                httpClient.post(endpoint) {
                    expectSuccess = false
                    contentType(ContentType.Application.Json)
                    headers {
                        append("X-Goog-Api-Format-Version", "1")
                        append("X-YouTube-Client-Name", "${client.xClientName ?: 1}")
                        append("X-YouTube-Client-Version", client.clientVersion)
                        append(HttpHeaders.Origin, origin)
                        append("X-Origin", origin)
                        append(HttpHeaders.Referrer, referer)
                        append(HttpHeaders.AcceptLanguage, locale.hl)
                        requestVisitorData?.takeIf(String::isNotBlank)?.let {
                            append("X-Goog-Visitor-Id", it)
                        }
                        if (useAuth) {
                            append(HttpHeaders.Cookie, activeCookie)
                            append("X-Goog-AuthUser", authUser.toString())
                            pageId?.takeIf(String::isNotBlank)?.let { append("X-Goog-Pageid", it) }
                            youtubeMusicAuthorization(activeCookie, origin = origin)?.let { auth ->
                                append(HttpHeaders.Authorization, auth)
                            }
                        }
                    }
                    userAgent(client.userAgent)
                    parameter("prettyPrint", false)
                    setBody(
                        PlayerBody(
                            context =
                                client.toContext(
                                    locale = locale,
                                    visitorData = requestVisitorData,
                                    dataSyncId = if (useAuth) dataSyncId else null,
                                ),
                            videoId = videoId,
                            playlistId = playlistId,
                            cpn = cpn,
                            contentCheckOk = true,
                            racyCheckOk = true,
                            videoCheckOk = if (client.useMusicPlayerEndpoint) null else true,
                            playbackContext =
                                if (client.useSignatureTimestamp && signatureTimestamp != null) {
                                    PlayerBody.PlaybackContext(
                                        contentPlaybackContext =
                                            PlayerBody.PlaybackContext.ContentPlaybackContext(
                                                html5Preference = if (client.useMusicPlayerEndpoint) null else "HTML5_PREF_WANTS",
                                                signatureTimestamp = signatureTimestamp,
                                            ),
                                    )
                                } else {
                                    null
                                },
                            serviceIntegrityDimensions =
                                poToken?.takeIf(String::isNotBlank)?.let {
                                    PlayerBody.ServiceIntegrityDimensions(poToken = it)
                                },
                        ),
                    )
                }
            if (response.status.value !in 200..299) {
                Logger.d(TAG, "Metrolist player[${client.clientName}] returned HTTP ${response.status.value} for $videoId")
                return@runCatching null
            }
            normalJson.decodeFromString(PlayerResponse.serializer(), response.bodyAsText())
        }.onFailure {
            if (it is CancellationException) throw it
            Logger.d(TAG, "Metrolist player[${client.clientName}] failed for $videoId: ${it.message}")
        }.getOrNull()
    }

    /**
     * Metrolist-style multi-client stream extraction with on-device Android BotGuard PO Token
     * minting (`WEB_REMIX`, `WEB_CREATOR`, visitor-backed `VISIONOS 0.1`, and `ANDROID_KIDS`).
     */
    internal suspend fun metrolistExtractPlayer(
        videoId: String,
        playlistId: String?,
        cpn: String,
        noLogIn: Boolean = false,
        preferredAudioLanguage: String? = null,
    ): MetrolistExtractOutcome? =
        coroutineScope {
            val session = Triple(cookie, authUser, pageId)
            val activeCookie = if (!noLogIn && hasAuthenticatedSession()) session.first?.takeIf(String::isNotBlank) else null
            val activeVisitorData = ensureVisitorData()
            val cipherEngine = extractor.playbackCipherEngine

            var sharedPoTokenJob: Deferred<PoTokenResult?>? = null
            fun getPoTokenDeferred(tokenCookie: String?): Deferred<PoTokenResult?> {
                val existing = sharedPoTokenJob
                if (existing != null) return existing
                return async {
                    if (!poTokenProvider.isSupported || activeVisitorData.isNullOrBlank()) {
                        null
                    } else {
                        withTimeoutOrNull(PO_TOKEN_WAIT_TIMEOUT_MS) {
                            poTokenProvider.getPoToken(videoId, activeVisitorData, tokenCookie)
                        }
                    }
                }.also { sharedPoTokenJob = it }
            }

            // When signed in on Android, start BotGuard PO token minting immediately so it overlaps
            // with the WEB_REMIX player request and Faraday playerInfo lookup.
            if (activeCookie != null && poTokenProvider.isSupported && !activeVisitorData.isNullOrBlank()) {
                getPoTokenDeferred(activeCookie)
            }

            suspend fun tryWebClient(
                client: YouTubeClient,
                setLogin: Boolean,
            ): MetrolistExtractOutcome? {
                val tokenCookie = if (setLogin) activeCookie else null
                repeat(2) { attempt ->
                    val playerInfo = cipherEngine.playerInfo() ?: return null
                    if (session != Triple(cookie, authUser, pageId)) return null
                    val tokenDeferred =
                        if (attempt == 0) {
                            getPoTokenDeferred(tokenCookie)
                        } else {
                            async {
                                if (!poTokenProvider.isSupported || activeVisitorData.isNullOrBlank()) {
                                    null
                                } else {
                                    withTimeoutOrNull(PO_TOKEN_WAIT_TIMEOUT_MS) {
                                        poTokenProvider.getPoToken(videoId, activeVisitorData, tokenCookie)
                                    }
                                }
                            }
                        }

                    var response =
                        metrolistPlayerRequest(
                            client = client,
                            videoId = videoId,
                            playlistId = playlistId,
                            cpn = cpn,
                            signatureTimestamp = playerInfo.signatureTimestamp,
                            poToken = null,
                            requestVisitorData = activeVisitorData,
                            setLogin = setLogin,
                        ) ?: return null

                    if (response.videoDetails?.isLive == true) {
                        return MetrolistExtractOutcome(response, "live", isLiveDetected = true)
                    }

                    val poToken = tokenDeferred.await()
                    if (response.playabilityStatus.status != "OK" && poToken != null) {
                        response =
                            metrolistPlayerRequest(
                                client = client,
                                videoId = videoId,
                                playlistId = playlistId,
                                cpn = cpn,
                                signatureTimestamp = playerInfo.signatureTimestamp,
                                poToken = poToken.playerRequestPoToken,
                                requestVisitorData = activeVisitorData,
                                setLogin = setLogin,
                            ) ?: return null
                        if (response.videoDetails?.isLive == true) {
                            return MetrolistExtractOutcome(response, "live", isLiveDetected = true)
                        }
                    }

                    if (response.playabilityStatus.status != "OK") {
                        Logger.d(
                            TAG,
                            "Metrolist[${client.clientName}] unplayable for $videoId: " +
                                "${response.playabilityStatus.status} (${response.playabilityStatus.reason})",
                        )
                        return null
                    }

                    val streamingData = response.streamingData ?: return null
                    val decodedFormats =
                        runCatching {
                            (streamingData.adaptiveFormats + streamingData.formats.orEmpty()).decipherMediaFormats(
                                cpn = cpn,
                                poToken = poToken?.streamingDataPoToken,
                                includeVideo = true,
                            ) { signatures, nParameters ->
                                cipherEngine.decode(playerInfo.playerId, signatures, nParameters)
                            }
                        }.getOrElse { emptyList() }
                    val audioFormats =
                        decodedFormats
                            .filter { it.isAudio && !it.url.isNullOrBlank() }
                            .sortedBy { format -> format.url?.let { audioTrackRank(it, preferredAudioLanguage) } ?: Int.MAX_VALUE }
                    val videoFormats = decodedFormats.filter { !it.isAudio && !it.url.isNullOrBlank() }
                    if (audioFormats.isEmpty() || session != Triple(cookie, authUser, pageId)) return null

                    val sampleUrl = audioFormats.firstNotNullOfOrNull { it.url } ?: return null
                    if (!is403Url(sampleUrl)) {
                        val label =
                            "Metrolist · ${client.clientName}" +
                                if (poToken != null) " · PoToken" else ""
                        ExtractSource.record(videoId, label)
                        Logger.i(TAG, "Stream extracted via $label for $videoId (${audioFormats.size} audio, ${videoFormats.size} video)")
                        return MetrolistExtractOutcome(
                            response =
                                response.copy(
                                    streamingData =
                                        streamingData.copy(
                                            formats = emptyList(),
                                            adaptiveFormats = audioFormats + videoFormats,
                                        ),
                                ),
                            sourceLabel = label,
                        )
                    }
                    if (attempt == 0) {
                        Logger.w(TAG, "Metrolist[${client.clientName}] stream probe returned 403 for $videoId; refreshing cipher/token")
                        cipherEngine.invalidate()
                        if (poToken != null) poTokenProvider.invalidate()
                    }
                }
                return null
            }

            suspend fun tryDirectClient(
                client: YouTubeClient,
                label: String,
            ): MetrolistExtractOutcome? {
                val response =
                    metrolistPlayerRequest(
                        client = client,
                        videoId = videoId,
                        playlistId = playlistId,
                        cpn = cpn,
                        signatureTimestamp = null,
                        poToken = null,
                        requestVisitorData = activeVisitorData,
                        setLogin = false,
                    ) ?: return null

                if (response.videoDetails?.isLive == true) {
                    return MetrolistExtractOutcome(response, "live", isLiveDetected = true)
                }
                if (response.playabilityStatus.status != "OK") {
                    Logger.d(
                        TAG,
                        "Metrolist[$label] unplayable for $videoId: " +
                            "${response.playabilityStatus.status} (${response.playabilityStatus.reason})",
                    )
                    return null
                }
                val streamingData = response.streamingData ?: return null
                val rawFormats = streamingData.adaptiveFormats + streamingData.formats.orEmpty()
                val directReady =
                    rawFormats
                        .filter { format ->
                            val u = format.url
                            !u.isNullOrBlank() && !u.contains("&n=") && !u.contains("?n=")
                        }.map { format ->
                            val base = requireNotNull(format.url)
                            val withCpn =
                                if (base.contains("cpn=")) base else "$base&cpn=$cpn"
                            format.copy(
                                url = withCpn,
                                signatureCipher = null,
                                cipher = null,
                                contentLength = contentLengthOf(withCpn) ?: format.contentLength,
                            )
                        }
                val audioFormats =
                    directReady
                        .filter { it.isAudio }
                        .sortedBy { format -> format.url?.let { audioTrackRank(it, preferredAudioLanguage) } ?: Int.MAX_VALUE }
                val videoFormats = directReady.filter { !it.isAudio }
                if (audioFormats.isEmpty()) return null

                val sampleUrl = audioFormats.firstNotNullOfOrNull { it.url } ?: return null
                if (is403Url(sampleUrl)) {
                    Logger.d(TAG, "Metrolist[$label] stream probe returned 403 for $videoId")
                    return null
                }

                ExtractSource.record(videoId, label)
                Logger.i(TAG, "Stream extracted via $label for $videoId (${audioFormats.size} audio, ${videoFormats.size} video)")
                return MetrolistExtractOutcome(
                    response =
                        response.copy(
                            streamingData =
                                streamingData.copy(
                                    formats = emptyList(),
                                    adaptiveFormats = audioFormats + videoFormats,
                                ),
                        ),
                    sourceLabel = label,
                )
            }

            if (activeCookie != null) {
                tryWebClient(METROLIST_WEB_REMIX, setLogin = true)?.let { return@coroutineScope it }
                tryWebClient(METROLIST_WEB_CREATOR, setLogin = true)?.let { return@coroutineScope it }
                tryDirectClient(METROLIST_VISIONOS_0_1, "Metrolist · VISIONOS 0.1")?.let { return@coroutineScope it }
                tryDirectClient(METROLIST_ANDROID_KIDS, "Metrolist · ANDROID_KIDS")?.let { return@coroutineScope it }
            } else {
                tryDirectClient(METROLIST_VISIONOS_0_1, "Metrolist · VISIONOS 0.1")?.let { return@coroutineScope it }
                tryWebClient(METROLIST_WEB_REMIX, setLogin = false)?.let { return@coroutineScope it }
                tryDirectClient(METROLIST_ANDROID_KIDS, "Metrolist · ANDROID_KIDS")?.let { return@coroutineScope it }
            }
            null
        }

    /**
     * Metrolist last-resort fallback (`IOS_PRODUCER`, tokenless progressive itag 18).
     * Used only after all adaptive Metrolist, PipePipe, and BravePipe extractors fail.
     */
    internal suspend fun metrolistProgressiveFallback(
        videoId: String,
        cpn: String,
    ): PlayerResponse? {
        val activeVisitorData = ensureVisitorData()
        val response =
            metrolistPlayerRequest(
                client = METROLIST_IOS_PRODUCER,
                videoId = videoId,
                playlistId = null,
                cpn = cpn,
                signatureTimestamp = null,
                poToken = null,
                requestVisitorData = activeVisitorData,
                setLogin = false,
            ) ?: return null
        if (response.playabilityStatus.status != "OK") return null
        val streamingData = response.streamingData ?: return null
        val progressive =
            streamingData.formats
                .orEmpty()
                .filter { format ->
                    val u = format.url
                    !u.isNullOrBlank() &&
                        format.audioSampleRate != null &&
                        !u.contains("&n=") && !u.contains("?n=")
                }.map { format ->
                    val base = requireNotNull(format.url)
                    val withCpn = if (base.contains("cpn=")) base else "$base&cpn=$cpn"
                    format.copy(
                        url = withCpn,
                        signatureCipher = null,
                        cipher = null,
                        contentLength = contentLengthOf(withCpn) ?: format.contentLength,
                    )
                }
        val sampleUrl = progressive.firstNotNullOfOrNull { it.url } ?: return null
        if (is403Url(sampleUrl)) return null
        ExtractSource.record(videoId, "Metrolist · IOS_PRODUCER")
        Logger.i(TAG, "Stream extracted via Metrolist · IOS_PRODUCER progressive fallback for $videoId")
        return response.copy(
            streamingData = streamingData.copy(formats = progressive, adaptiveFormats = emptyList()),
        )
    }

    internal suspend fun uploadedTrackPlayer(
        videoId: String,
        playlistId: String?,
        cpn: String,
    ): PlayerResponse {
        val session = Triple(cookie, authUser, pageId)
        check(session.first?.let { youtubeMusicAuthorization(it) } != null) { "Sign in to YouTube Music to play this upload" }

        val cipherEngine = extractor.playbackCipherEngine
        val activeVisitorData = ensureVisitorData()
        var lastResponse: PlayerResponse? = null
        repeat(2) { attempt ->
            val playerInfo = cipherEngine.playerInfo()
            check(session == Triple(cookie, authUser, pageId)) { "YouTube account changed while resolving the upload" }
            val poToken =
                if (poTokenProvider.isSupported && !activeVisitorData.isNullOrBlank()) {
                    withTimeoutOrNull(PO_TOKEN_WAIT_TIMEOUT_MS) {
                        poTokenProvider.getPoToken(videoId, activeVisitorData, session.first)
                    }
                } else {
                    null
                }
            val response =
                metrolistPlayerRequest(
                    client = METROLIST_WEB_REMIX,
                    videoId = videoId,
                    playlistId = playlistId,
                    cpn = cpn,
                    signatureTimestamp = playerInfo?.signatureTimestamp,
                    poToken = null,
                    requestVisitorData = activeVisitorData,
                    setLogin = true,
                ) ?: player(WEB_REMIX, videoId, playlistId, cpn, playerInfo?.signatureTimestamp).body<PlayerResponse>()
            check(response.playabilityStatus.status == "OK") {
                response.playabilityStatus.reason ?: "YouTube Music could not play this upload (${response.playabilityStatus.status})"
            }

            val streamingData = checkNotNull(response.streamingData) { "YouTube Music returned no stream for this upload" }
            val audioFormats =
                (streamingData.adaptiveFormats + streamingData.formats.orEmpty()).decipherWebAudioFormats(
                    cpn = cpn,
                    poToken = poToken?.streamingDataPoToken,
                ) { signatures, nParameters ->
                    if (playerInfo != null) {
                        cipherEngine.decode(playerInfo.playerId, signatures, nParameters)
                    } else {
                        FaradayCipherEngine.DecodeResult(emptyMap(), emptyMap())
                    }
                }
            check(audioFormats.isNotEmpty()) { "YouTube Music returned no playable audio for this upload" }
            check(session == Triple(cookie, authUser, pageId)) { "YouTube account changed while resolving the upload" }
            val resolved =
                response.copy(
                    streamingData = streamingData.copy(hlsManifestUrl = null, formats = emptyList(), adaptiveFormats = audioFormats),
                )
            lastResponse = resolved
            val sampleUrl = audioFormats.firstNotNullOfOrNull { it.url }
            if (sampleUrl == null || !is403Url(sampleUrl)) {
                return resolved
            }
            if (attempt == 0) {
                Logger.w(TAG, "Upload stream probe returned 403 for $videoId; refreshing cipher table")
                cipherEngine.invalidate()
                if (poToken != null) poTokenProvider.invalidate()
            }
        }
        return checkNotNull(lastResponse) { "YouTube Music returned no playable audio for this upload" }
    }

    suspend fun pipedStreams(
        videoId: String,
        pipedInstance: String,
    ) = httpClient.get("$pipedInstance/streams/$videoId") {
        contentType(ContentType.Application.Json)
    }

    suspend fun getSuggestQuery(query: String) =
        httpClient.get("http://suggestqueries.google.com/complete/search") {
            contentType(ContentType.Application.Json)
            parameter("client", "firefox")
            parameter("ds", "yt")
            parameter("q", query)
        }

    suspend fun getYouTubeCaption(url: String) =
        httpClient.get(url) {
            contentType(ContentType.Text.Xml)
            headers {
                append(HttpHeaders.Accept, "text/xml; charset=UTF-8")
            }
        }

    suspend fun createYouTubePlaylist(
        title: String,
        listVideoId: List<String>?,
    ) = httpClient.post("playlist/create") {
        ytClient(WEB_REMIX, setLogin = true)
        setBody(
            CreatePlaylistBody(
                context = WEB_REMIX.toContext(locale, visitorData),
                title = title,
                videoIds = listVideoId,
            ),
        )
    }

    suspend fun editYouTubePlaylist(
        playlistId: String,
        title: String? = null,
    ) = httpClient.post("browse/edit_playlist") {
        ytClient(WEB_REMIX, setLogin = true)
        setBody(
            EditPlaylistBody(
                context = WEB_REMIX.toContext(locale, visitorData),
                playlistId = playlistId.removePrefix("VL"),
                actions =
                    listOf(
                        EditPlaylistBody.Action(
                            action = "ACTION_SET_PLAYLIST_NAME",
                            playlistName = title ?: "",
                        ),
                    ),
            ),
        )
    }

    /**
     * Step 1 of setting a playlist cover: reserve a resumable upload slot.
     *
     * The upload id is returned in the `x-guploader-uploadid` RESPONSE HEADER, not in the body —
     * the body is empty. This is Google's generic resumable-upload handshake, which is why the
     * host is music.youtube.com but the path is outside the usual /youtubei/v1 tree.
     */
    suspend fun getPlaylistThumbnailUploadSlot(contentLength: Int) =
        httpClient.post("https://music.youtube.com/playlist_image_upload/playlist_custom_thumbnail") {
            ytClient(WEB_REMIX, setLogin = true)
            headers {
                append("X-Goog-Upload-Command", "start")
                append("X-Goog-Upload-Protocol", "resumable")
                append("X-Goog-Upload-Header-Content-Length", contentLength.toString())
            }
        }

    /** Step 2: send the bytes and finalise, which answers with the blob id. */
    suspend fun uploadPlaylistThumbnail(
        uploadId: String,
        image: ByteArray,
    ) = httpClient.post("https://music.youtube.com/playlist_image_upload/playlist_custom_thumbnail") {
        ytClient(WEB_REMIX, setLogin = true)
        parameter("upload_id", uploadId)
        parameter("upload_protocol", "resumable")
        headers {
            append("X-Goog-Upload-Command", "upload, finalize")
            append("X-Goog-Upload-Offset", "0")
        }
        setBody(image)
    }

    /** Step 3: attach the uploaded blob to the playlist. */
    suspend fun setYouTubePlaylistCustomThumbnail(
        playlistId: String,
        blobId: String,
    ) = httpClient.post("browse/edit_playlist") {
        ytClient(WEB_REMIX, setLogin = true)
        setBody(
            EditPlaylistBody(
                context = WEB_REMIX.toContext(locale, visitorData),
                playlistId = playlistId.removePrefix("VL"),
                actions =
                    listOf(
                        EditPlaylistBody.Action(
                            action = "ACTION_SET_CUSTOM_THUMBNAIL",
                            addedCustomThumbnail =
                                EditPlaylistBody.AddedCustomThumbnail(
                                    playlistScottyEncryptedBlobId = blobId,
                                ),
                        ),
                    ),
            ),
        )
    }

    suspend fun addItemYouTubePlaylist(
        playlistId: String,
        videoId: String,
    ) = httpClient.post("browse/edit_playlist") {
        ytClient(WEB_REMIX, setLogin = true)
        setBody(
            EditPlaylistBody(
                context = WEB_REMIX.toContext(locale, visitorData),
                playlistId = playlistId.removePrefix("VL"),
                actions =
                    listOf(
                        EditPlaylistBody.Action(
                            playlistName = null,
                            action = "ACTION_ADD_VIDEO",
                            addedVideoId = videoId,
                        ),
                    ),
            ),
        )
    }

    suspend fun removeItemYouTubePlaylist(
        playlistId: String,
        videoId: String,
        setVideoId: String,
    ) = httpClient.post("browse/edit_playlist") {
        ytClient(WEB_REMIX, setLogin = true)
        setBody(
            EditPlaylistBody(
                context = WEB_REMIX.toContext(locale, visitorData),
                playlistId = playlistId.removePrefix("VL"),
                actions =
                    listOf(
                        EditPlaylistBody.Action(
                            action = "ACTION_REMOVE_VIDEO",
                            removedVideoId = videoId,
                            setVideoId = setVideoId,
                        ),
                    ),
            ),
        )
    }

    /**
     * Move a playlist item before another item.
     * @param playlistId The YouTube playlist ID
     * @param setVideoId The setVideoId of the item to move
     * @param movedSetVideoIdSuccessor The setVideoId of the item that should come AFTER the moved item.
     *        If null, the item is moved to the end of the playlist.
     */
    suspend fun moveItemYouTubePlaylist(
        playlistId: String,
        setVideoId: String,
        movedSetVideoIdSuccessor: String? = null,
    ) = httpClient.post("browse/edit_playlist") {
        ytClient(WEB_REMIX, setLogin = true)
        setBody(
            EditPlaylistBody(
                context = WEB_REMIX.toContext(locale, visitorData),
                playlistId = playlistId.removePrefix("VL"),
                actions =
                    listOf(
                        EditPlaylistBody.Action(
                            action = "ACTION_MOVE_VIDEO_BEFORE",
                            setVideoId = setVideoId,
                            movedSetVideoIdSuccessor = movedSetVideoIdSuccessor,
                        ),
                    ),
            ),
        )
    }

    /***
     * SponsorBlock testing
     * @author maxrave-dev
     */

    suspend fun getSkipSegments(videoId: String) =
        httpClient.get("https://sponsor.ajay.app/api/skipSegments/") {
            contentType(ContentType.Application.Json)
            parameter("videoID", videoId)
            parameter("category", "sponsor")
            parameter("category", "selfpromo")
            parameter("category", "interaction")
            parameter("category", "intro")
            parameter("category", "outro")
            parameter("category", "preview")
            parameter("category", "music_offtopic")
            parameter("category", "poi_highlight")
            parameter("category", "filler")
            parameter("service", "YouTube")
        }

    suspend fun checkForGithubReleaseUpdate() =
        httpClient.get("https://api.github.com/repos/maxrave-dev/SimpMusic/releases/latest") {
            contentType(ContentType.Application.Json)
        }

    suspend fun checkForFdroidUpdate() =
        httpClient.get("https://f-droid.org/api/v1/packages/com.maxrave.simpmusic") {
            contentType(ContentType.Application.Json)
        }

    suspend fun fdroidMetadata() =
        httpClient.get(
            "https://raw.githubusercontent.com/f-droid/fdroiddata/master/metadata/com.maxrave.simpmusic.yml",
        )

    /** AiSList's high-confidence list of AI channels, one `@handle` per line (CC BY-NC 4.0). */
    suspend fun aiArtistBlocklist() =
        httpClient.get(
            "https://raw.githubusercontent.com/Override92/AiSList/main/AiSList/aislist_blocklist.txt",
        )

    suspend fun playlist(playlistId: String) =
        httpClient.post("browse") {
            ytClient(WEB_REMIX, !cookie.isNullOrEmpty())
            setBody(
                BrowseBody(
                    context =
                        WEB_REMIX.toContext(
                            locale,
                            visitorData,
                        ),
                    browseId = playlistId,
                    params = "wAEB",
                ),
            )
            parameter("alt", "json")
        }

    suspend fun browse(
        client: YouTubeClient,
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null,
        countryCode: String? = null,
        setLogin: Boolean = false,
    ) = httpClient.post("browse") {
        ytClient(client, if (setLogin) true else cookie != "" && cookie != null, isUsingReferer = false)

        if (continuation != null && browseId != null) {
            setBody(
                BrowseBody(
                    context = client.toContext(locale, visitorData),
                    browseId = browseId.ifEmpty { null },
                    params = params,
                    continuation = continuation,
                ),
            )
        } else if (continuation != null) {
            setBody(
                BrowseBody(
                    context = client.toContext(locale, visitorData),
                    params = params,
                    continuation = continuation,
                ),
            )
        } else if (countryCode != null) {
            setBody(
                BrowseBody(
                    context = client.toContext(locale, visitorData),
                    browseId = if (browseId.isNullOrEmpty()) null else browseId,
                    params = params,
                    formData = FormData(listOf(countryCode)),
                ),
            )
        } else {
            setBody(
                BrowseBody(
                    context = client.toContext(locale, visitorData),
                    browseId = if (browseId.isNullOrEmpty()) null else browseId,
                    params = params,
                ),
            )
        }
    }

    /**
     * YouTube Music's radio builder page. ANDROID_MUSIC gets the multi-seed form with its tuning page
     * but refuses the web cookie (HTTP 400); WEB_REMIX takes the cookie but answers with the older
     * one-artist dialog. Unlike [browse], whether the cookie goes along is the caller's choice.
     */
    suspend fun radioBuilder(
        client: YouTubeClient,
        setLogin: Boolean,
    ) = httpClient.post("browse") {
        ytClient(client, setLogin, isUsingReferer = false)
        setBody(
            BrowseBody(
                context = client.toContext(locale, visitorData),
                browseId = "FEmusic_radio_builder",
            ),
        )
    }

    suspend fun nextCustom(
        client: YouTubeClient,
        videoId: String,
    ) = httpClient.post("next") {
        ytClient(client, setLogin = !cookie.isNullOrEmpty())
        setBody(
            BrowseBody(
                context = client.toContext(locale, visitorData),
                browseId = null,
                params = "wAEB",
                enablePersistentPlaylistPanel = true,
                isAudioOnly = true,
                tunerSettingValue = "AUTOMIX_SETTING_NORMAL",
                playlistId = "RDAMVM$videoId",
                watchEndpointMusicSupportedConfigs =
                    WatchEndpoint.WatchEndpointMusicSupportedConfigs(
                        WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig(
                            musicVideoType = "MUSIC_VIDEO_TYPE_ATV",
                        ),
                    ),
            ),
        )
        parameter("alt", "json")
    }

    suspend fun nextCtoken(
        client: YouTubeClient,
        continuation: String,
    ) = httpClient.post("browse") {
        ytClient(client, setLogin = true)
        parameter("ctoken", continuation)
        parameter("continuation", continuation)
        parameter("type", "next")
        parameter("prettyPrint", false)
        setBody(
            BrowseBody(
                context = client.toContext(locale, visitorData),
            ),
        )
    }

    suspend fun next(
        client: YouTubeClient,
        videoId: String?,
        playlistId: String?,
        playlistSetVideoId: String?,
        index: Int?,
        params: String?,
        continuation: String? = null,
    ) = httpClient.post("next") {
        ytClient(client, setLogin = true)
        setBody(
            NextBody(
                context = client.toContext(locale, visitorData),
                videoId = videoId,
                playlistId = playlistId,
                playlistSetVideoId = playlistSetVideoId,
                index = index,
                params = params,
                continuation = continuation,
            ),
        )
    }

    // Comment writes go out as YouTube Music's own web client does, signed in.
    suspend fun createComment(
        createCommentParams: String,
        text: String,
    ) = httpClient.post("comment/create_comment") {
        ytClient(WEB_REMIX, setLogin = true)
        setBody(
            CreateCommentBody(
                context = WEB_REMIX.toContext(locale, visitorData),
                createCommentParams = createCommentParams,
                commentText = text,
            ),
        )
    }

    suspend fun createCommentReply(
        createReplyParams: String,
        text: String,
    ) = httpClient.post("comment/create_comment_reply") {
        ytClient(WEB_REMIX, setLogin = true)
        setBody(
            CreateCommentReplyBody(
                context = WEB_REMIX.toContext(locale, visitorData),
                createReplyParams = createReplyParams,
                commentText = text,
            ),
        )
    }

    suspend fun performCommentAction(action: String) =
        httpClient.post("comment/perform_comment_action") {
            ytClient(WEB_REMIX, setLogin = true)
            setBody(
                PerformCommentActionBody(
                    context = WEB_REMIX.toContext(locale, visitorData),
                    actions = listOf(action),
                ),
            )
        }

    suspend fun getSearchSuggestions(
        client: YouTubeClient,
        input: String,
    ) = httpClient.post("music/get_search_suggestions") {
        ytClient(client, setLogin = !cookie.isNullOrEmpty())
        setBody(
            GetSearchSuggestionsBody(
                context = client.toContext(locale, visitorData),
                input = input,
            ),
        )
    }

    suspend fun resolveUrl(
        client: YouTubeClient,
        url: String,
    ) = httpClient.post("navigation/resolve_url") {
        ytClient(client)
        setBody(
            ResolveUrlBody(
                context = client.toContext(locale, visitorData),
                url = url,
            ),
        )
    }

    suspend fun getQueue(
        client: YouTubeClient,
        videoIds: List<String>?,
        playlistId: String?,
    ) = httpClient.post("music/get_queue") {
        ytClient(client, setLogin = !cookie.isNullOrEmpty())
        setBody(
            GetQueueBody(
                context = client.toContext(locale, visitorData),
                videoIds = videoIds,
                playlistId = playlistId,
            ),
        )
    }

    suspend fun getSwJsData() = httpClient.get("https://music.youtube.com/sw.js_data")

    /**
     * Signed only with the sign-in passed in. ytClient signs with this client's own fields, which are still empty
     * until the startup collectors fill them, and YouTube answers such a request as signed out.
     */
    @OptIn(ExperimentalTime::class)
    suspend fun accountMenu(
        client: YouTubeClient,
        cookie: String,
        authUser: Int,
        pageId: String?,
    ) = httpClient.post("account/account_menu") {
        ytClient(client)
        val cookies = parseCookieString(cookie)
        headers {
            set("X-Goog-Authuser", authUser.toString())
            if (pageId == null) remove("X-Goog-Pageid") else set("X-Goog-Pageid", pageId)
            set("Cookie", cookie)
            (cookies["SAPISID"] ?: cookies["__Secure-3PAPISID"])?.let { sapisid ->
                val currentTime = now().toInstant(TimeZone.currentSystemDefault()).epochSeconds / 1000
                set("Authorization", "SAPISIDHASH ${currentTime}_${sha1("$currentTime $sapisid https://music.youtube.com")}")
            }
        }
        setBody(AccountMenuBody(client.toContext(locale, visitorData)))
    }

    suspend fun getAccountSwitcherEndpoint(customCookie: String? = null) =
        httpClient.get("https://music.youtube.com/getAccountSwitcherEndpoint") {
            ytClient(WEB_REMIX, setLogin = true, customCookie = customCookie)
        }

    suspend fun scrapeYouTube(videoId: String) =
        httpClient.get("https://www.youtube.com/watch?v=$videoId") {
            headers {
                append(HttpHeaders.AcceptLanguage, locale.hl)
                append(HttpHeaders.ContentLanguage, locale.gl)
            }
        }

    @OptIn(ExperimentalTime::class)
    suspend fun initPlayback(
        url: String,
        cpn: String,
        customParams: Map<String, String>? = null,
        playlistId: String?,
    ) = httpClient.get(url) {
        ytClient(WEB_REMIX, true)
        headers {
            append("X-Goog-Event-Time", now().toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds().toString())
            append("X-Goog-Request-Time", now().toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds().toString())
        }
        parameter("ver", "2")
        parameter("c", "WEB_REMIX")
        parameter("cpn", cpn)
        customParams?.forEach { (key, value) ->
            parameter(key, value)
        }
        if (playlistId != null) {
            parameter("list", playlistId)
            parameter("referrer", "https://music.youtube.com/playlist?list=$playlistId")
        }
    }

    @OptIn(ExperimentalTime::class)
    suspend fun atr(
        url: String,
        cpn: String,
        customParams: Map<String, String>? = null,
        playlistId: String?,
    ) = httpClient.post(url) {
        ytClient(WEB_REMIX, true)
        headers {
            append("X-Goog-Event-Time", now().toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds().toString())
            append("X-Goog-Request-Time", now().toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds().toString())
        }
        parameter("cpn", cpn)
        customParams?.forEach { (key, value) ->
            parameter(key, value)
        }
        if (playlistId != null) {
            parameter("list", playlistId)
            parameter("referrer", "https://music.youtube.com/playlist?list=$playlistId")
        }
    }

    suspend fun subscribeChannel(channelId: String) =
        httpClient.post("subscription/subscribe") {
            ytClient(WEB_REMIX, true)
            setBody(
                SubscribeBody(
                    context = WEB_REMIX.toContext(locale, visitorData),
                    channelIds = listOf(channelId),
                ),
            )
        }

    suspend fun unsubscribeChannel(channelId: String) =
        httpClient.post("subscription/unsubscribe") {
            ytClient(WEB_REMIX, true)
            setBody(
                SubscribeBody(
                    context = WEB_REMIX.toContext(locale, visitorData),
                    channelIds = listOf(channelId),
                ),
            )
        }

    suspend fun addToLiked(videoId: String) =
        httpClient.post("like/like") {
            ytClient(WEB_REMIX, true)
            setBody(
                LikeBody(
                    context = WEB_REMIX.toContext(locale, visitorData),
                    target = LikeBody.Target(videoId),
                ),
            )
        }

    suspend fun addToDisliked(videoId: String) =
        httpClient.post("like/dislike") {
            ytClient(WEB_REMIX, true)
            setBody(
                LikeBody(
                    context = WEB_REMIX.toContext(locale, visitorData),
                    target = LikeBody.Target(videoId),
                ),
            )
        }

    suspend fun removeFromLiked(videoId: String) =
        httpClient.post("like/removelike") {
            ytClient(WEB_REMIX, true)
            setBody(
                LikeBody(
                    context = WEB_REMIX.toContext(locale, visitorData),
                    target = LikeBody.Target(videoId),
                ),
            )
        }

    private fun HttpRequestBuilder.applyMediaHeaders(
        url: String,
        fallbackUserAgent: String? = null,
    ) {
        val mediaHeaders = mediaRequestHeaders(url)
        if (mediaHeaders.isNotEmpty()) {
            mediaHeaders.forEach { (name, value) ->
                header(name, value)
            }
        } else if (fallbackUserAgent != null && !YouTubeStreamUrl.isTrustedPlaybackEndpoint(url)) {
            header(HttpHeaders.UserAgent, fallbackUserAgent)
        }
    }

    private data class RangeChunkResult(
        val totalBytes: Long,
        val receivedBytes: Long,
        val isPartial: Boolean,
    )

    private suspend fun HttpClient.fetchBoundedChunk(
        initialUrl: String,
        start: Long,
        end: Long,
        targetPath: Path,
        maxRetries: Int,
        onBytesDelta: (Long) -> Unit = {},
    ): RangeChunkResult {
        val fileSystem = FileSystem.SYSTEM
        val startedTrusted = YouTubeStreamUrl.isTrustedPlaybackEndpoint(initialUrl)
        var lastError: Throwable? = null

        repeat(maxRetries + 1) { attempt ->
            if (attempt > 0) {
                runCatching { if (fileSystem.exists(targetPath)) fileSystem.delete(targetPath) }
                val delayMs = (500L * (1L shl (attempt - 1))).coerceAtMost(10_000L)
                delay(delayMs)
            }
            try {
                var currentUrl = initialUrl
                var redirects = 0
                while (true) {
                    var nextRedirect: String? = null
                    val result =
                        prepareGet(currentUrl) {
                            applyMediaHeaders(currentUrl, DOWNLOAD_USER_AGENT)
                            header(HttpHeaders.Range, "bytes=$start-$end")
                            header(HttpHeaders.AcceptEncoding, "identity")
                        }.execute { response ->
                            val channel = response.bodyAsChannel()
                            try {
                                val code = response.status.value
                                if (code in 300..399) {
                                    val location = response.headers[HttpHeaders.Location]
                                        ?: error("Audio redirect location is missing")
                                    val resolved = URLBuilder(currentUrl).takeFrom(location).buildString()
                                    if (startedTrusted && !YouTubeStreamUrl.isTrustedPlaybackEndpoint(resolved)) {
                                        throw IOException("Blocked untrusted redirect during media download")
                                    }
                                    nextRedirect = resolved
                                    return@execute null
                                }
                                val isPartial = response.status == HttpStatusCode.PartialContent
                                if (code >= 400) {
                                    throw IOException("Audio range request failed with HTTP $code")
                                }
                                check(isPartial || (start == 0L && response.status == HttpStatusCode.OK)) {
                                    "Unexpected HTTP $code for range bytes=$start-$end"
                                }
                                val contentLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                                val totalBytes: Long
                                val expectedChunkBytes: Long?
                                if (isPartial) {
                                    val rangeMatch =
                                        AUDIO_CONTENT_RANGE_REGEX.matchEntire(
                                            response.headers[HttpHeaders.ContentRange].orEmpty().trim(),
                                        ) ?: error("Missing or invalid Content-Range header")
                                    val rangeStart = rangeMatch.groupValues[1].toLong()
                                    val rangeEnd = rangeMatch.groupValues[2].toLong()
                                    totalBytes = rangeMatch.groupValues[3].toLong()
                                    check(rangeStart == start && rangeEnd >= rangeStart && totalBytes > start) {
                                        "Mismatched Content-Range $rangeStart-$rangeEnd/$totalBytes for $start-$end"
                                    }
                                    expectedChunkBytes = rangeEnd - rangeStart + 1L
                                } else {
                                    totalBytes = contentLength ?: -1L
                                    expectedChunkBytes = contentLength
                                }

                                val buffer = ByteArray(64 * 1024)
                                var received = 0L
                                fileSystem.sink(targetPath).buffer().use { sink ->
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val count = channel.readAvailable(buffer, 0, buffer.size)
                                        if (count < 0) break
                                        if (count == 0) continue
                                        sink.write(buffer, 0, count)
                                        received += count
                                        onBytesDelta(count.toLong())
                                    }
                                }
                                check(expectedChunkBytes == null || received == expectedChunkBytes) {
                                    "Incomplete audio chunk: got $received of $expectedChunkBytes bytes"
                                }
                                RangeChunkResult(
                                    totalBytes = if (totalBytes > 0L) totalBytes else received,
                                    receivedBytes = received,
                                    isPartial = isPartial,
                                )
                            } finally {
                                channel.cancel(null)
                            }
                        }
                    val target = nextRedirect ?: return requireNotNull(result)
                    check(redirects < MAX_MEDIA_REDIRECTS) { "Exceeded redirect limit during audio download" }
                    redirects++
                    currentUrl = target
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                Logger.d(TAG, "Chunk $start-$end attempt $attempt failed: ${e.message}")
            }
        }
        throw lastError ?: IOException("Failed to download chunk $start-$end")
    }

    /**
     * Downloads an audio/video media stream using Metrolist's bounded 1 MiB HTTP Range strategy
     * (`Range: bytes=start-end`, `Accept-Encoding: identity`, manual trusted-redirect validation,
     * and up to [parallelDownloads] concurrent 1 MiB range fetches).
     */
    fun download(
        url: String,
        pathString: String,
        maxRetries: Int = 3,
        parallelDownloads: Int = DEFAULT_PARALLEL_DOWNLOADS,
    ): Flow<Triple<Boolean, Float, Int>> =
        channelFlow {
            val fileSystem = FileSystem.SYSTEM
            val path = pathString.toPath()
            val tempDir = path.parent?.let { it / "temp_chunks_${path.name}" }
                ?: throw IllegalArgumentException("Path has no parent")

            try {
                fileSystem.createDirectories(tempDir)
                val firstChunkPath = tempDir / "chunk_0.tmp"
                val client = getDownloadClient()
                val first =
                    client.fetchBoundedChunk(
                        initialUrl = url,
                        start = 0L,
                        end = CHUNK_SIZE - 1L,
                        targetPath = firstChunkPath,
                        maxRetries = maxRetries,
                    )
                val totalBytes = first.totalBytes
                var downloadedBytes = first.receivedBytes
                if (totalBytes > 0L) {
                    trySend(Triple(false, (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f), 0))
                }

                if (!first.isPartial || downloadedBytes >= totalBytes) {
                    fileSystem.sink(path).buffer().use { finalSink ->
                        fileSystem.source(firstChunkPath).use { source ->
                            finalSink.writeAll(source)
                        }
                    }
                    runCatching { fileSystem.deleteRecursively(tempDir) }
                    Logger.d(TAG, "Bounded download completed in 1 request: $downloadedBytes bytes")
                    trySend(Triple(true, 1f, 0))
                    return@channelFlow
                }

                val chunkFiles = mutableListOf(firstChunkPath)
                val remainingRanges = mutableListOf<Triple<Int, Long, Long>>()
                var cursor = downloadedBytes
                var index = 1
                while (cursor < totalBytes) {
                    val end = minOf(cursor + CHUNK_SIZE - 1L, totalBytes - 1L)
                    remainingRanges += Triple(index, cursor, end)
                    chunkFiles += tempDir / "chunk_$index.tmp"
                    cursor = end + 1L
                    index++
                }

                val batchSize = parallelDownloads.coerceAtLeast(1)
                val progressMutex = Mutex()
                for (batch in remainingRanges.chunked(batchSize)) {
                    coroutineScope {
                        batch
                            .map { (chunkIdx, start, end) ->
                                async {
                                    val chunkPath = tempDir / "chunk_$chunkIdx.tmp"
                                    val result =
                                        client.fetchBoundedChunk(
                                            initialUrl = url,
                                            start = start,
                                            end = end,
                                            targetPath = chunkPath,
                                            maxRetries = maxRetries,
                                        )
                                    progressMutex.withLock {
                                        downloadedBytes += result.receivedBytes
                                        val progress = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                        trySend(Triple(false, progress, 0))
                                    }
                                }
                            }.awaitAll()
                    }
                }

                fileSystem.sink(path).buffer().use { finalSink ->
                    chunkFiles.forEach { chunkFile ->
                        if (fileSystem.exists(chunkFile)) {
                            fileSystem.source(chunkFile).use { source ->
                                finalSink.writeAll(source)
                            }
                            fileSystem.delete(chunkFile)
                        }
                    }
                }
                runCatching { fileSystem.deleteRecursively(tempDir) }
                Logger.d(TAG, "Bounded parallel download completed: $downloadedBytes / $totalBytes bytes")
                trySend(Triple(true, 1f, 0))
            } catch (e: CancellationException) {
                runCatching { if (fileSystem.exists(tempDir)) fileSystem.deleteRecursively(tempDir) }
                throw e
            } catch (e: Exception) {
                Logger.e(TAG, "Bounded download failed: ${e.message}")
                runCatching { if (fileSystem.exists(tempDir)) fileSystem.deleteRecursively(tempDir) }
                trySend(Triple(true, 0f, 0))
            }
        }

    suspend fun is403Url(url: String): Boolean {
        return try {
            val client = getMediaProbeClient()
            val startedTrustedMedia = YouTubeStreamUrl.isTrustedPlaybackEndpoint(url)
            var currentUrl = url
            repeat(6) {
                val response =
                    client.head(currentUrl) {
                        applyMediaHeaders(currentUrl)
                        header(HttpHeaders.AcceptEncoding, "identity")
                    }
                val code = response.status.value
                if (code in 300..399) {
                    val location = response.headers[HttpHeaders.Location] ?: return true
                    val resolved = URLBuilder(currentUrl).takeFrom(location).buildString()
                    if (startedTrustedMedia && !YouTubeStreamUrl.isTrustedPlaybackEndpoint(resolved)) {
                        Logger.w("Auth", "Blocked untrusted redirect while probing media stream")
                        return true
                    }
                    currentUrl = resolved
                    return@repeat
                }
                if (code in 200..299) return false
                // Some GVS edges reject HEAD with 403/405 while accepting bounded Range GET requests.
                if (code == 403 || code == 405) {
                    val rangeOk =
                        client
                            .prepareGet(currentUrl) {
                                applyMediaHeaders(currentUrl)
                                header(HttpHeaders.Range, "bytes=0-0")
                                header(HttpHeaders.AcceptEncoding, "identity")
                            }.execute { getResp ->
                                getResp.bodyAsChannel().cancel(null)
                                getResp.status.value in 200..299
                            }
                    return !rangeOk
                }
                return code in 400..499
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.d(TAG, "Media URL probe failed: ${e.message}")
            true
        }
    }

    suspend fun getTidalOAuthToken() =
        httpClient.submitForm(
            url = TIDAL_AUTH_URL,
            formParameters =
                Parameters.build {
                    append("client_id", tidalClientId)
                    append("client_secret", tidalClientSecret)
                    append("grant_type", "client_credentials")
                },
        )

    suspend fun searchTidalId(
        token: String,
        query: String,
    ) = httpClient.get(TIDAL_SEARCH_URL) {
        // The web player's headers, as in the owner's working curl. Accept-Encoding is left to the
        // ContentEncoding plugin (br, gzip, deflate): asking for zstd by hand would get a body it cannot decode.
        // ContentNegotiation adds an Accept for every converter it has (protobuf, xml); this asks for JSON only.
        exclude(ContentType.Application.ProtoBuf, ContentType.Text.Xml)
        header("Accept", "application/json")
        header("Accept-Language", "vi,en-US;q=0.9,en;q=0.8")
        userAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15; rv:160.0) Gecko/20100101 Firefox/160.0")
        header("Authorization", "Bearer $token")
        header("x-tidal-client-version", "2026.11.19")
        header("x-tidal-token", tidalClientId)
        // The web player's own parameters, in its order. Since about 2026-11-20 Tidal answers the old set
        // (query, types=TRACKS, limit=5, countryCode, ...) with an empty 429 from CloudFront whatever the
        // headers or token, while this set answers 200 with the same audioAnalysisAttributes.
        parameter("includeContributors", true)
        parameter("includeDidYouMean", true)
        parameter("includeUserPlaylists", true)
        // Picked at random each time: one fixed query string is what started getting 429s.
        parameter("limit", listOf(4, 6, 8, 10).random())
        parameter("query", query)
        parameter("supportsUserData", true)
        parameter("types", "TRACKS")
        parameter("countryCode", "US")
        parameter("locale", "en_US")
        parameter("deviceType", "BROWSER")
    }

    /**
     * Fetch the remote app config (TIDAL credentials) from GitHub raw.
     *
     * raw.githubusercontent.com serves .json files as `text/plain`, so Ktor's
     * ContentNegotiation will not auto-deserialize the body. We read it as text and parse
     * it explicitly with [normalJson] (which ignores unknown keys for forward-compat).
     */
    suspend fun getTidalRemoteConfig(dev: Boolean = false): RemoteConfig {
        val text =
            httpClient
                .get(if (dev) REMOTE_CONFIG_DEV_URL else TIDAL_REMOTE_CONFIG_URL) {
                    accept(ContentType.Application.Json)
                }.bodyAsText()
        return normalJson.decodeFromString(RemoteConfig.serializer(), text)
    }

    companion object {
        private const val TIDAL_AUTH_URL = "https://auth.tidal.com/v1/oauth2/token"
        private const val TIDAL_SEARCH_URL = "https://tidal.com/v2/client-search/"

        // Remote config (TIDAL credentials) hosted on GitHub raw, fetched on each app launch.
        // Credentials are NOT hard-coded in source — they live only in this remote file,
        // kept in a separate repo (simpmusic-files) so the main repo stays credential-free.
        const val TIDAL_REMOTE_CONFIG_URL =
            "https://raw.githubusercontent.com/maxrave-dev/simpmusic-files/refs/heads/main/remote-config.json"

        // Read by dev builds only, so a banner can be tried out without any real user seeing it.
        const val REMOTE_CONFIG_DEV_URL =
            "https://raw.githubusercontent.com/maxrave-dev/simpmusic-files/refs/heads/main/remote-config-dev.json"
    }
}

expect fun getCountry(): String

expect fun getLanguage(): String

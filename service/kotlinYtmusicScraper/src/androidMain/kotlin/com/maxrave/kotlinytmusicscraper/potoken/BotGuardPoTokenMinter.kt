package com.maxrave.kotlinytmusicscraper.potoken

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.maxrave.logger.Logger
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.milliseconds

/**
 * On-device Android BotGuard PO token minter ported from Metrolist.
 *
 * Uses a headless WebView to execute YouTube's web BotGuard attestation challenge (paired with the
 * watch page's EVENT_ID), obtain a short-lived integrity token from `/api/jnn/v1/GenerateIT`, and
 * mint visitor-bound (`playerRequestPoToken`) and video-bound (`streamingDataPoToken`) tokens.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class BotGuardPoTokenMinter private constructor(
    private val webView: WebView,
    private val httpClient: OkHttpClient,
    private val visitorData: String,
    private val cookie: String?,
    private val challengeVideoId: String,
    private val initialization: CancellableContinuation<BotGuardPoTokenMinter>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initializationCompleted = AtomicBoolean(false)
    private val requestCounter = AtomicLong()
    private val pendingTokens = ConcurrentHashMap<String, CancellableContinuation<String>>()
    private val exceptionHandler = CoroutineExceptionHandler { _, error -> failInitialization(error) }

    // BotGuard fingerprints the real engine and platform; tokens minted under a UA claiming another
    // one get a 403 from googlevideo after the first ~1 MB, so the view and its requests keep the
    // WebView's own UA.
    private val userAgent: String = webView.settings.userAgentString

    @Volatile
    var expiresAtMs = Long.MAX_VALUE
        private set

    @Volatile
    private var initializationStage = "bootstrap"

    @Volatile
    private var closed = false

    @Volatile
    var isDead = false
        private set

    init {
        webView.settings.apply {
            javaScriptEnabled = true
            blockNetworkLoads = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
        }
        webView.addJavascriptInterface(this, JS_INTERFACE)
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient =
            object : WebViewClient() {
                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail,
                ): Boolean {
                    isDead = true
                    val error = PoTokenException("BotGuard WebView renderer exited")
                    failInitialization(error)
                    failPendingTokens(error)
                    return true
                }
            }
    }

    val isExpired: Boolean
        get() = System.currentTimeMillis() >= expiresAtMs

    private fun initialize() {
        val data = PO_TOKEN_HTML.replaceFirst("</script>", "\n$JS_INTERFACE.downloadAndRunBotguard()</script>")
        initializationStage = "bootstrap"
        webView.loadDataWithBaseURL("https://www.youtube.com", data, "text/html", "utf-8", null)
    }

    @JavascriptInterface
    fun downloadAndRunBotguard() {
        initializationStage = "challenge-request"
        requestWebPageChallenge(::runBotGuardChallenge)
    }

    private fun runBotGuardChallenge(attestation: WebPageAttestationContext) {
        initializationStage = "interpreter-request"
        requestInterpreter(parseAttestationInterpreterUrl(attestation.challenge)) { interpreterJavascript ->
            initializationStage = "challenge-javascript"
            val challengeData = parseAttestationChallengeData(attestation.challenge, interpreterJavascript)
            val eventId = Json.encodeToString(String.serializer(), attestation.eventId)
            postOnMain {
                if (closed || isDead) return@postOnMain
                webView.evaluateJavascript(
                    """
                    try {
                        globalThis.yt = { config_: { EVENT_ID: $eventId } };
                        window.yt = globalThis.yt;
                        const data = $challengeData;
                        runBotGuard(data).then(function(result) {
                            globalThis.webPoSignalOutput = result.webPoSignalOutput;
                            $JS_INTERFACE.onRunBotguardResult(result.botguardResponse);
                        }).catch(function(error) {
                            $JS_INTERFACE.onJsInitializationError(String(error));
                        });
                    } catch (error) {
                        $JS_INTERFACE.onJsInitializationError(String(error));
                    }
                    """.trimIndent(),
                    null,
                )
            }
        }
    }

    @JavascriptInterface
    fun onRunBotguardResult(botguardResponse: String) {
        initializationStage = "integrity-request"
        requestBotGuard(
            url = "https://www.youtube.com/api/jnn/v1/GenerateIT",
            data = "[\"$REQUEST_KEY\",${Json.encodeToString(String.serializer(), botguardResponse)}]",
        ) { responseBody ->
            initializationStage = "minter-javascript"
            val integrity = parseIntegrityTokenData(responseBody)
            expiresAtMs = System.currentTimeMillis() + (integrity.lifetimeSeconds - EXPIRY_MARGIN_SECONDS).coerceAtLeast(60L) * 1000L
            postOnMain {
                if (closed || isDead) return@postOnMain
                webView.evaluateJavascript(
                    """
                    try {
                        globalThis.integrityToken = ${integrity.tokenJavaScript};
                        createPoTokenMinter(webPoSignalOutput, integrityToken).then(function() {
                            $JS_INTERFACE.onMinterCreated();
                        }).catch(function(error) {
                            $JS_INTERFACE.onJsInitializationError(String(error));
                        });
                    } catch (error) {
                        $JS_INTERFACE.onJsInitializationError(String(error));
                    }
                    """.trimIndent(),
                    null,
                )
            }
        }
    }

    @JavascriptInterface
    fun onJsInitializationProgress(stage: String) {
        if (stage in setOf("empty", "invalid", "factory", "await", "result")) {
            initializationStage = "minter-$stage"
        }
    }

    @JavascriptInterface
    fun onMinterCreated() {
        initializationStage = "ready"
        if (initializationCompleted.compareAndSet(false, true) && initialization.isActive) {
            initialization.resume(this)
        }
    }

    @JavascriptInterface
    fun onJsInitializationError(error: String) {
        initializationStage =
            when {
                error.contains("minter factory is unavailable") -> "minter-factory-unavailable"
                error.contains("minter is unavailable") -> "minter-unavailable"
                else -> "minter-evaluation"
            }
        failInitialization(PoTokenException("BotGuard JavaScript initialization failed"))
    }

    suspend fun generate(identifier: String): String {
        if (closed || isDead || isExpired) throw PoTokenException("BotGuard minter is unavailable")
        val requestKey = "${requestCounter.incrementAndGet()}"
        return try {
            withTimeout(GENERATE_TIMEOUT_MS.milliseconds) {
                suspendCancellableCoroutine { continuation ->
                    pendingTokens[requestKey] = continuation
                    continuation.invokeOnCancellation { pendingTokens.remove(requestKey) }
                    postOnMain {
                        if (closed || isDead) {
                            pendingTokens.remove(requestKey)?.resumeWithException(PoTokenException("BotGuard minter closed"))
                            return@postOnMain
                        }
                        webView.evaluateJavascript(
                            """
                            (function() {
                                const requestKey = "$requestKey";
                                try {
                                    obtainPoToken(${stringToU8(identifier)}).then(function(token) {
                                        $JS_INTERFACE.onTokenResult(requestKey, token.join(","));
                                    }).catch(function(error) {
                                        $JS_INTERFACE.onTokenError(requestKey, String(error));
                                    });
                                } catch (error) {
                                    $JS_INTERFACE.onTokenError(requestKey, String(error));
                                }
                            })();
                            """.trimIndent(),
                            null,
                        )
                    }
                }
            }
        } catch (error: TimeoutCancellationException) {
            isDead = true
            pendingTokens.remove(requestKey)
            throw PoTokenException("BotGuard token generation timed out")
        }
    }

    @JavascriptInterface
    fun onTokenResult(
        requestKey: String,
        tokenBytes: String,
    ) {
        val continuation = pendingTokens.remove(requestKey) ?: return
        runCatching { u8ToBase64(tokenBytes) }
            .onSuccess { continuation.resume(it) }
            .onFailure { continuation.resumeWithException(it) }
    }

    @JavascriptInterface
    fun onTokenError(
        requestKey: String,
        error: String,
    ) {
        pendingTokens.remove(requestKey)?.resumeWithException(PoTokenException(error))
    }

    private fun requestBotGuard(
        url: String,
        data: String,
        onSuccess: (String) -> Unit,
    ) {
        scope.launch(exceptionHandler) {
            val contentType = "application/json+protobuf"
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .header("Content-Type", contentType)
                    .header("x-goog-api-key", GOOGLE_API_KEY)
                    .header("x-user-agent", "grpc-web-javascript/0.1")
                    .post(data.toRequestBody(contentType.toMediaType()))
                    .build()
            val body =
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw PoTokenException("BotGuard request failed with HTTP ${response.code}")
                    }
                    response.body.readLimited(BOTGUARD_BODY_LIMIT_BYTES).takeIf { it.isNotBlank() }
                        ?: throw PoTokenException("BotGuard returned an empty response")
                }
            onSuccess(body)
        }
    }

    private fun requestWebPageChallenge(onSuccess: (WebPageAttestationContext) -> Unit) {
        scope.launch(exceptionHandler) {
            val url =
                requireNotNull(WEB_PAGE_URL.toHttpUrlOrNull())
                    .newBuilder()
                    .addQueryParameter("v", challengeVideoId)
                    .addQueryParameter("app", "desktop")
                    .build()
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "text/html")
                    .header("X-Goog-Visitor-Id", visitorData)
                    .header("Cookie", listOfNotNull(cookie?.takeIf(String::isNotBlank), CONSENT_COOKIE).joinToString("; "))
                    .get()
                    .build()
            val webPage =
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw PoTokenException("BotGuard web page request failed with HTTP ${response.code}")
                    }
                    response.body.readLimited(WATCH_PAGE_BODY_LIMIT_BYTES).takeIf { it.isNotBlank() }
                        ?: throw PoTokenException("BotGuard web page request returned an empty response")
                }
            initializationStage = "challenge-parse"
            onSuccess(parseWebPageAttestationContext(webPage))
        }
    }

    private fun requestInterpreter(
        interpreterUrl: String,
        onSuccess: (String) -> Unit,
    ) {
        scope.launch(exceptionHandler) {
            val url =
                requireTrustedAttestationInterpreterUrl(interpreterUrl).toHttpUrlOrNull()
                    ?: throw PoTokenException("BotGuard returned an invalid interpreter URL")
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .get()
                    .build()
            val body =
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw PoTokenException("BotGuard interpreter request failed with HTTP ${response.code}")
                    }
                    response.body.readLimited(INTERPRETER_BODY_LIMIT_BYTES).takeIf { it.isNotBlank() }
                        ?: throw PoTokenException("BotGuard returned an empty interpreter")
                }
            onSuccess(body)
        }
    }

    private fun failInitialization(error: Throwable) {
        close()
        if (initializationCompleted.compareAndSet(false, true) && initialization.isActive) {
            initialization.resumeWithException(error)
        }
    }

    private fun failPendingTokens(error: Throwable) {
        pendingTokens.values.forEach { continuation ->
            if (continuation.isActive) continuation.resumeWithException(error)
        }
        pendingTokens.clear()
    }

    fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        failPendingTokens(PoTokenException("BotGuard minter closed"))
        postOnMain { destroyWebView() }
    }

    private fun destroyWebView() {
        runCatching {
            webView.loadUrl("about:blank")
            webView.removeJavascriptInterface(JS_INTERFACE)
            webView.removeAllViews()
            webView.destroy()
        }
    }

    companion object {
        private const val TAG = "BotGuardPoTokenMinter"
        private const val JS_INTERFACE = "PoTokenBridge"
        private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        private const val WEB_PAGE_URL = "https://www.youtube.com/watch"
        private const val CONSENT_COOKIE = "SOCS=CAI"
        private const val GOOGLE_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
        private const val INITIALIZATION_TIMEOUT_MS = 17_000L
        private const val GENERATE_TIMEOUT_MS = 5_000L
        private const val EXPIRY_MARGIN_SECONDS = 600L
        private const val BOTGUARD_BODY_LIMIT_BYTES = 1 * 1024 * 1024
        private const val WATCH_PAGE_BODY_LIMIT_BYTES = 4 * 1024 * 1024
        private const val INTERPRETER_BODY_LIMIT_BYTES = 8 * 1024 * 1024

        private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

        private fun postOnMain(block: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                block()
            } else {
                mainHandler.post(block)
            }
        }

        private fun createHttpClient(proxy: Proxy?): OkHttpClient =
            OkHttpClient
                .Builder()
                .proxy(proxy)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

        suspend fun create(
            context: Context,
            proxy: Proxy?,
            visitorData: String,
            cookie: String?,
            videoId: String,
        ): BotGuardPoTokenMinter {
            var created: BotGuardPoTokenMinter? = null
            val client = createHttpClient(proxy)
            try {
                return withTimeout(INITIALIZATION_TIMEOUT_MS.milliseconds) {
                    suspendCancellableCoroutine { continuation ->
                        postOnMain {
                            if (!continuation.isActive) return@postOnMain
                            try {
                                val webView = WebView(context.applicationContext)
                                val minter =
                                    BotGuardPoTokenMinter(
                                        webView = webView,
                                        httpClient = client,
                                        visitorData = visitorData,
                                        cookie = cookie,
                                        challengeVideoId = videoId,
                                        initialization = continuation,
                                    )
                                created = minter
                                continuation.invokeOnCancellation { minter.close() }
                                minter.initialize()
                            } catch (error: Throwable) {
                                if (continuation.isActive) {
                                    continuation.resumeWithException(error)
                                }
                            }
                        }
                    }
                }
            } catch (error: CancellationException) {
                withContext(NonCancellable) { created?.close() }
                throw error
            } catch (error: Exception) {
                Logger.w(
                    TAG,
                    "BotGuard minter initialization failed stage=${created?.initializationStage ?: "create"} " +
                        "type=${error::class.simpleName}: ${error.message}",
                )
                withContext(NonCancellable) { created?.close() }
                throw error
            }
        }

        private val PO_TOKEN_HTML =
            """
            <!DOCTYPE html>
            <html lang="en"><head><title></title><script>
                var bgVmFunctions = null;
                var poTokenMinter = null;

                function loadBotGuard(challengeData) {
                  var bgVm = window[challengeData.globalName];
                  bgVmFunctions = null;
                  if (!bgVm || !bgVm.a) throw new Error("BotGuard VM is unavailable");

                  var vmLoad = bgVm.a(challengeData.program, function(asyncSnapshotFunction, shutdownFunction, passEventFunction, checkCameraFunction) {
                    bgVmFunctions = {
                      asyncSnapshotFunction: asyncSnapshotFunction,
                      shutdownFunction: shutdownFunction,
                      passEventFunction: passEventFunction,
                      checkCameraFunction: checkCameraFunction
                    };
                  }, true, undefined, function() {}, [[], []], undefined, false,
                      [function() {}, function() {}, function() {}, function() {}, function() {}]);

                  return Promise.resolve(vmLoad).then(function() {
                    return new Promise(function(resolve, reject) {
                      var attempts = 0;
                      var interval = setInterval(function() {
                        if (bgVmFunctions && bgVmFunctions.asyncSnapshotFunction) {
                          clearInterval(interval);
                          resolve(bgVmFunctions);
                        } else if (++attempts >= 10000) {
                          clearInterval(interval);
                          reject(new Error("Timed out waiting for BotGuard snapshot function"));
                        }
                      }, 1);
                    });
                  });
                }

                function snapshot(vmFunctions, webPoSignalOutput) {
                  return new Promise(function(resolve, reject) {
                    try {
                      vmFunctions.asyncSnapshotFunction(function(response) { resolve(response); }, [
                        undefined,
                        undefined,
                        webPoSignalOutput,
                        undefined
                      ]);
                    } catch (error) {
                      reject(error);
                    }
                  });
                }

                function runBotGuard(challengeData) {
                  var interpreter = challengeData.interpreterJavascript.privateDoNotAccessOrElseSafeScriptWrappedValue;
                  if (!interpreter) throw new Error("BotGuard interpreter is unavailable");
                  new Function(interpreter)();
                  var webPoSignalOutput = [];
                  return loadBotGuard({
                    globalName: challengeData.globalName,
                    program: challengeData.program
                  }).then(function(vmFunctions) {
                    return snapshot(vmFunctions, webPoSignalOutput);
                  }).then(function(botguardResponse) {
                    return { webPoSignalOutput: webPoSignalOutput, botguardResponse: botguardResponse };
                  });
                }

                async function createPoTokenMinter(webPoSignalOutput, integrityToken) {
                  var getMinter = webPoSignalOutput[0];
                  if (typeof getMinter !== "function") {
                    PoTokenBridge.onJsInitializationProgress(webPoSignalOutput.length === 0 ? "empty" : "invalid");
                    throw new Error("BotGuard minter factory is unavailable");
                  }
                  PoTokenBridge.onJsInitializationProgress("factory");
                  var minter = getMinter(integrityToken);
                  PoTokenBridge.onJsInitializationProgress("await");
                  poTokenMinter = await minter;
                  PoTokenBridge.onJsInitializationProgress("result");
                  if (typeof poTokenMinter !== "function") throw new Error("BotGuard minter is unavailable");
                }

                async function obtainPoToken(identifier) {
                  if (!poTokenMinter) throw new Error("BotGuard minter has not been initialized");
                  var result = await poTokenMinter(identifier);
                  if (!(result instanceof Uint8Array)) throw new Error("BotGuard returned an invalid token");
                  return result;
                }
            </script></head><body></body></html>
            """.trimIndent()
    }
}

private fun okhttp3.ResponseBody.readLimited(maxBytes: Int): String {
    check(contentLength() <= maxBytes.toLong() || contentLength() == -1L) {
        "Response exceeded the $maxBytes byte limit"
    }
    val output = ByteArrayOutputStream(minOf(maxBytes, 8 * 1024))
    val buffer = Buffer()
    var total = 0L
    source().use { source ->
        while (true) {
            val count = source.read(buffer, 8 * 1024L)
            if (count == -1L) break
            total += count
            check(total <= maxBytes) { "Response exceeded the $maxBytes byte limit" }
            output.write(buffer.readByteArray())
        }
    }
    return output.toString(Charsets.UTF_8.name())
}

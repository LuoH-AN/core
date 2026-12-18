package com.maxrave.kotlinytmusicscraper.potoken

import android.content.Context
import android.os.SystemClock
import com.maxrave.logger.Logger
import io.ktor.client.engine.ProxyConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap

internal actual class PlatformPoTokenProvider actual constructor() {
    actual val isSupported: Boolean
        get() = resolveContext() != null

    private val mutex = Mutex()
    private val resultCache = ConcurrentHashMap<String, CachedResult>()

    @Volatile
    private var proxy: Proxy? = null

    private var minter: BotGuardPoTokenMinter? = null
    private var minterVisitorData: String? = null
    private var minterCookie: String? = null
    private var minterProxy: Proxy? = null
    private var playerRequestToken: String? = null

    private var unavailableVisitorData: String? = null
    private var unavailableCookie: String? = null
    private var unavailableUntilMs = 0L

    actual suspend fun getPoToken(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult? {
        if (visitorData.isBlank()) return null
        cachedResult(videoId, visitorData, cookie)?.let { return it }

        val context = resolveContext() ?: return null
        return mutex.withLock {
            val nowMs = System.currentTimeMillis()
            resultCache.entries.removeAll { nowMs >= it.value.expiresAtMs }
            cachedResult(videoId, visitorData, cookie)?.let { return@withLock it }

            val elapsedNowMs = SystemClock.elapsedRealtime()
            if (
                visitorData == unavailableVisitorData &&
                cookie == unavailableCookie &&
                elapsedNowMs < unavailableUntilMs
            ) {
                Logger.d(TAG, "PoToken unavailable cooldown hit for $videoId")
                return@withLock null
            }

            try {
                val activeProxy = proxy
                val currentMinter = minter
                if (
                    currentMinter == null ||
                    currentMinter.isDead ||
                    currentMinter.isExpired ||
                    minterVisitorData != visitorData ||
                    minterCookie != cookie ||
                    minterProxy != activeProxy
                ) {
                    resetMinterLocked()
                    minter =
                        BotGuardPoTokenMinter.create(
                            context = context,
                            proxy = activeProxy,
                            visitorData = visitorData,
                            cookie = cookie,
                            videoId = videoId,
                        )
                    minterVisitorData = visitorData
                    minterCookie = cookie
                    minterProxy = activeProxy
                }
                val activeMinter = requireNotNull(minter)
                val sessionToken = playerRequestToken ?: activeMinter.generate(visitorData).also { playerRequestToken = it }
                val videoToken = activeMinter.generate(videoId)
                val result =
                    PoTokenResult(
                        playerRequestPoToken = sessionToken,
                        streamingDataPoToken = videoToken,
                        visitorData = visitorData,
                    )
                clearFailureCooldownLocked()
                resultCache[videoId] =
                    CachedResult(
                        visitorData = visitorData,
                        cookie = cookie,
                        result = result,
                        expiresAtMs = minOf(nowMs + TOKEN_CACHE_TTL_MS, activeMinter.expiresAtMs),
                    )
                Logger.d(TAG, "PoToken minted for $videoId in ${SystemClock.elapsedRealtime() - elapsedNowMs}ms")
                result
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Logger.w(TAG, "PoToken mint failed for $videoId: ${error::class.simpleName}: ${error.message}")
                resetMinterLocked()
                unavailableVisitorData = visitorData
                unavailableCookie = cookie
                unavailableUntilMs = SystemClock.elapsedRealtime() + FAILURE_COOLDOWN_MS
                null
            }
        }
    }

    actual suspend fun invalidate() {
        withContext(NonCancellable) {
            mutex.withLock {
                resetMinterLocked()
                clearFailureCooldownLocked()
            }
        }
    }

    actual fun updateProxy(proxy: ProxyConfig?) {
        this.proxy = proxy
    }

    private fun cachedResult(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult? =
        resultCache[videoId]
            ?.takeIf { it.visitorData == visitorData && it.cookie == cookie && System.currentTimeMillis() < it.expiresAtMs }
            ?.result

    private fun resetMinterLocked() {
        minter?.close()
        minter = null
        minterVisitorData = null
        minterCookie = null
        minterProxy = null
        playerRequestToken = null
        resultCache.clear()
    }

    private fun clearFailureCooldownLocked() {
        unavailableVisitorData = null
        unavailableCookie = null
        unavailableUntilMs = 0L
    }

    private fun resolveContext(): Context? =
        runCatching { GlobalContext.getOrNull()?.getOrNull<Context>() }.getOrNull()

    private data class CachedResult(
        val visitorData: String,
        val cookie: String?,
        val result: PoTokenResult,
        val expiresAtMs: Long,
    )

    private companion object {
        private const val TAG = "AndroidPoTokenProvider"
        private const val TOKEN_CACHE_TTL_MS = 10L * 60L * 1000L
        private const val FAILURE_COOLDOWN_MS = 30_000L
    }
}

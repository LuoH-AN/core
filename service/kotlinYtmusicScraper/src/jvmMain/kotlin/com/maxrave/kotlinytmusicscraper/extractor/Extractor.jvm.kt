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

import com.maxrave.kotlinytmusicscraper.models.SongItem
import com.maxrave.kotlinytmusicscraper.models.response.DownloadProgress
import com.maxrave.logger.Logger
import dev.maxrave.pipepipe.extractor.NewPipe
import dev.maxrave.pipepipe.extractor.ServiceList
import dev.maxrave.pipepipe.extractor.services.youtube.YoutubeApiDecoder
import dev.maxrave.pipepipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.NewPipe as BraveNewPipe
import org.schabi.newpipe.extractor.ServiceList as BraveServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo as BraveStreamInfo

private const val TAG = "Extractor"
private const val LOCAL_TIER = "local"
private const val REMOTE_TIER = "pipepipe.dev"
private const val ANONYMOUS_CLIENT = "visionos"
private const val AUTHENTICATED_CLIENT = "tv_samsung"

actual class Extractor {
    private var newPipeDownloader = NewPipeDownloaderImpl(proxy = null)
    private var braveNewPipeDownloader = BraveNewPipeDownloaderImpl(proxy = null)
    private val faradayDecoder = FaradayJsDecoder()
    private val pipePipeLock = Any()

    internal actual val playbackCipherEngine get() = faradayDecoder.engine

    actual fun init() {
        NewPipe.init(newPipeDownloader)
        BraveNewPipe.init(braveNewPipeDownloader)
        YoutubeApiDecoder.setLocalDecoder(faradayDecoder)
    }

    actual fun logIn(cookie: String?) {
        synchronized(pipePipeLock) {
            val normalized = cookie?.takeIf(String::isNotBlank)
            ServiceList.YouTube.tokens = normalized ?: ""
            newPipeDownloader.cookie = normalized
            braveNewPipeDownloader.cookie = normalized
            // The visionos player request is anonymous; tv_samsung sends the saved login session.
            NewPipe.setYoutubePlayerClient(if (normalized == null) ANONYMOUS_CLIENT else AUTHENTICATED_CLIENT)
        }
    }

    actual fun newPipePlayer(videoId: String): List<Pair<Int, String>> {
        synchronized(pipePipeLock) {
            // Try visionos first (tokenless, no pre-roll ad 403 window), then tv_samsung if logged in.
            val clients =
                if (ServiceList.YouTube.tokens.isNotEmpty()) {
                    listOf(ANONYMOUS_CLIENT, AUTHENTICATED_CLIENT)
                } else {
                    listOf(ANONYMOUS_CLIENT)
                }
            for (client in clients) {
                NewPipe.setYoutubePlayerClient(client)
                YoutubeApiDecoder.setLocalDecoder(faradayDecoder)
                pipePipeStreams(videoId, LOCAL_TIER, client)?.let { return it }

                YoutubeApiDecoder.setLocalDecoder(null)
                pipePipeStreams(videoId, REMOTE_TIER, client)?.let { return it }
            }
        }

        // Tier 3 — a different extractor entirely.
        return braveStreams(videoId)
    }

    actual fun liveHlsUrl(videoId: String): String? {
        synchronized(pipePipeLock) {
            val clients =
                if (ServiceList.YouTube.tokens.isNotEmpty()) {
                    listOf(ANONYMOUS_CLIENT, AUTHENTICATED_CLIENT)
                } else {
                    listOf(ANONYMOUS_CLIENT)
                }
            for (client in clients) {
                NewPipe.setYoutubePlayerClient(client)
                YoutubeApiDecoder.setLocalDecoder(faradayDecoder)
                pipePipeLiveHlsUrl(videoId, LOCAL_TIER)?.let { return it }
                YoutubeApiDecoder.setLocalDecoder(null)
                pipePipeLiveHlsUrl(videoId, REMOTE_TIER)?.let { return it }
            }
        }
        return braveLiveHlsUrl(videoId)
    }

    private fun pipePipeLiveHlsUrl(
        videoId: String,
        tier: String,
    ): String? =
        runCatching {
            StreamInfo.getInfo(ServiceList.YouTube, "https://music.youtube.com/watch?v=$videoId").hlsUrl
        }.onFailure {
            Logger.w(TAG, "PipePipe[$tier] live extraction failed for $videoId: ${it.message}")
        }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.also {
                ExtractSource.record(videoId, "PipePipe · $tier · live")
                Logger.d(TAG, "live HLS from PipePipe[$tier] for $videoId")
            }

    private fun braveLiveHlsUrl(videoId: String): String? =
        runCatching {
            BraveStreamInfo.getInfo(BraveServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId").hlsUrl
        }.onFailure {
            Logger.w(TAG, "BravePipe live extraction failed for $videoId: ${it.message}")
        }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.also {
                ExtractSource.record(videoId, "BravePipe · live")
                Logger.d(TAG, "live HLS from BravePipe for $videoId")
            }

    /**
     * One PipePipe extraction with whatever decoder is currently registered. Returns null when the
     * attempt produced nothing usable, so the caller moves on to the next tier.
     */
    private fun pipePipeStreams(
        videoId: String,
        tier: String,
        client: String,
    ): List<Pair<Int, String>>? {
        try {
            val streamInfo =
                StreamInfo.getInfo(ServiceList.YouTube, "https://music.youtube.com/watch?v=$videoId")
            val streamsList = streamInfo.audioStreams + streamInfo.videoStreams + streamInfo.videoOnlyStreams
            val temp =
                streamsList
                    .mapNotNull {
                        (it.itagItem?.id ?: return@mapNotNull null) to it.content
                    }.toMutableList()
            val manifest = streamInfo.dashMpdUrl.takeIf { !it.isNullOrEmpty() } ?: streamInfo.hlsUrl
            if (!manifest.isNullOrEmpty()) temp.add(96 to manifest)
            val pipeResult = temp.toList()
            val hasUsableStreams =
                pipeResult.hasRequiredItags() || (client == AUTHENTICATED_CLIENT && pipeResult.hasAudioItag())
            if (!hasUsableStreams) {
                Logger.d(TAG, "PipePipe[$client/$tier] missing required itags for $videoId (got=${pipeResult.map { it.first }})")
                return null
            }
            val activeCookie = ServiceList.YouTube.tokens.takeIf(String::isNotBlank)
            if (!pipeResult.headCheckRandomStream(activeCookie)) {
                Logger.d(TAG, "PipePipe[$client/$tier] stream URL HEAD check failed (non 2xx) for $videoId")
                // A rejected URL is the one symptom of a stale player table: the signature is
                // well-formed and still wrong, so nothing threw on the way here. Only the on-device
                // table can go stale, so only that tier is worth invalidating.
                if (tier == LOCAL_TIER) faradayDecoder.invalidate()
                return null
            }
            val label = if (tier == LOCAL_TIER) faradayDecoder.lastOutcomeLabel else REMOTE_TIER
            ExtractSource.record(videoId, "PipePipe · $client · $label")
            Logger.d(TAG, "extract source=PipePipe[$client/$tier] itags=${pipeResult.map { it.first }} for $videoId")
            return pipeResult
        } catch (e: Throwable) {
            Logger.w(TAG, "PipePipe[$client/$tier] extractor failed for $videoId: ${e.message}")
            return null
        }
    }

    private fun braveStreams(videoId: String): List<Pair<Int, String>> =
        runCatching {
            val streamInfo =
                BraveStreamInfo.getInfo(BraveServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            val streamsList = streamInfo.audioStreams + streamInfo.videoStreams + streamInfo.videoOnlyStreams
            val temp =
                streamsList
                    .mapNotNull {
                        (it.itagItem?.id ?: return@mapNotNull null) to it.content
                    }.toMutableList()
            val manifest = streamInfo.dashMpdUrl.takeIf { !it.isNullOrEmpty() } ?: streamInfo.hlsUrl
            if (!manifest.isNullOrEmpty()) temp.add(96 to manifest)
            ExtractSource.record(videoId, "BravePipe")
            Logger.d(TAG, "extract source=BravePipe itags=${temp.map { it.first }} for $videoId")
            temp.toList()
        }.onFailure {
            Logger.w(TAG, "BravePipe extractor failed for $videoId: ${it.message}")
        }.getOrElse { emptyList() }

    actual fun mergeAudioVideoDownload(filePath: String): DownloadProgress = DownloadProgress.failed("Not supported on JVM")

    actual fun saveAudioWithThumbnail(
        filePath: String,
        track: SongItem,
    ): DownloadProgress = DownloadProgress.AUDIO_DONE
}

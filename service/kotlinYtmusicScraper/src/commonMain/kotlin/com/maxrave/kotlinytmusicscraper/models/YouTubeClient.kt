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

package com.maxrave.kotlinytmusicscraper.models

import kotlinx.serialization.Serializable

@Serializable
data class YouTubeClient(
    val clientName: String,
    val clientVersion: String,
    val api_key: String,
    val userAgent: String,
    val osVersion: String? = null,
    val referer: String? = null,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val osName: String? = null,
    val androidSdkVersion: String? = null,
    val platform: String? = null,
    val timeZone: String? = null,
    val utcOffsetMinutes: Int? = null,
    val xClientName: Int? = null,
    val loginSupported: Boolean = false,
    val useSignatureTimestamp: Boolean = false,
    val useMusicPlayerEndpoint: Boolean = false,
) {
    fun toContext(
        locale: YouTubeLocale,
        visitorData: String?,
        dataSyncId: String? = null,
    ) = Context(
        client =
            Context.Client(
                clientName = clientName,
                clientVersion = clientVersion,
                osVersion = osVersion,
                gl = locale.gl,
                hl = locale.hl,
                visitorData = visitorData,
                userAgent = userAgent,
                deviceMake = deviceMake,
                deviceModel = deviceModel,
                osName = osName,
                androidSdkVersion = androidSdkVersion,
                platform = platform,
                timeZone = timeZone,
                utcOffsetMinutes = utcOffsetMinutes,
            ),
        user =
            if (loginSupported && !dataSyncId.isNullOrBlank()) {
                Context.User(onBehalfOfUser = dataSyncId)
            } else {
                null
            },
    )

    companion object {
        private const val REFERER_YOUTUBE_MUSIC = "https://music.youtube.com/"
        const val USER_AGENT_METROLIST_WEB =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

        const val USER_AGENT_WEB =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
        private const val USER_AGENT_ANDROID =
            "com.google.android.apps.youtube.music/7.27.52 (Linux; U; Android 11) gzip"
        private const val USER_AGENT_IOS = "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)"
        private const val USER_AGENT_MWEB =
            "Mozilla/5.0 (iPad; CPU OS 16_7_10 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1,gzip(gfe)"

        val ANDROID_MUSIC =
            YouTubeClient(
                clientName = "ANDROID_MUSIC",
                clientVersion = "7.27.52",
                api_key = "AIzaSyAOghZGza2MQSZkY_zfZ370N-PUdXEo8AI",
                userAgent = USER_AGENT_ANDROID,
                osName = "Android",
                osVersion = "11",
                xClientName = 21,
            )

        /**
         * The YouTube Android app — used for live broadcasts, see Ytmusic.liveStreamPlayer. Version
         * and user agent follow yt-dlp's INNERTUBE_CLIENTS (master, 2026-10-01).
         */
        val ANDROID =
            YouTubeClient(
                clientName = "ANDROID",
                clientVersion = "21.26.364",
                api_key = "AIzaSyA8eiZmM1FaDVjRy-df2KTyQ_vz_yYM39w",
                userAgent = "com.google.android.youtube/21.26.364 (Linux; U; Android 11) gzip",
                osName = "Android",
                osVersion = "11",
                xClientName = 3,
            )

        val WEB =
            YouTubeClient(
                clientName = "WEB",
                clientVersion = "2.20250312.04.00",
                api_key = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX3",
                userAgent = USER_AGENT_WEB,
            )

        val WEB_REMIX =
            YouTubeClient(
                clientName = "WEB_REMIX",
                clientVersion = "1.20260304.03.00",
                api_key = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30",
                userAgent = USER_AGENT_WEB,
                referer = REFERER_YOUTUBE_MUSIC,
                xClientName = 67,
            )

        val WEB_EMBEDDED =
            YouTubeClient(
                clientName = "WEB_EMBEDDED_PLAYER",
                clientVersion = "1.20250310.01.00",
                api_key = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30",
                userAgent = USER_AGENT_WEB,
                referer = REFERER_YOUTUBE_MUSIC,
            )

        val TVHTML5_SIMPLY =
            YouTubeClient(
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientVersion = "2.0",
                api_key = "AIzaSyDCU8hByM-4DrUqRUYnGn-3llEO78bcxq8",
                userAgent = "Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15",
            )

        val TVHTML5 =
            YouTubeClient(
                clientName = "TVHTML5",
                clientVersion = "7.20250312.16.00",
                api_key = "AIzaSyDCU8hByM-4DrUqRUYnGn-3llEO78bcxq8",
                userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
            )

        val IOS =
            YouTubeClient(
                clientName = "IOS",
                clientVersion = "19.45.4",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                userAgent = USER_AGENT_IOS,
                api_key = "AIzaSyB-63vPrdThhKuerbB2N_l7Kwwcxj6yUAc",
                osName = "iPhone",
                osVersion = "17.5.1.21F90",
                timeZone = "UTC",
                utcOffsetMinutes = 0,
                xClientName = 5,
            )

        val MWEB =
            YouTubeClient(
                clientName = "MWEB",
                clientVersion = "2.20241202.07.00",
                api_key = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX3",
                userAgent = USER_AGENT_MWEB,
                timeZone = "UTC",
                utcOffsetMinutes = 0,
                xClientName = 2,
            )

        /**
         * Metrolist InnerTubeX primary YouTube Music web client (with signatureTimestamp + GVS PO token support).
         */
        val METROLIST_WEB_REMIX =
            YouTubeClient(
                clientName = "WEB_REMIX",
                clientVersion = "1.20260707.12.00",
                api_key = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30",
                userAgent = USER_AGENT_METROLIST_WEB,
                referer = REFERER_YOUTUBE_MUSIC,
                xClientName = 67,
                loginSupported = true,
                useSignatureTimestamp = true,
                useMusicPlayerEndpoint = true,
            )

        /**
         * Metrolist InnerTubeX authenticated creator fallback (studio.youtube.com/youtubei/v1/player).
         */
        val METROLIST_WEB_CREATOR =
            YouTubeClient(
                clientName = "WEB_CREATOR",
                clientVersion = "1.20260708.06.00",
                api_key = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30",
                userAgent = USER_AGENT_METROLIST_WEB,
                referer = "https://studio.youtube.com/",
                xClientName = 62,
                loginSupported = true,
                useSignatureTimestamp = true,
            )

        /**
         * Metrolist InnerTubeX tokenless, cipher-free visionOS 0.1 client (requires visitorData).
         * Fastest direct audio client for normal and non-age-gated explicit tracks.
         */
        val METROLIST_VISIONOS_0_1 =
            YouTubeClient(
                clientName = "VISIONOS",
                clientVersion = "0.1",
                api_key = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30",
                userAgent =
                    "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 " +
                        "(KHTML, like Gecko) Version/17.5 Safari/605.1.15",
                osName = "VISION_OS",
                osVersion = "1.3",
                deviceMake = "Apple",
                deviceModel = "RealityDevice14,1",
                platform = "MOBILE",
                xClientName = 101,
                loginSupported = false,
                useSignatureTimestamp = false,
                useMusicPlayerEndpoint = true,
            )

        /**
         * Metrolist InnerTubeX made-for-kids direct client (tokenless, cipher-free).
         */
        val METROLIST_ANDROID_KIDS =
            YouTubeClient(
                clientName = "ANDROID_KIDS",
                clientVersion = "7.36.1",
                api_key = "AIzaSyA8eiZmM1FaDVjRy-df2KTyQ_vz_yYM39w",
                userAgent = "com.google.android.apps.youtube.kids/7.36.1 (Linux; U; Android 11) gzip",
                osName = "Android",
                osVersion = "11",
                androidSdkVersion = "30",
                xClientName = 18,
                loginSupported = false,
                useSignatureTimestamp = false,
            )

        /**
         * Metrolist InnerTubeX last-resort progressive client (tokenless, unciphered itag 18).
         */
        val METROLIST_IOS_PRODUCER =
            YouTubeClient(
                clientName = "IOS_PRODUCER",
                clientVersion = "0.10",
                api_key = "AIzaSyB-63vPrdThhKuerbB2N_l7Kwwcxj6yUAc",
                userAgent = "com.google.ios.youtubeproducer/0.10 (iPhone16,2; U; CPU iOS 18_6_2 like Mac OS X;)",
                osName = "iPhone",
                osVersion = "18.6.2.22G100",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                xClientName = 92,
                loginSupported = false,
                useSignatureTimestamp = false,
            )
    }
}

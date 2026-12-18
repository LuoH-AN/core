package com.maxrave.kotlinytmusicscraper

import com.maxrave.domain.utils.MusicVideoType
import com.maxrave.domain.utils.YouTubeStreamUrl
import com.maxrave.kotlinytmusicscraper.cipher.FaradayCipherEngine
import com.maxrave.kotlinytmusicscraper.cipher.decipherMediaFormats
import com.maxrave.kotlinytmusicscraper.cipher.decipherWebAudioFormats
import com.maxrave.kotlinytmusicscraper.models.response.GetSearchSuggestionsResponse
import com.maxrave.kotlinytmusicscraper.models.response.PlayerResponse.StreamingData.Format
import com.maxrave.kotlinytmusicscraper.potoken.PoTokenException
import com.maxrave.kotlinytmusicscraper.potoken.extractWebPageAttestationContext
import com.maxrave.kotlinytmusicscraper.potoken.parseIntegrityTokenData
import com.maxrave.kotlinytmusicscraper.potoken.requireTrustedAttestationInterpreterUrl
import com.maxrave.kotlinytmusicscraper.potoken.u8ToBase64
import com.maxrave.kotlinytmusicscraper.potoken.withPoTokenParameter
import com.maxrave.kotlinytmusicscraper.utils.youtubeMusicAuthorization
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UploadedTrackPlaybackTest {
    @Test
    fun uploadMetadataIdentifiesAudioEvenInOlderSongRows() {
        val type = "MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK"
        assertTrue(MusicVideoType.isUploadedTrack(type))
        assertTrue(MusicVideoType.isAudio(type))
        assertFalse(MusicVideoType.isVideoSong(type))
        assertTrue(MusicVideoType.isUploadedTrack("Song", "FEmusic_library_privately_owned_release_detail123"))
        assertFalse(MusicVideoType.isUploadedTrack("MUSIC_VIDEO_TYPE_ATV", "MPREb_123"))
        assertTrue(MusicVideoType.isVideoSong("MUSIC_VIDEO_TYPE_OMV"))
    }

    @Test
    fun authorizationUsesTheAvailableSessionCookieAndUnixSeconds() {
        val epochSecond = 1797043200L
        assertEquals(
            "SAPISIDHASH 1797043200_e06def378c2b9d9f07b54cfd6001ceeb1e1cc3b7",
            youtubeMusicAuthorization("PREF=1; SAPISID=key=with=padding", epochSecond),
        )
        assertEquals(
            "SAPISIDHASH 1797043200_7cc01811c9c3d17f5b157ff8fa889465b7790392",
            youtubeMusicAuthorization("PREF=1;__Secure-3PAPISID=fallback-session", epochSecond),
        )
        assertNull(youtubeMusicAuthorization("PREF=1; SAPISID=", epochSecond))
    }

    @Test
    fun acceptsDirectAacWithoutFetchingACipher() =
        runBlocking {
            val url = "https://r.googlevideo.com/videoplayback?clen=512"
            val formats = listOf(audio(url)).decipherWebAudioFormats { _, _ -> error("No cipher is needed") }
            assertEquals(url, formats.single().url)
            assertEquals(512L, formats.single().contentLength)
        }

    @Test
    fun deciphersUploadAudioAndDropsUnsolvedFormats() =
        runBlocking {
            val baseUrl = "https://r.googlevideo.com/videoplayback?clen=512&n=challenge"
            val encodedUrl = baseUrl.encodeURLParameter()
            val formats =
                listOf(
                    audio(signatureCipher = "url=$encodedUrl&sp=sig&s=encoded"),
                    audio(signatureCipher = "url=$encodedUrl&sp=sig&s=unsolved"),
                    audio(signatureCipher = "url=$encodedUrl&sp=sig"),
                    audio(url = baseUrl).copy(mimeType = "video/mp4"),
                ).decipherWebAudioFormats { signatures, nParameters ->
                    assertEquals(listOf("encoded", "unsolved"), signatures)
                    assertEquals(setOf("challenge"), nParameters.toSet())
                    FaradayCipherEngine.DecodeResult(mapOf("encoded" to "decoded"), mapOf("challenge" to "decoded-n"))
                }

            val format = formats.single()
            val url = Url(checkNotNull(format.url))
            assertEquals("decoded", url.parameters["sig"])
            assertEquals("decoded-n", url.parameters["n"])
            assertEquals(512L, format.contentLength)
            assertNull(format.signatureCipher)
        }

    @Test
    fun uploadStreamUrlTrustCheckMatchesOnlyHttpsYoutubeVideoPlayback() {
        val uploadUrl = "https://rr3---sn-ntq7yn7z.c.youtube.com/videoplayback?expire=1&itag=140"
        val googlevideoUrl = "https://rr3---sn-ntq7yn7z.googlevideo.com/videoplayback?expire=1&itag=251"
        assertTrue(YouTubeStreamUrl.requiresYouTubeCookie(uploadUrl))
        assertTrue(YouTubeStreamUrl.isTrustedPlaybackEndpoint(uploadUrl))

        assertFalse(YouTubeStreamUrl.requiresYouTubeCookie(googlevideoUrl))
        assertTrue(YouTubeStreamUrl.isTrustedPlaybackEndpoint(googlevideoUrl))

        assertFalse(YouTubeStreamUrl.requiresYouTubeCookie("http://rr3---sn-ntq7yn7z.c.youtube.com/videoplayback?itag=140"))
        assertFalse(YouTubeStreamUrl.requiresYouTubeCookie("https://rr3---sn-ntq7yn7z.c.youtube.com:8443/videoplayback?itag=140"))
        assertFalse(YouTubeStreamUrl.requiresYouTubeCookie("https://user@rr3---sn-ntq7yn7z.c.youtube.com/videoplayback?itag=140"))
        assertFalse(YouTubeStreamUrl.requiresYouTubeCookie("https://rr3---sn-ntq7yn7z.c.youtube.com/otherpath?itag=140"))
        assertFalse(YouTubeStreamUrl.requiresYouTubeCookie("https://evil-youtube.com/videoplayback?itag=140"))
        assertFalse(YouTubeStreamUrl.isTrustedPlaybackEndpoint("https://evil-googlevideo.com/videoplayback?itag=140"))
    }

    @Test
    fun mediaRequestHeadersAttachCookieForTrustedPlaybackUrlsOnly() {
        val ytmusic = Ytmusic()
        ytmusic.cookie = "PREF=1; SAPISID=test_cookie_value"

        val uploadHeaders = ytmusic.mediaRequestHeaders("https://rr3---sn-ntq7yn7z.c.youtube.com/videoplayback?itag=140")
        assertEquals("PREF=1; SAPISID=test_cookie_value", uploadHeaders[HttpHeaders.Cookie])
        assertEquals("https://music.youtube.com", uploadHeaders[HttpHeaders.Origin])
        assertEquals("https://music.youtube.com/", uploadHeaders[HttpHeaders.Referrer])
        assertEquals("*/*", uploadHeaders[HttpHeaders.Accept])
        assertTrue(!uploadHeaders[HttpHeaders.UserAgent].isNullOrBlank())

        val googlevideoHeaders = ytmusic.mediaRequestHeaders("https://rr1---sn-abc.googlevideo.com/videoplayback?itag=251&c=WEB_REMIX")
        assertEquals("PREF=1; SAPISID=test_cookie_value", googlevideoHeaders[HttpHeaders.Cookie])
        assertEquals("https://music.youtube.com", googlevideoHeaders[HttpHeaders.Origin])
        assertEquals("https://music.youtube.com/", googlevideoHeaders[HttpHeaders.Referrer])
        assertEquals("*/*", googlevideoHeaders[HttpHeaders.Accept])
        assertTrue(!googlevideoHeaders[HttpHeaders.UserAgent].isNullOrBlank())

        val creatorHeaders = ytmusic.mediaRequestHeaders("https://rr1---sn-abc.googlevideo.com/videoplayback?itag=251&c=WEB_CREATOR")
        assertEquals("PREF=1; SAPISID=test_cookie_value", creatorHeaders[HttpHeaders.Cookie])
        assertEquals("https://studio.youtube.com", creatorHeaders[HttpHeaders.Origin])
        assertEquals("https://studio.youtube.com/", creatorHeaders[HttpHeaders.Referrer])

        // Anonymous device clients (Metrolist policy) must not send mismatched web Origin/Cookie.
        assertTrue(ytmusic.mediaRequestHeaders("https://rr1---sn-abc.googlevideo.com/videoplayback?itag=251&c=VISIONOS").isEmpty())
        assertTrue(ytmusic.mediaRequestHeaders("https://rr1---sn-abc.googlevideo.com/videoplayback?itag=251&c=ANDROID_VR").isEmpty())
        val kidsHeaders = ytmusic.mediaRequestHeaders("https://rr1---sn-abc.googlevideo.com/videoplayback?itag=251&c=ANDROID_KIDS")
        assertNull(kidsHeaders[HttpHeaders.Cookie])
        assertNull(kidsHeaders[HttpHeaders.Origin])
        assertTrue(!kidsHeaders[HttpHeaders.UserAgent].isNullOrBlank())

        assertTrue(ytmusic.mediaRequestHeaders("https://music.youtube.com/watch?v=123").isEmpty())
        assertTrue(ytmusic.mediaRequestHeaders("https://example.com/videoplayback").isEmpty())
        assertTrue(ytmusic.mediaRequestHeaders("http://rr1---sn-abc.googlevideo.com/videoplayback?itag=251").isEmpty())
    }

    @Test
    fun poTokenHelpersParseChallengeValidateInterpreterAndAppendPot() {
        val html =
            """
            <script>
            ytcfg.set({"EVENT_ID":"ev-12345","HL":"en"});
            window.ytAtN("x", { R: '{"bgChallenge":{"program":"abc","globalName":"bg","interpreterHash":"h","interpreterUrl":{"privateDoNotAccessOrElseTrustedResourceUrlWrappedValue":"//www.google.com/js/th/0123456789abcdef0123456789.js"}}}' });
            </script>
            """.trimIndent()
        val ctx = extractWebPageAttestationContext(html)
        assertEquals("ev-12345", ctx?.eventId)
        assertTrue(ctx?.challenge?.contains("bgChallenge") == true)

        assertEquals(
            "https://www.google.com/js/th/0123456789abcdef0123456789.js",
            requireTrustedAttestationInterpreterUrl("//www.google.com/js/th/0123456789abcdef0123456789.js"),
        )
        assertTrue(
            runCatching { requireTrustedAttestationInterpreterUrl("https://evil.example/botguard.js") }.exceptionOrNull() is PoTokenException,
        )

        val integrity = parseIntegrityTokenData("""["AQID", 43200]""")
        assertEquals(43200L, integrity.lifetimeSeconds)
        assertEquals("new Uint8Array([1,2,3])", integrity.tokenJavaScript)
        assertEquals("AQID", u8ToBase64("1,2,3"))

        val withPot = "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=251".withPoTokenParameter("tok+1/2=")
        assertTrue(withPot.contains("&pot=tok%2B1%2F2%3D"))
        assertEquals(withPot, withPot.withPoTokenParameter("other"))
    }

    @Test
    fun decipherMediaFormatsAppendsPoTokenAndCpn() =
        runBlocking {
            val baseUrl = "https://rr1---sn-abc.googlevideo.com/videoplayback?clen=512&c=WEB_REMIX"
            val formats =
                listOf(audio(baseUrl)).decipherMediaFormats(
                    cpn = "cpn123",
                    poToken = "poTokXYZ",
                    includeVideo = true,
                ) { _, _ -> FaradayCipherEngine.DecodeResult(emptyMap(), emptyMap()) }
            val resolvedUrl = Url(checkNotNull(formats.single().url))
            assertEquals("cpn123", resolvedUrl.parameters["cpn"])
            assertEquals("poTokXYZ", resolvedUrl.parameters["pot"])
        }

    @Test
    fun searchSuggestionsDecodeWhenSectionRendererIsMissing() {
        val json = Json { ignoreUnknownKeys = true }
        val parsed = json.decodeFromString<GetSearchSuggestionsResponse>("""{"contents":[{}]}""")
        assertEquals(1, parsed.contents?.size)
        assertNull(parsed.contents?.first()?.searchSuggestionsSectionRenderer)
    }

    private fun audio(
        url: String? = null,
        signatureCipher: String? = null,
    ) = Format(
        itag = 140,
        url = url,
        mimeType = "audio/mp4",
        bitrate = 128_000,
        width = null,
        height = null,
        contentLength = null,
        quality = "tiny",
        fps = null,
        qualityLabel = null,
        averageBitrate = null,
        audioQuality = null,
        approxDurationMs = null,
        audioSampleRate = null,
        audioChannels = null,
        loudnessDb = null,
        lastModified = null,
        signatureCipher = signatureCipher,
    )
}

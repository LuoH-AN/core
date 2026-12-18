package com.maxrave.kotlinytmusicscraper.cipher

import com.maxrave.kotlinytmusicscraper.extractor.contentLengthOf
import com.maxrave.kotlinytmusicscraper.models.response.PlayerResponse.StreamingData.Format
import com.maxrave.kotlinytmusicscraper.potoken.withPoTokenParameter
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.parseQueryString

private data class DecipherCandidateFormat(
    val format: Format,
    val url: URLBuilder,
    val signature: String?,
    val signatureParameter: String,
)

internal suspend fun List<Format>.decipherWebAudioFormats(
    cpn: String? = null,
    poToken: String? = null,
    decode: suspend (List<String>, List<String>) -> FaradayCipherEngine.DecodeResult,
): List<Format> =
    decipherMediaFormats(
        cpn = cpn,
        poToken = poToken,
        includeVideo = false,
        decode = decode,
    )

internal suspend fun List<Format>.decipherMediaFormats(
    cpn: String? = null,
    poToken: String? = null,
    includeVideo: Boolean = true,
    decode: suspend (List<String>, List<String>) -> FaradayCipherEngine.DecodeResult,
): List<Format> {
    val formats = mapNotNull { format ->
        val isAudioMime = format.mimeType.startsWith("audio/")
        val isVideoMime = format.mimeType.startsWith("video/")
        if (!isAudioMime && !(includeVideo && isVideoMime)) return@mapNotNull null
        val directUrl = format.url?.takeIf(String::isNotBlank)
        val cipher = format.effectiveCipher?.let { runCatching { parseQueryString(it) }.getOrNull() }
        val signature = cipher?.get("s")?.takeIf(String::isNotBlank)
        if (directUrl == null && signature == null) return@mapNotNull null
        val baseUrl = directUrl ?: cipher?.get("url") ?: return@mapNotNull null
        val url = runCatching { URLBuilder(baseUrl) }.getOrNull() ?: return@mapNotNull null
        if (url.protocol != URLProtocol.HTTPS || url.host.isBlank()) return@mapNotNull null
        DecipherCandidateFormat(format, url, signature, cipher?.get("sp") ?: "signature")
    }
    val signatures = formats.mapNotNull { it.signature }
    val nParameters = formats.mapNotNull { it.url.parameters["n"] }
    val decoded =
        if (signatures.isEmpty() && nParameters.isEmpty()) {
            FaradayCipherEngine.DecodeResult(emptyMap(), emptyMap())
        } else {
            decode(signatures, nParameters)
        }

    return formats.mapNotNull { (format, url, signature, signatureParameter) ->
        signature?.let { url.parameters[signatureParameter] = decoded.signatures[it] ?: return@mapNotNull null }
        url.parameters["n"]?.let { url.parameters["n"] = decoded.nParameters[it] ?: return@mapNotNull null }
        if (!cpn.isNullOrBlank() && url.parameters["cpn"].isNullOrBlank()) {
            url.parameters["cpn"] = cpn
        }
        val decodedUrl = url.buildString().withPoTokenParameter(poToken)
        format.copy(
            url = decodedUrl,
            signatureCipher = null,
            cipher = null,
            contentLength = contentLengthOf(decodedUrl) ?: format.contentLength,
        )
    }
}

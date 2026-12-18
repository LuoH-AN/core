package com.maxrave.domain.utils

/**
 * Trust checks for direct YouTube / YouTube Music `/videoplayback` media URLs.
 *
 * Privately uploaded YouTube Music tracks are served from `https://rr*---sn-*.c.youtube.com/videoplayback?...`
 * and require the signed-in session `Cookie` along with YouTube Music web headers (`Origin`, `Referer`,
 * `User-Agent`). These checks ensure login cookies are attached only to trusted HTTPS `/videoplayback`
 * endpoints and never leaked to unrelated hosts or redirect targets.
 */
object YouTubeStreamUrl {
    private data class ParsedHttpsUrl(
        val host: String,
        val port: Int?,
        val path: String,
    )

    private fun parseHttpsUrl(url: String): ParsedHttpsUrl? {
        val trimmed = url.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        if (!trimmed.substring(0, schemeEnd).equals("https", ignoreCase = true)) return null

        val authorityStart = schemeEnd + 3
        val pathStart = trimmed.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        val authority =
            if (pathStart == -1) {
                trimmed.substring(authorityStart)
            } else {
                trimmed.substring(authorityStart, pathStart)
            }
        if (authority.isEmpty() || '@' in authority || '[' in authority || ']' in authority) return null

        val colonIndex = authority.indexOf(':')
        val host: String
        val port: Int?
        if (colonIndex >= 0) {
            if (authority.indexOf(':', colonIndex + 1) >= 0) return null
            host = authority.substring(0, colonIndex).lowercase()
            port = authority.substring(colonIndex + 1).toIntOrNull() ?: return null
        } else {
            host = authority.lowercase()
            port = null
        }
        if (host.isEmpty() || host.any { it <= ' ' || it == '\\' }) return null

        val pathAndAfter = if (pathStart == -1) "" else trimmed.substring(pathStart)
        val pathEnd = pathAndAfter.indexOfAny(charArrayOf('?', '#'))
        val path = if (pathEnd == -1) pathAndAfter else pathAndAfter.substring(0, pathEnd)

        return ParsedHttpsUrl(host = host, port = port, path = path)
    }

    /**
     * True for YouTube-hosted playback URLs (`https://*.youtube.com/videoplayback`, port 443, no userinfo),
     * such as private YouTube Music uploads on `rr*---sn-*.c.youtube.com/videoplayback`.
     */
    fun requiresYouTubeCookie(url: String): Boolean {
        val parsed = parseHttpsUrl(url) ?: return false
        if (parsed.port != null && parsed.port != 443) return false
        if (parsed.path != "/videoplayback") return false
        return parsed.host == "youtube.com" || parsed.host.endsWith(".youtube.com")
    }

    /**
     * True for trusted direct YouTube / GoogleVideo media playback endpoints
     * (`https://*.youtube.com/videoplayback` or `https://*.googlevideo.com/videoplayback`, port 443, no userinfo).
     */
    fun isTrustedPlaybackEndpoint(url: String): Boolean {
        val parsed = parseHttpsUrl(url) ?: return false
        if (parsed.port != null && parsed.port != 443) return false
        if (parsed.path != "/videoplayback") return false
        return parsed.host == "youtube.com" ||
            parsed.host.endsWith(".youtube.com") ||
            parsed.host == "googlevideo.com" ||
            parsed.host.endsWith(".googlevideo.com")
    }
}

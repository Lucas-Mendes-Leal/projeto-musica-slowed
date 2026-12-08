package com.slowcore.studio

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.text.Charsets.UTF_8

sealed class SharedTarget {
    data class YouTubeMobile(val url: String) : SharedTarget()
    data class YouTubeMusic(val url: String) : SharedTarget()
    data class WebPlayer(val url: String, val platformHint: String) : SharedTarget()
    data class DrmRestricted(val serviceName: String, val originalUrl: String) : SharedTarget()
    data object Invalid : SharedTarget()
}

object SharedUrlParser {

    private val URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val BARE_DOMAIN_REGEX = Regex("^[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+([/?#].*)?$")
    private val TRAILING_PUNCTUATION = setOf(
        '.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '"', '\'',
    )
    private val TRACKING_PARAMS = setOf("si", "feature")

    private val DRM_DOMAINS: List<Pair<String, String>> = listOf(
        "spotify.com" to "Spotify Web",
        "spotify.link" to "Spotify Web",
        "spoti.fi" to "Spotify Web",
        "music.apple.com" to "Apple Music",
        "tidal.com" to "TIDAL",
        "deezer.com" to "Deezer",
        "deezer.page.link" to "Deezer",
        "music.amazon." to "Amazon Music",
        "netflix.com" to "Netflix",
        "primevideo.com" to "Prime Video",
        "disneyplus.com" to "Disney+",
    )

    fun parseUserInput(rawInput: String?): SharedTarget {
        val trimmed = rawInput?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return SharedTarget.Invalid
        }
        if (trimmed.contains("://") || trimmed.any { it.isWhitespace() }) {
            return parse(trimmed)
        }
        if (BARE_DOMAIN_REGEX.matches(trimmed)) {
            return parse("https://$trimmed")
        }
        return SharedTarget.Invalid
    }

    fun parse(rawText: String?): SharedTarget {
        val candidateUrl = extractFirstHttpUrl(rawText) ?: return SharedTarget.Invalid
        val uri = try {
            URI(candidateUrl)
        } catch (_: Exception) {
            return SharedTarget.Invalid
        }

        val scheme = uri.scheme?.lowercase() ?: return SharedTarget.Invalid
        if (scheme != "http" && scheme != "https") {
            return SharedTarget.Invalid
        }

        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return SharedTarget.Invalid

        val drmService = findDrmService(host)
        if (drmService != null) {
            return SharedTarget.DrmRestricted(
                serviceName = drmService,
                originalUrl = candidateUrl,
            )
        }

        if (host == "music.youtube.com") {
            return SharedTarget.YouTubeMusic(normalizeYouTubeMusicUrl(uri))
        }

        if (host == "youtu.be") {
            return SharedTarget.YouTubeMobile(normalizeYouTuBeShortUrl(uri))
        }

        if (host == "youtube.com" || host == "www.youtube.com" || host == "m.youtube.com") {
            return SharedTarget.YouTubeMobile(normalizeYouTubeUrl(uri))
        }

        if (matchesDomainOrSubdomain(host, "soundcloud.com")) {
            return SharedTarget.WebPlayer(url = candidateUrl, platformHint = "soundcloud")
        }

        if (matchesDomainOrSubdomain(host, "bandcamp.com")) {
            return SharedTarget.WebPlayer(url = candidateUrl, platformHint = "bandcamp")
        }

        return SharedTarget.WebPlayer(url = candidateUrl, platformHint = "html5")
    }

    private fun extractFirstHttpUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) {
            return null
        }
        val match = URL_REGEX.find(rawText) ?: return null
        var cleaned = match.value.trim()
        while (cleaned.isNotEmpty() && cleaned.last() in TRAILING_PUNCTUATION) {
            cleaned = cleaned.dropLast(1)
        }
        return cleaned.takeIf { it.isNotBlank() }
    }

    private fun findDrmService(host: String): String? {
        for ((domain, serviceName) in DRM_DOMAINS) {
            if (matchesDomainOrSubdomain(host, domain)) {
                return serviceName
            }
        }
        return null
    }

    private fun matchesDomainOrSubdomain(host: String, domain: String): Boolean {
        if (domain.endsWith(".")) {
            return host.startsWith(domain) || host.contains(".$domain")
        }
        return host == domain || host.endsWith(".$domain")
    }

    private fun normalizeYouTuBeShortUrl(uri: URI): String {
        val segments = (uri.rawPath ?: "")
            .split('/')
            .filter { it.isNotBlank() }
        val videoId = segments.firstOrNull()?.let(::decodeComponent)?.takeIf { it.isNotBlank() }
            ?: return "https://m.youtube.com"

        val cleanedParams = parseQueryParams(uri.rawQuery)
            .filterNot { (key, _) ->
                val lower = key.lowercase()
                lower in TRACKING_PARAMS || lower == "v"
            }

        val allParams = buildList {
            add("v" to videoId)
            addAll(cleanedParams)
        }
        return buildUrl(
            host = "m.youtube.com",
            path = "/watch",
            queryParams = allParams,
            fragment = uri.rawFragment,
        )
    }

    private fun normalizeYouTubeUrl(uri: URI): String {
        val rawPath = uri.rawPath.orEmpty()
        val cleanedParams = cleanTrackingParams(uri.rawQuery)

        if (rawPath.startsWith("/embed/")) {
            val embedId = rawPath
                .removePrefix("/embed/")
                .substringBefore('/')
                .let(::decodeComponent)
                .takeIf { it.isNotBlank() }
            if (embedId != null) {
                val params = buildList {
                    add("v" to embedId)
                    addAll(cleanedParams.filterNot { it.first.equals("v", ignoreCase = true) })
                }
                return buildUrl(
                    host = "m.youtube.com",
                    path = "/watch",
                    queryParams = params,
                    fragment = uri.rawFragment,
                )
            }
        }

        val effectivePath = if (rawPath.isBlank()) "" else rawPath
        return buildUrl(
            host = "m.youtube.com",
            path = effectivePath,
            queryParams = cleanedParams,
            fragment = uri.rawFragment,
        )
    }

    private fun normalizeYouTubeMusicUrl(uri: URI): String {
        val rawPath = uri.rawPath.orEmpty()
        val effectivePath = if (rawPath.isBlank()) "" else rawPath
        return buildUrl(
            host = "music.youtube.com",
            path = effectivePath,
            queryParams = cleanTrackingParams(uri.rawQuery),
            fragment = uri.rawFragment,
        )
    }

    private fun cleanTrackingParams(rawQuery: String?): List<Pair<String, String?>> {
        return parseQueryParams(rawQuery).filterNot { (key, _) ->
            key.lowercase() in TRACKING_PARAMS
        }
    }

    private fun parseQueryParams(rawQuery: String?): List<Pair<String, String?>> {
        if (rawQuery.isNullOrBlank()) {
            return emptyList()
        }
        return rawQuery.split('&').mapNotNull { entry ->
            if (entry.isBlank()) {
                return@mapNotNull null
            }
            val eqIdx = entry.indexOf('=')
            if (eqIdx < 0) {
                decodeComponent(entry) to null
            } else {
                val key = decodeComponent(entry.substring(0, eqIdx))
                val value = decodeComponent(entry.substring(eqIdx + 1))
                key to value
            }
        }
    }

    private fun decodeComponent(value: String): String {
        return try {
            URLDecoder.decode(value, UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    private fun encodeComponent(value: String): String {
        return URLEncoder.encode(value, UTF_8.name())
    }

    private fun buildUrl(
        host: String,
        path: String,
        queryParams: List<Pair<String, String?>>,
        fragment: String?,
    ): String {
        val sb = StringBuilder("https://").append(host).append(path)
        if (queryParams.isNotEmpty()) {
            sb.append('?')
            queryParams.forEachIndexed { index, (key, value) ->
                if (index > 0) sb.append('&')
                sb.append(encodeComponent(key))
                if (value != null) {
                    sb.append('=').append(encodeComponent(value))
                }
            }
        }
        if (!fragment.isNullOrBlank()) {
            sb.append('#').append(fragment)
        }
        return sb.toString()
    }
}

package com.slowcore.studio.playlist

import com.slowcore.studio.SharedTarget
import com.slowcore.studio.SharedUrlParser
import java.net.URI
import java.net.URLDecoder
import kotlin.text.Charsets.UTF_8

sealed class YouTubeValidationResult {
    data class Valid(val videoId: String, val canonicalUrl: String) : YouTubeValidationResult()
    data class DrmBlocked(val serviceName: String) : YouTubeValidationResult()
    data class Invalid(val reason: String) : YouTubeValidationResult()
}

object YouTubeUrlValidator {

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,32}$")
    private val ALLOWED_EXT_REGEX = Regex("^[a-z0-9]{2,5}$")
    private val ALLOWED_IMAGE_EXTS = setOf("jpg", "jpeg", "webp", "png")

    fun validate(rawInput: String?): YouTubeValidationResult {
        val target = SharedUrlParser.parseUserInput(rawInput)
        return when (target) {
            is SharedTarget.DrmRestricted -> YouTubeValidationResult.DrmBlocked(target.serviceName)
            is SharedTarget.YouTubeMobile -> validateNormalizedYouTubeUrl(target.url)
            is SharedTarget.YouTubeMusic -> validateNormalizedYouTubeUrl(target.url)
            is SharedTarget.WebPlayer,
            SharedTarget.Invalid -> YouTubeValidationResult.Invalid(
                "Cole um link válido de vídeo do YouTube ou YouTube Music.",
            )
        }
    }

    fun sanitizeTitle(raw: String?, fallback: String): String {
        val collapsed = raw
            .orEmpty()
            .replace(Regex("[\\u0000-\\u001F\\u007F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val chosen = if (collapsed.isNotEmpty()) collapsed else fallback.trim()
        return if (chosen.length <= 120) chosen else chosen.take(117).trimEnd() + "..."
    }

    fun buildSafeAudioFileName(videoId: String, extension: String = "m4a"): String {
        val cleanId = videoId.trim().takeIf { VIDEO_ID_REGEX.matches(it) } ?: "audio"
        val cleanExt = extension.trim().lowercase().removePrefix(".")
            .takeIf { ALLOWED_EXT_REGEX.matches(it) } ?: "m4a"
        return "yt_${cleanId}.$cleanExt"
    }

    fun buildSafeThumbnailFileName(videoId: String, extension: String = "jpg"): String {
        val cleanId = videoId.trim().takeIf { VIDEO_ID_REGEX.matches(it) } ?: "audio"
        val cleanExt = extension.trim().lowercase().removePrefix(".")
            .takeIf { it in ALLOWED_IMAGE_EXTS } ?: "jpg"
        return "thumb_${cleanId}.$cleanExt"
    }

    private fun validateNormalizedYouTubeUrl(normalizedUrl: String): YouTubeValidationResult {
        val uri = try {
            URI(normalizedUrl)
        } catch (_: Exception) {
            return YouTubeValidationResult.Invalid("Link do YouTube inválido.")
        }

        val videoId = extractVideoId(uri)
        if (videoId == null || !VIDEO_ID_REGEX.matches(videoId)) {
            return YouTubeValidationResult.Invalid(
                "Esse link não aponta para um vídeo específico do YouTube.",
            )
        }

        return YouTubeValidationResult.Valid(
            videoId = videoId,
            canonicalUrl = "https://www.youtube.com/watch?v=$videoId",
        )
    }

    private fun extractVideoId(uri: URI): String? {
        val queryId = parseQueryParam(uri.rawQuery, "v")
        if (!queryId.isNullOrBlank()) {
            return queryId
        }

        val segments = (uri.rawPath ?: "")
            .split('/')
            .filter { it.isNotBlank() }
        if (segments.size >= 2) {
            val prefix = segments[0].lowercase()
            if (prefix == "shorts" || prefix == "embed" || prefix == "live" || prefix == "v") {
                return decodeComponent(segments[1])
            }
        }
        return null
    }

    private fun parseQueryParam(rawQuery: String?, targetKey: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        for (entry in rawQuery.split('&')) {
            if (entry.isBlank()) continue
            val eqIdx = entry.indexOf('=')
            if (eqIdx <= 0) continue
            val key = decodeComponent(entry.substring(0, eqIdx))
            if (key.equals(targetKey, ignoreCase = true)) {
                return decodeComponent(entry.substring(eqIdx + 1))
            }
        }
        return null
    }

    private fun decodeComponent(value: String): String {
        return try {
            URLDecoder.decode(value, UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }
}

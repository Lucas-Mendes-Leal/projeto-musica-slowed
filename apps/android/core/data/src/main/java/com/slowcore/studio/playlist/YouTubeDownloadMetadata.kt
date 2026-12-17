package com.slowcore.studio.playlist

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class DownloadedTrackMetadata(
    val title: String,
    val author: String,
    val durationSeconds: Int,
    val thumbnailUrl: String,
    val audioBitrateKbps: Int,
    val channelId: String = "",
)

/**
 * Helpers de metadados, arte e limpeza de arquivos temporários para downloads offline do yt-dlp.
 */
object YouTubeDownloadMetadata {

    private val AUDIO_EXTENSIONS = setOf("opus", "m4a", "webm", "ogg", "mp3", "aac", "wav", "flac")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "webp", "png")
    private const val MAX_THUMBNAIL_BYTES = 2 * 1024 * 1024

    fun cleanTempAudioArtifacts(tempDir: File) {
        val files = tempDir.listFiles() ?: return
        for (file in files) {
            if (file.isFile) {
                file.delete()
            }
        }
    }

    fun findDownloadedAudioFile(tempDir: File): File? {
        val files = tempDir.listFiles()?.filter {
            it.isFile && it.extension.lowercase() in AUDIO_EXTENSIONS
        }.orEmpty()
        return files.firstOrNull { it.name.equals("audio.opus", ignoreCase = true) }
            ?: files.firstOrNull { it.name.equals("audio.m4a", ignoreCase = true) }
            ?: files.firstOrNull { it.name.equals("audio.webm", ignoreCase = true) }
            ?: files.maxByOrNull { it.length() }
    }

    fun firstNonBlankJsonString(json: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (!json.has(key) || json.isNull(key)) continue
            val value = json.optString(key, "").trim()
            if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                return value
            }
        }
        return ""
    }

    fun readMetadata(
        tempDir: File,
        preferredTitle: String,
        videoId: String,
    ): DownloadedTrackMetadata {
        val infoFile = tempDir.listFiles()?.firstOrNull {
            it.isFile && it.name.endsWith(".info.json")
        }
        val fallbackTitle = YouTubeUrlValidator.sanitizeTitle(preferredTitle, "YouTube ($videoId)")
        if (infoFile == null) {
            return DownloadedTrackMetadata(
                title = fallbackTitle,
                author = "",
                durationSeconds = 0,
                thumbnailUrl = "",
                audioBitrateKbps = 0,
            )
        }
        return try {
            val json = JSONObject(infoFile.readText(Charsets.UTF_8))
            val title = YouTubeUrlValidator.sanitizeTitle(
                firstNonBlankJsonString(json, "title"),
                fallbackTitle,
            )
            val author = YouTubeUrlValidator.sanitizeTitle(
                firstNonBlankJsonString(json, "channel", "uploader", "artist", "creator", "uploader_id"),
                "",
            )
            val duration = json.optDouble("duration", 0.0).toInt().coerceAtLeast(0)
            val thumbUrl = firstNonBlankJsonString(json, "thumbnail")
            val channelId = YouTubeRssReleases.sanitizeChannelId(
                firstNonBlankJsonString(json, "channel_id"),
            )
            val rawAbr = json.optDouble("abr", Double.NaN)
            val rawTbr = json.optDouble("tbr", Double.NaN)
            val bitrateKbps = when {
                !rawAbr.isNaN() && rawAbr > 0.0 -> rawAbr.toInt().coerceAtLeast(0)
                !rawTbr.isNaN() && rawTbr > 0.0 -> rawTbr.toInt().coerceAtLeast(0)
                else -> 0
            }
            DownloadedTrackMetadata(
                title = title,
                author = author,
                durationSeconds = duration,
                thumbnailUrl = thumbUrl,
                audioBitrateKbps = bitrateKbps,
                channelId = channelId,
            )
        } catch (_: Exception) {
            DownloadedTrackMetadata(
                title = fallbackTitle,
                author = "",
                durationSeconds = 0,
                thumbnailUrl = "",
                audioBitrateKbps = 0,
            )
        }
    }

    fun saveThumbnailOffline(
        tempDir: File,
        rootDir: File,
        videoId: String,
        fallbackUrl: String,
    ): String {
        val localThumb = tempDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
            ?.maxByOrNull { it.length() }

        if (localThumb != null) {
            val ext = localThumb.extension.lowercase()
            val safeName = YouTubeUrlValidator.buildSafeThumbnailFileName(videoId, ext)
            val target = File(rootDir, safeName)
            val saved = runCatching {
                if (target.exists()) target.delete()
                if (!localThumb.renameTo(target)) {
                    localThumb.copyTo(target, overwrite = true)
                }
                target.isFile && target.length() > 0
            }.getOrDefault(false)
            if (saved) return safeName
        }

        val candidateUrl = fallbackUrl.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val fallbackName = YouTubeUrlValidator.buildSafeThumbnailFileName(videoId, "jpg")
        val target = File(rootDir, fallbackName)
        val fetched = runCatching {
            val conn = (URL(candidateUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching false
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (total < MAX_THUMBNAIL_BYTES) {
                        val read = input.read(buf, 0, minOf(buf.size, MAX_THUMBNAIL_BYTES - total))
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        total += read
                    }
                    val bytes = out.toByteArray()
                    if (bytes.isEmpty()) return@runCatching false
                    target.writeBytes(bytes)
                    true
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
        return if (fetched) fallbackName else ""
    }

    fun mimeTypeForExtension(ext: String): String {
        return when (ext.lowercase()) {
            "m4a", "aac" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "opus", "ogg" -> "audio/ogg"
            "webm" -> "audio/webm"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            else -> "audio/mp4"
        }
    }
}

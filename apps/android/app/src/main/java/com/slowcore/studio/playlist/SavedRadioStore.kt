package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SavedRadioTrack(
    val title: String,
    val artist: String,
    val videoId: String = "",
    val thumbnailUrl: String = "",
) {
    fun toJson(downloadedVideoIds: Set<String> = emptySet()): JSONObject =
        JSONObject().apply {
            put("title", title)
            put("artist", artist)
            put("videoId", videoId)
            put("thumbnailUrl", thumbnailUrl)
            put(
                "alreadyDownloaded",
                videoId.isNotEmpty() && videoId in downloadedVideoIds,
            )
        }

    companion object {
        fun fromJson(obj: JSONObject?): SavedRadioTrack? {
            if (obj == null) return null
            val title = obj.optString("title", "").trim()
            if (title.isEmpty()) return null
            val artist = obj.optString("artist", "").trim()
            val videoId = YouTubeRssReleases.sanitizeVideoId(obj.optString("videoId", ""))
            val rawThumb = obj.optString("thumbnailUrl", "").trim()
            val thumb = when {
                rawThumb.startsWith("https://") || rawThumb.startsWith("http://") -> rawThumb
                videoId.isNotEmpty() -> YouTubeRssReleases.defaultThumbnailUrl(videoId)
                else -> ""
            }
            return SavedRadioTrack(
                title = title,
                artist = artist,
                videoId = videoId,
                thumbnailUrl = thumb,
            )
        }
    }
}

data class SavedRadioQueue(
    val id: String,
    val name: String,
    val sourceUrl: String = "",
    val savedAtMs: Long,
    val tracks: List<SavedRadioTrack>,
) {
    fun toJson(downloadedVideoIds: Set<String> = emptySet()): JSONObject =
        JSONObject().apply {
            put("id", id)
            put("name", name)
            put("sourceUrl", sourceUrl)
            put("savedAtMs", savedAtMs)
            put(
                "tracks",
                JSONArray().apply {
                    tracks.forEach { put(it.toJson(downloadedVideoIds)) }
                },
            )
        }

    companion object {
        fun fromJson(obj: JSONObject?): SavedRadioQueue? {
            if (obj == null) return null
            val id = obj.optString("id", "").trim()
            val name = obj.optString("name", "").trim()
            if (id.isEmpty() || name.isEmpty()) return null
            val sourceUrl = obj.optString("sourceUrl", "").trim()
            val savedAtMs = obj.optLong("savedAtMs", 0L).coerceAtLeast(0L)
            val arr = obj.optJSONArray("tracks") ?: return null
            val tracks = mutableListOf<SavedRadioTrack>()
            for (i in 0 until arr.length()) {
                SavedRadioTrack.fromJson(arr.optJSONObject(i))?.let(tracks::add)
            }
            if (tracks.isEmpty()) return null
            return SavedRadioQueue(
                id = id,
                name = name,
                sourceUrl = sourceUrl,
                savedAtMs = savedAtMs,
                tracks = tracks.take(SavedRadioStore.MAX_TRACKS_PER_RADIO),
            )
        }
    }
}

class SavedRadioStore(
    rootDir: File,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val safeFile = SafeJsonFile(File(rootDir, FILE_NAME))
    private val lock = Any()

    @Volatile
    var lastRecoveredFromBackup: Boolean = false
        private set

    fun list(): List<SavedRadioQueue> =
        synchronized(lock) {
            readRadiosLocked()
        }

    fun saveFromJson(payloadJson: String, savedAtMs: Long = nowMs()): SavedRadioQueue? {
        val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return null
        val rawTracks = obj.optJSONArray("tracks") ?: return null

        val seenKeys = HashSet<String>()
        val dedupedTracks = mutableListOf<SavedRadioTrack>()
        for (i in 0 until rawTracks.length()) {
            val item = SavedRadioTrack.fromJson(rawTracks.optJSONObject(i)) ?: continue
            val key = if (item.videoId.isNotEmpty()) {
                "vid:${item.videoId}"
            } else {
                "txt:${item.title.lowercase()}|${item.artist.lowercase()}"
            }
            if (!seenKeys.add(key)) continue
            dedupedTracks.add(item)
            if (dedupedTracks.size >= MAX_TRACKS_PER_RADIO) break
        }
        if (dedupedTracks.isEmpty()) return null

        val fallbackName = "Rádio · ${dedupedTracks.first().title}"
        val cleanName = obj.optString("name", "").trim()
            .replace(Regex("\\s+"), " ")
            .take(MAX_NAME_LENGTH)
            .ifEmpty { fallbackName.take(MAX_NAME_LENGTH) }
        val cleanUrl = obj.optString("sourceUrl", "").trim().take(300)
        val safeSavedAtMs = savedAtMs.coerceAtLeast(1L)

        return synchronized(lock) {
            val current = readRadiosLocked().toMutableList()
            val existingIdx = current.indexOfFirst { existing ->
                (cleanUrl.isNotEmpty() && existing.sourceUrl == cleanUrl) ||
                    existing.name.equals(cleanName, ignoreCase = true)
            }
            val id = if (existingIdx >= 0) {
                current.removeAt(existingIdx).id
            } else {
                "radio-${UUID.randomUUID().toString().take(8)}"
            }
            val saved = SavedRadioQueue(
                id = id,
                name = cleanName,
                sourceUrl = cleanUrl,
                savedAtMs = safeSavedAtMs,
                tracks = dedupedTracks,
            )
            current.add(0, saved)
            val trimmed = current.take(MAX_RADIOS)
            writeRadiosLocked(trimmed)
            saved
        }
    }

    fun remove(radioId: String): Boolean {
        val cleanId = radioId.trim()
        if (cleanId.isEmpty()) return false
        return synchronized(lock) {
            val current = readRadiosLocked()
            val filtered = current.filterNot { it.id == cleanId }
            if (filtered.size == current.size) {
                false
            } else {
                writeRadiosLocked(filtered)
                true
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            writeRadiosLocked(emptyList())
        }
    }

    fun toJsonArrayString(downloadedVideoIds: Set<String> = emptySet()): String {
        val radios = list()
        return JSONArray().apply {
            radios.forEach { put(it.toJson(downloadedVideoIds)) }
        }.toString()
    }

    private fun readRadiosLocked(): List<SavedRadioQueue> =
        when (val result = safeFile.readWithBackup(::parseJsonArray)) {
            is SafeJsonFile.ReadResult.Missing -> {
                lastRecoveredFromBackup = false
                emptyList()
            }
            is SafeJsonFile.ReadResult.Ok -> {
                lastRecoveredFromBackup = result.recoveredFromBackup
                result.value
            }
            is SafeJsonFile.ReadResult.Corrupted -> {
                lastRecoveredFromBackup = false
                emptyList()
            }
        }

    private fun writeRadiosLocked(radios: List<SavedRadioQueue>) {
        val json = JSONArray().apply {
            radios.forEach { put(it.toJson()) }
        }.toString(2)
        safeFile.writeAtomically(
            jsonText = json,
            isValidExisting = { raw -> parseJsonArray(raw) != null },
        )
    }

    companion object {
        const val FILE_NAME = "saved_radios.json"
        const val MAX_RADIOS = 12
        const val MAX_TRACKS_PER_RADIO = 50
        const val MAX_NAME_LENGTH = 80

        fun parseJsonArray(raw: String): List<SavedRadioQueue>? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return try {
                val arr = JSONArray(trimmed)
                val out = mutableListOf<SavedRadioQueue>()
                for (i in 0 until arr.length()) {
                    SavedRadioQueue.fromJson(arr.optJSONObject(i))?.let(out::add)
                }
                out
            } catch (_: Throwable) {
                null
            }
        }
    }
}

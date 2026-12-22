package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PersonalPlaylistTrack(
    val id: String,
    val title: String,
    val author: String,
    val durationSeconds: Int,
    val sourceUrl: String,
    val videoId: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val addedAtMs: Long,
    val thumbnailFileName: String = "",
    val audioBitrateKbps: Int = 0,
    val contentHash: String = "",
    val channelId: String = "",
)

class PersonalPlaylistStore(private val rootDir: File) {

    init {
        rootDir.mkdirs()
    }

    private val indexFile: File
        get() = File(rootDir, INDEX_FILE_NAME)

    private val safeFile: SafeJsonFile
        get() = SafeJsonFile(indexFile)

    @Synchronized
    fun list(): List<PersonalPlaylistTrack> {
        return readTracksInternal()
    }

    @Synchronized
    fun findByVideoId(videoId: String): PersonalPlaylistTrack? {
        val clean = videoId.trim()
        if (clean.isEmpty()) return null
        return readTracksInternal().firstOrNull { it.videoId == clean }
    }

    @Synchronized
    fun findByContentHash(contentHash: String): PersonalPlaylistTrack? {
        val clean = contentHash.trim().lowercase()
        if (clean.isEmpty()) return null
        return readTracksInternal().firstOrNull {
            it.contentHash.isNotEmpty() && it.contentHash.equals(clean, ignoreCase = true)
        }
    }

    @Synchronized
    fun findById(id: String): PersonalPlaylistTrack? {
        return readTracksInternal().firstOrNull { it.id == id }
    }

    @Synchronized
    fun addOrUpdate(track: PersonalPlaylistTrack): List<PersonalPlaylistTrack> {
        val current = readTracksInternal().toMutableList()
        val existingIdx = current.indexOfFirst { existing ->
            existing.id == track.id ||
                (track.videoId.isNotEmpty() && existing.videoId == track.videoId) ||
                (track.contentHash.isNotEmpty() && existing.contentHash.equals(track.contentHash, ignoreCase = true))
        }
        if (existingIdx >= 0) {
            current[existingIdx] = track
        } else {
            current.add(track)
        }
        writeTracksInternal(current)
        return current.toList()
    }

    @Synchronized
    fun remove(trackId: String): Boolean {
        val current = readTracksInternal().toMutableList()
        val idx = current.indexOfFirst { it.id == trackId }
        if (idx < 0) {
            return false
        }
        val removed = current.removeAt(idx)
        writeTracksInternal(current)
        deleteAudioFileSafely(removed.fileName)
        if (removed.thumbnailFileName.isNotBlank()) {
            deleteAudioFileSafely(removed.thumbnailFileName)
        }
        return true
    }

    @Synchronized
    fun move(trackId: String, direction: Int): List<PersonalPlaylistTrack> {
        if (direction != -1 && direction != 1) {
            return readTracksInternal()
        }
        val current = readTracksInternal().toMutableList()
        val idx = current.indexOfFirst { it.id == trackId }
        if (idx < 0) {
            return current.toList()
        }
        val target = idx + direction
        if (target < 0 || target >= current.size) {
            return current.toList()
        }
        val item = current.removeAt(idx)
        current.add(target, item)
        writeTracksInternal(current)
        return current.toList()
    }

    @Synchronized
    fun updateChannelId(trackId: String, channelId: String): Boolean {
        val cleanChannelId = YouTubeRssReleases.sanitizeChannelId(channelId)
        if (cleanChannelId.isEmpty()) return false
        val current = readTracksInternal().toMutableList()
        val idx = current.indexOfFirst { it.id == trackId }
        if (idx < 0 || current[idx].channelId == cleanChannelId) {
            return false
        }
        current[idx] = current[idx].copy(channelId = cleanChannelId)
        writeTracksInternal(current)
        return true
    }

    @Synchronized
    fun getAudioFile(trackId: String): File? {
        val track = findById(trackId) ?: return null
        return resolveTrackFile(track.fileName)
    }

    @Synchronized
    fun toJsonArrayString(): String {
        val array = JSONArray()
        for (track in readTracksInternal()) {
            array.put(trackToJson(track))
        }
        return array.toString()
    }

    @Synchronized
    fun cleanupStaleTempDirs() {
        val children = rootDir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory && child.name.startsWith("tmp_")) {
                child.deleteRecursively()
            }
        }
    }

    private fun readTracksInternal(): List<PersonalPlaylistTrack> {
        val parsedTracks = safeFile.readOrDefault(emptyList()) { raw ->
            SafeJsonFile.parseJsonArrayItems(raw, ::parseTrack)
        }
        val tracks = mutableListOf<PersonalPlaylistTrack>()
        for (track in parsedTracks) {
            val audioFile = resolveTrackFile(track.fileName) ?: continue
            tracks.add(track.copy(sizeBytes = audioFile.length()))
        }
        return tracks
    }

    private fun writeTracksInternal(tracks: List<PersonalPlaylistTrack>) {
        rootDir.mkdirs()
        safeFile.writeJsonArrayAtomically(tracks.map(::trackToJson))
    }

    private fun resolveTrackFile(fileName: String): File? {
        if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\')) {
            return null
        }
        val candidate = File(rootDir, fileName)
        return try {
            val rootCanonical = rootDir.canonicalFile
            val fileCanonical = candidate.canonicalFile
            if (fileCanonical.parentFile == rootCanonical && fileCanonical.isFile) {
                fileCanonical
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun deleteAudioFileSafely(fileName: String) {
        resolveTrackFile(fileName)?.delete()
    }

    fun trackToJson(track: PersonalPlaylistTrack): JSONObject {
        val thumbUrl = if (
            track.thumbnailFileName.isNotEmpty() &&
            resolveTrackFile(track.thumbnailFileName) != null
        ) {
            "$PLAYLIST_URL_PREFIX${track.thumbnailFileName}"
        } else {
            ""
        }
        return JSONObject().apply {
            put("id", track.id)
            put("title", track.title)
            put("author", track.author)
            put("durationSeconds", track.durationSeconds)
            put("sourceUrl", track.sourceUrl)
            put("videoId", track.videoId)
            put("fileName", track.fileName)
            put("mimeType", track.mimeType)
            put("sizeBytes", track.sizeBytes)
            put("addedAtMs", track.addedAtMs)
            put("audioUrl", "$PLAYLIST_URL_PREFIX${track.fileName}")
            put("thumbnailFileName", track.thumbnailFileName)
            put("thumbnailUrl", thumbUrl)
            put("audioBitrateKbps", track.audioBitrateKbps)
            put("contentHash", track.contentHash)
            put("channelId", track.channelId)
        }
    }

    companion object {
        const val PLAYLIST_URL_PREFIX = "https://appassets.androidplatform.net/playlist/"
        private const val INDEX_FILE_NAME = "playlist.json"

        /** Lê uma música do `playlist.json` (o mesmo formato nos dois apps); `null` se faltar o essencial. */
        fun parseTrack(obj: JSONObject): PersonalPlaylistTrack? {
            val id = obj.optString("id", "").trim()
            val title = obj.optString("title", "").trim()
            val videoId = obj.optString("videoId", "").trim()
            val contentHash = obj.optString("contentHash", "").trim().lowercase()
            val fileName = obj.optString("fileName", "").trim()
            if (id.isEmpty() || title.isEmpty() || fileName.isEmpty()) {
                return null
            }
            if (videoId.isEmpty() && contentHash.isEmpty()) {
                return null
            }
            return PersonalPlaylistTrack(
                id = id,
                title = title,
                author = obj.optString("author", ""),
                durationSeconds = obj.optInt("durationSeconds", 0).coerceAtLeast(0),
                sourceUrl = obj.optString("sourceUrl", ""),
                videoId = videoId,
                fileName = fileName,
                mimeType = obj.optString("mimeType", "audio/mp4").ifBlank { "audio/mp4" },
                sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                addedAtMs = obj.optLong("addedAtMs", 0L).coerceAtLeast(0L),
                thumbnailFileName = obj.optString("thumbnailFileName", "").trim(),
                audioBitrateKbps = obj.optInt("audioBitrateKbps", 0).coerceAtLeast(0),
                contentHash = contentHash,
                channelId = YouTubeRssReleases.sanitizeChannelId(obj.optString("channelId", "")),
            )
        }

        /** A lista que `toJsonArrayString` escreve, lida de volta (N6.1: a lista que chega do app antigo). */
        fun parseTracksJson(raw: String): List<PersonalPlaylistTrack>? = SafeJsonFile.parseJsonArrayItems(raw, ::parseTrack)
    }
}

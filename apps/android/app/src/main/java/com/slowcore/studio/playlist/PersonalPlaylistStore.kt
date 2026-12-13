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
)

class PersonalPlaylistStore(private val rootDir: File) {

    init {
        rootDir.mkdirs()
    }

    private val indexFile: File
        get() = File(rootDir, INDEX_FILE_NAME)

    @Synchronized
    fun list(): List<PersonalPlaylistTrack> {
        return readTracksInternal()
    }

    @Synchronized
    fun findByVideoId(videoId: String): PersonalPlaylistTrack? {
        return readTracksInternal().firstOrNull { it.videoId == videoId }
    }

    @Synchronized
    fun findById(id: String): PersonalPlaylistTrack? {
        return readTracksInternal().firstOrNull { it.id == id }
    }

    @Synchronized
    fun addOrUpdate(track: PersonalPlaylistTrack): List<PersonalPlaylistTrack> {
        val current = readTracksInternal().toMutableList()
        val existingIdx = current.indexOfFirst { it.id == track.id || it.videoId == track.videoId }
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
        if (!indexFile.isFile) {
            return emptyList()
        }
        val raw = try {
            indexFile.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            return emptyList()
        }
        if (raw.isBlank()) {
            return emptyList()
        }
        val jsonArray = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return emptyList()
        }

        val tracks = mutableListOf<PersonalPlaylistTrack>()
        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.optJSONObject(i) ?: continue
            val track = parseTrack(obj) ?: continue
            val audioFile = resolveTrackFile(track.fileName) ?: continue
            tracks.add(track.copy(sizeBytes = audioFile.length()))
        }
        return tracks
    }

    private fun writeTracksInternal(tracks: List<PersonalPlaylistTrack>) {
        rootDir.mkdirs()
        val array = JSONArray()
        for (track in tracks) {
            array.put(trackToJson(track))
        }
        val tempFile = File(rootDir, "$INDEX_FILE_NAME.tmp")
        tempFile.writeText(array.toString(), Charsets.UTF_8)
        if (indexFile.exists()) {
            indexFile.delete()
        }
        if (!tempFile.renameTo(indexFile)) {
            indexFile.writeText(array.toString(), Charsets.UTF_8)
            tempFile.delete()
        }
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

    private fun parseTrack(obj: JSONObject): PersonalPlaylistTrack? {
        val id = obj.optString("id", "").trim()
        val title = obj.optString("title", "").trim()
        val videoId = obj.optString("videoId", "").trim()
        val fileName = obj.optString("fileName", "").trim()
        if (id.isEmpty() || title.isEmpty() || videoId.isEmpty() || fileName.isEmpty()) {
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
        )
    }

    private fun trackToJson(track: PersonalPlaylistTrack): JSONObject {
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
        }
    }

    companion object {
        const val PLAYLIST_URL_PREFIX = "https://appassets.androidplatform.net/playlist/"
        private const val INDEX_FILE_NAME = "playlist.json"
    }
}

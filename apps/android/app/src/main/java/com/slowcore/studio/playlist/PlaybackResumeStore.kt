package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Etapa 14.3: guarda e recupera o retrato de reprodução contínua no aparelho (`playback_resume.json`)
 * usando gravação atômica + cópia `.bak` via [SafeJsonFile].
 */
class PlaybackResumeStore(private val rootDir: File) {

    init {
        rootDir.mkdirs()
    }

    private val resumeFile: File
        get() = File(rootDir, FILE_NAME)

    private val safeFile: SafeJsonFile
        get() = SafeJsonFile(resumeFile)

    @Volatile
    var lastRecoveredFromBackup: Boolean = false
        private set

    @Synchronized
    fun loadRawJson(): String {
        return when (val res = safeFile.readWithBackup(::parseValidJson)) {
            is SafeJsonFile.ReadResult.Ok -> {
                lastRecoveredFromBackup = res.recoveredFromBackup
                res.value.toString()
            }
            SafeJsonFile.ReadResult.Missing, SafeJsonFile.ReadResult.Corrupted -> {
                lastRecoveredFromBackup = false
                ""
            }
        }
    }

    @Synchronized
    fun saveRawJson(rawJson: String): Boolean {
        if (rawJson.isBlank()) {
            return clear()
        }
        val parsed = parseValidJson(rawJson) ?: return false
        safeFile.writeAtomically(
            parsed.toString(),
            isValidExisting = { parseValidJson(it) != null },
        )
        return true
    }

    @Synchronized
    fun clear(): Boolean {
        lastRecoveredFromBackup = false
        var ok = true
        for (target in listOf(safeFile.file, safeFile.backupFile, safeFile.corruptArchiveFile)) {
            if (target.exists() && !target.delete()) {
                ok = false
            }
        }
        return ok
    }

    private fun parseValidJson(raw: String): JSONObject? {
        if (raw.isBlank() || raw.length > MAX_JSON_CHARS) return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (obj.optInt("version", 0) != SCHEMA_VERSION) return null

        val queueArray = obj.optJSONArray("queueTrackIds") ?: return null
        if (queueArray.length() == 0 || queueArray.length() > MAX_QUEUE_TRACKS) return null
        var hasValidQueueTrackId = false
        for (i in 0 until queueArray.length()) {
            val trackId = (queueArray.opt(i) as? String)?.trim().orEmpty()
            if (trackId.isEmpty()) return null
            hasValidQueueTrackId = true
        }
        if (!hasValidQueueTrackId) return null

        val currentTrackId = obj.optString("currentTrackId", "").trim()
        if (currentTrackId.isEmpty()) return null

        val pos = obj.optDouble("positionSeconds", Double.NaN)
        if (pos.isNaN() || pos.isInfinite() || pos < 0.0) return null

        return obj
    }

    companion object {
        const val FILE_NAME = "playback_resume.json"
        const val SCHEMA_VERSION = 1
        const val MAX_JSON_CHARS = 64_000
        const val MAX_QUEUE_TRACKS = 500
    }
}

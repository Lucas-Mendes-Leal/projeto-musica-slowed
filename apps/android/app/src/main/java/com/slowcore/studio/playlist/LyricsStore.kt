package com.slowcore.studio.playlist

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Etapa 14.5 (Camada 1): guarda e recupera letras offline por música no aparelho (`lyrics/<chave>.json`),
 * com gravação atômica + cópia `.bak` via [SafeJsonFile].
 */
class LyricsStore(rootDir: File) {

    private val lyricsDir: File = File(rootDir, LYRICS_DIR_NAME).apply { mkdirs() }

    @Volatile
    var lastRecoveredFromBackup: Boolean = false
        private set

    fun fileNameForKey(trackKey: String): String? {
        val clean = trackKey.trim()
        if (clean.isEmpty()) return null
        if (SAFE_KEY_REGEX.matches(clean)) {
            return "$clean.json"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(clean.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return "key_$digest.json"
    }

    @Synchronized
    fun loadRawJson(trackKey: String): String {
        val file = resolveLyricsFile(trackKey) ?: return ""
        val safe = SafeJsonFile(file)
        return when (val res = safe.readWithBackup(::parseValidJson)) {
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
    fun saveRawJson(trackKey: String, rawJson: String): Boolean {
        val file = resolveLyricsFile(trackKey) ?: return false
        if (rawJson.isBlank()) {
            return delete(trackKey)
        }
        val parsed = parseValidJson(rawJson) ?: return false
        val safe = SafeJsonFile(file)
        safe.writeAtomically(
            parsed.toString(),
            isValidExisting = { parseValidJson(it) != null },
        )
        return true
    }

    @Synchronized
    fun saveSubtitleLrc(
        trackKey: String,
        lrcText: String,
        title: String,
        artist: String,
        durationSeconds: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (lrcText.isBlank()) return false
        val json = JSONObject().apply {
            put("version", SCHEMA_VERSION)
            put("trackKey", trackKey.trim().take(120))
            put("title", title.trim().take(160))
            put("artist", artist.trim().take(160))
            put("durationSeconds", durationSeconds.coerceAtLeast(0))
            put("syncedLyrics", lrcText.take(MAX_LYRICS_FIELD_CHARS))
            put("plainLyrics", JSONObject.NULL)
            put("source", "youtube-subtitles")
            put("offsetSeconds", 0.0)
            put("useDurationRatio", false)
            put("savedAtMs", nowMs)
        }.toString()
        return saveRawJson(trackKey, json)
    }

    @Synchronized
    fun delete(trackKey: String): Boolean {
        val file = resolveLyricsFile(trackKey) ?: return false
        val safe = SafeJsonFile(file)
        lastRecoveredFromBackup = false
        var ok = true
        for (target in listOf(safe.file, safe.backupFile, safe.corruptArchiveFile)) {
            if (target.exists() && !target.delete()) {
                ok = false
            }
        }
        return ok
    }

    private fun resolveLyricsFile(trackKey: String): File? {
        val fileName = fileNameForKey(trackKey) ?: return null
        val candidate = File(lyricsDir, fileName)
        return runCatching {
            val rootCanonical = lyricsDir.canonicalFile
            val fileCanonical = candidate.canonicalFile
            if (fileCanonical.parentFile == rootCanonical) fileCanonical else null
        }.getOrNull()
    }

    private fun parseValidJson(raw: String): JSONObject? {
        if (raw.isBlank() || raw.length > MAX_JSON_CHARS) return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (obj.optInt("version", 0) != SCHEMA_VERSION) return null
        val synced = obj.optString("syncedLyrics", "").trim()
        val plain = obj.optString("plainLyrics", "").trim()
        if (synced.isEmpty() && plain.isEmpty()) return null
        return obj
    }

    companion object {
        const val LYRICS_DIR_NAME = "lyrics"
        const val SCHEMA_VERSION = 1
        const val MAX_JSON_CHARS = 128_000
        const val MAX_LYRICS_FIELD_CHARS = 64_000
        private val SAFE_KEY_REGEX = Regex("""^[A-Za-z0-9._-]{1,80}$""")
    }
}

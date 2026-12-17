package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Fase 12 (Etapa 12.1): leitura e gravação segura para `playlist.json` e `playlists.json`.
 * Grava em arquivo temporário com `fd.sync()` antes de trocar o principal e mantém sempre
 * uma cópia anterior válida (`.bak`), evitando perder toda a biblioteca em caso de falha.
 */
class SafeJsonFile(val file: File) {

    val backupFile: File
        get() = File(file.parentFile, "${file.name}.bak")

    val corruptArchiveFile: File
        get() = File(file.parentFile, "${file.name}.corrupt")

    sealed class ReadResult<out T> {
        data object Missing : ReadResult<Nothing>()
        data class Ok<T>(val value: T, val recoveredFromBackup: Boolean) : ReadResult<T>()
        data object Corrupted : ReadResult<Nothing>()
    }

    fun <T> readWithBackup(parse: (String) -> T?): ReadResult<T> {
        var primaryHadContent = false
        if (file.isFile) {
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            if (raw != null && raw.isNotBlank()) {
                primaryHadContent = true
                val parsed = parse(raw)
                if (parsed != null) {
                    return ReadResult.Ok(parsed, recoveredFromBackup = false)
                }
            }
        }

        if (backupFile.isFile) {
            val bakRaw = runCatching { backupFile.readText(Charsets.UTF_8) }.getOrNull()
            if (bakRaw != null && bakRaw.isNotBlank()) {
                val parsedBak = parse(bakRaw)
                if (parsedBak != null) {
                    runCatching { writeTextAtomically(bakRaw, file) }
                    return ReadResult.Ok(parsedBak, recoveredFromBackup = true)
                }
            }
        }

        return if (primaryHadContent) ReadResult.Corrupted else ReadResult.Missing
    }

    fun writeAtomically(jsonText: String, isValidExisting: (String) -> Boolean) {
        val parent = file.parentFile
        parent?.mkdirs()

        if (file.isFile) {
            val existing = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            if (existing != null && existing.isNotBlank()) {
                if (isValidExisting(existing)) {
                    writeTextAtomically(existing, backupFile)
                } else if (!corruptArchiveFile.exists()) {
                    // Preserva conteúdo ilegível para diagnóstico sem sobrescrever o backup válido
                    runCatching { writeTextAtomically(existing, corruptArchiveFile) }
                }
            }
        }

        writeTextAtomically(jsonText, file)
    }

    fun <T> readOrDefault(
        defaultValue: T,
        onRecovered: ((Boolean) -> Unit)? = null,
        parse: (String) -> T?,
    ): T = when (val result = readWithBackup(parse)) {
        is ReadResult.Ok -> {
            onRecovered?.invoke(result.recoveredFromBackup)
            result.value
        }
        ReadResult.Missing, ReadResult.Corrupted -> {
            onRecovered?.invoke(false)
            defaultValue
        }
    }

    fun writeJsonArrayAtomically(
        items: Iterable<JSONObject>,
        indentSpaces: Int? = null,
        isValidExisting: (String) -> Boolean = { parseJsonArrayOrNull(it) != null },
    ) {
        val array = JSONArray()
        for (item in items) {
            array.put(item)
        }
        val payload = if (indentSpaces != null && indentSpaces >= 0) {
            array.toString(indentSpaces)
        } else {
            array.toString()
        }
        writeAtomically(jsonText = payload, isValidExisting = isValidExisting)
    }

    fun deleteAll(): Boolean {
        var ok = true
        for (target in listOf(file, backupFile, corruptArchiveFile)) {
            if (target.exists() && !target.delete()) {
                ok = false
            }
        }
        return ok
    }

    companion object {
        fun parseJsonArrayOrNull(raw: String): JSONArray? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return try {
                JSONArray(trimmed)
            } catch (_: Throwable) {
                null
            }
        }

        fun parseJsonObjectOrNull(raw: String, maxChars: Int = Int.MAX_VALUE): JSONObject? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || raw.length > maxChars) return null
            return try {
                JSONObject(trimmed)
            } catch (_: Throwable) {
                null
            }
        }

        fun <T> parseJsonArrayItems(raw: String, fromJson: (JSONObject) -> T?): List<T>? {
            val arr = parseJsonArrayOrNull(raw) ?: return null
            val out = mutableListOf<T>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                fromJson(obj)?.let(out::add)
            }
            return out
        }
    }

    private fun writeTextAtomically(content: String, destination: File) {
        val parent = destination.parentFile
        parent?.mkdirs()
        val tempFile = File(parent, "${destination.name}.new")
        FileOutputStream(tempFile).use { stream ->
            stream.write(content.toByteArray(Charsets.UTF_8))
            stream.flush()
            runCatching { stream.fd.sync() }
        }
        try {
            Files.move(
                tempFile.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tempFile.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: Exception) {
            tempFile.copyTo(destination, overwrite = true)
            tempFile.delete()
        }
    }
}

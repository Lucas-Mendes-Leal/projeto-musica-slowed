package com.slowcore.studio.playlist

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

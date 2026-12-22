package com.slowcore.studio.storage

import com.slowcore.studio.playlist.PersonalPlaylistStore
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * N6.1b: copia as músicas e as capas de outra biblioteca (a do app antigo) para esta.
 * Cada arquivo chega num `tmp_*` e só ganha o nome final quando está inteiro; a música só entra
 * na lista depois disso. Parar no meio não estraga nada: ao repetir, só vem o que falta.
 */
class LibraryTransfer(
    private val store: PersonalPlaylistStore,
    private val rootDir: File,
    private val open: (fileName: String) -> InputStream?,
) {
    data class Progress(val done: Int, val total: Int, val bytes: Long, val totalBytes: Long)

    data class Result(
        val copied: Int = 0,
        val alreadyHere: Int = 0,
        val failed: Int = 0,
        val missingCovers: Int = 0,
        val cancelled: Boolean = false,
    )

    private class Cancelled : Exception()

    fun copy(
        incoming: List<PersonalPlaylistTrack>,
        isCancelled: () -> Boolean = { false },
        onProgress: (Progress) -> Unit = {},
    ): Result {
        rootDir.mkdirs()
        // sobras de uma cópia que o Android matou no meio
        rootDir.listFiles().orEmpty().filter { it.name.startsWith(TMP_PREFIX) }.forEach { it.delete() }
        val missing = LibraryBridgeRules.missing(incoming, store.list())
        val totalBytes = missing.sumOf { it.sizeBytes }
        var result = Result(alreadyHere = incoming.size - missing.size)
        var bytesBefore = 0L
        try {
            missing.forEachIndexed { index, track ->
                fun tell(copied: Long) =
                    onProgress(Progress(index, missing.size, (bytesBefore + copied).coerceAtMost(totalBytes), totalBytes))
                if (isCancelled()) throw Cancelled()
                tell(0)
                val coverMissing = try {
                    copyTrack(track, isCancelled, ::tell)
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
                result = when (coverMissing) {
                    null -> result.copy(failed = result.failed + 1)
                    else -> result.copy(copied = result.copied + 1, missingCovers = result.missingCovers + if (coverMissing) 1 else 0)
                }
                bytesBefore += track.sizeBytes
            }
        } catch (_: Cancelled) {
            return result.copy(cancelled = true)
        }
        onProgress(Progress(missing.size, missing.size, totalBytes, totalBytes))
        return result
    }

    /** `true` se a música entrou, mas a capa não veio. */
    private fun copyTrack(track: PersonalPlaylistTrack, isCancelled: () -> Boolean, onBytes: (Long) -> Unit): Boolean {
        val audioName = freeName(track.fileName)
        val coverName = track.thumbnailFileName.takeIf(LibraryBridgeRules::isPlainName)?.let(::freeName).orEmpty()
        val audio = File(rootDir, audioName)
        copyFile(track.fileName, audio, track.sizeBytes, isCancelled, onBytes)
        val cover = File(rootDir, coverName)
        var hasCover = false
        try {
            if (coverName.isNotEmpty()) {
                hasCover = try {
                    copyFile(track.thumbnailFileName, cover, 0L, isCancelled) {}
                    true
                } catch (_: IOException) {
                    false // sem a capa, a música ainda vale
                }
            }
            store.addOrUpdate(
                track.copy(fileName = audioName, thumbnailFileName = if (hasCover) coverName else "", sizeBytes = audio.length()),
            )
        } catch (e: Exception) {
            audio.delete()
            if (hasCover) cover.delete()
            throw e
        }
        return track.thumbnailFileName.isNotEmpty() && !hasCover
    }

    private fun copyFile(name: String, target: File, expected: Long, isCancelled: () -> Boolean, onBytes: (Long) -> Unit) {
        val temp = File(rootDir, TMP_PREFIX + target.name)
        try {
            var copied = 0L
            (open(name) ?: throw IOException("sem arquivo")).use { input ->
                temp.outputStream().use { output ->
                    val block = ByteArray(BLOCK)
                    while (true) {
                        if (isCancelled()) throw Cancelled()
                        val n = input.read(block)
                        if (n < 0) break
                        output.write(block, 0, n)
                        copied += n
                        onBytes(copied)
                    }
                }
            }
            if (copied == 0L || (expected > 0L && copied != expected)) throw IOException("arquivo pela metade")
            target.delete() // só uma sobra sem dono: os nomes em uso não passam por freeName
            if (!temp.renameTo(target)) throw IOException("não deu para gravar")
        } finally {
            temp.delete()
        }
    }

    /** O mesmo nome do app antigo, ou outro se uma música daqui já usa esse. */
    private fun freeName(name: String): String {
        if (!LibraryBridgeRules.isPlainName(name)) throw IOException("nome de arquivo inválido")
        val used = LibraryBridgeRules.servableFiles(store.list())
        if (name !in used) return name
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        return generateSequence(2) { it + 1 }.map { "${base}_$it$ext" }.first { it !in used }
    }

    companion object {
        const val TMP_PREFIX = "tmp_bridge_"
        private const val BLOCK = 64 * 1024
    }
}

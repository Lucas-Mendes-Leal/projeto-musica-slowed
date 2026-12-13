package com.slowcore.studio.playlist

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Etapa 12.6: importa arquivos de áudio escolhidos pelo usuário no seletor do Android (SAF),
 * sem pedir permissão de armazenamento e sem varrer pastas. Lê nome, artista, duração e capa
 * embutida com [MediaMetadataRetriever] e evita duplicar pelo hash SHA-256 do conteúdo.
 */
object LocalDeviceTrackImporter {

    private val ALLOWED_EXTENSIONS = setOf("mp3", "m4a", "wav", "flac", "ogg", "opus", "aac", "webm")

    data class ImportedMetadata(
        val title: String = "",
        val author: String = "",
        val durationSeconds: Int = 0,
        val audioBitrateKbps: Int = 0,
        val embeddedArt: ByteArray? = null,
    )

    sealed class ImportOutcome {
        data class Added(val track: PersonalPlaylistTrack) : ImportOutcome()
        data class Duplicate(val track: PersonalPlaylistTrack) : ImportOutcome()
        data class Failed(val reason: String) : ImportOutcome()
    }

    data class ImportBatchResult(
        val addedTracks: List<PersonalPlaylistTrack>,
        val duplicateTracks: List<PersonalPlaylistTrack>,
        val failedCount: Int,
    )

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun fallbackTitleFromDisplayName(displayName: String?): String {
        val raw = displayName?.trim().orEmpty()
        if (raw.isEmpty()) return DEFAULT_LOCAL_TITLE
        val withoutExt = raw.replace(Regex("\\.[^.]{1,6}$"), "")
        val normalized = withoutExt
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        return normalized.ifEmpty { DEFAULT_LOCAL_TITLE }.take(120)
    }

    fun safeAudioExtension(displayName: String?, mimeType: String?): String {
        val extFromName = displayName
            ?.substringAfterLast('.', "")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        if (extFromName in ALLOWED_EXTENSIONS) {
            return extFromName
        }
        return when (mimeType?.lowercase()?.substringBefore(';')?.trim()) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/aac" -> "aac"
            "audio/webm" -> "webm"
            else -> "m4a"
        }
    }

    fun resolveMimeType(extension: String, rawMimeType: String?): String {
        val cleanRaw = rawMimeType?.trim()?.lowercase().orEmpty()
        if (cleanRaw.startsWith("audio/")) {
            return cleanRaw.substringBefore(';')
        }
        return when (extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "ogg" -> "audio/ogg"
            "opus" -> "audio/opus"
            "aac" -> "audio/aac"
            "webm" -> "audio/webm"
            else -> "audio/mp4"
        }
    }

    fun detectImageExtension(bytes: ByteArray): String {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) {
            return "png"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }
        return "jpg"
    }

    fun importPreparedFile(
        store: PersonalPlaylistStore,
        rootDir: File,
        tempFile: File,
        displayName: String?,
        mimeType: String?,
        metadata: ImportedMetadata,
        nowMs: Long = System.currentTimeMillis(),
    ): ImportOutcome {
        if (!tempFile.isFile || tempFile.length() <= 0L) {
            tempFile.delete()
            return ImportOutcome.Failed("Arquivo de áudio vazio ou ilegível.")
        }

        val contentHash = runCatching { sha256Hex(tempFile) }.getOrElse {
            tempFile.delete()
            return ImportOutcome.Failed("Não foi possível ler o conteúdo do arquivo.")
        }

        store.findByContentHash(contentHash)?.let { existing ->
            tempFile.delete()
            return ImportOutcome.Duplicate(existing)
        }

        rootDir.mkdirs()
        val shortHash = contentHash.take(16)
        val ext = safeAudioExtension(displayName, mimeType)
        val targetFileName = "local_${shortHash}.$ext"
        val targetFile = File(rootDir, targetFileName)

        if (!tempFile.renameTo(targetFile)) {
            val copied = runCatching {
                tempFile.copyTo(targetFile, overwrite = true)
                true
            }.getOrDefault(false)
            tempFile.delete()
            if (!copied || !targetFile.isFile) {
                targetFile.delete()
                return ImportOutcome.Failed("Falha ao copiar áudio para o armazenamento do app.")
            }
        }

        var thumbFileName = ""
        val art = metadata.embeddedArt
        if (art != null && art.isNotEmpty()) {
            val imgExt = detectImageExtension(art)
            val candidateThumb = "thumb_local_${shortHash}.$imgExt"
            val thumbFile = File(rootDir, candidateThumb)
            val savedArt = runCatching {
                thumbFile.writeBytes(art)
                true
            }.getOrDefault(false)
            if (savedArt && thumbFile.isFile) {
                thumbFileName = candidateThumb
            } else {
                thumbFile.delete()
            }
        }

        val track = PersonalPlaylistTrack(
            id = "local-$shortHash",
            title = metadata.title.trim().ifEmpty { fallbackTitleFromDisplayName(displayName) },
            author = metadata.author.trim(),
            durationSeconds = metadata.durationSeconds.coerceAtLeast(0),
            sourceUrl = "",
            videoId = "",
            fileName = targetFileName,
            mimeType = resolveMimeType(ext, mimeType),
            sizeBytes = targetFile.length(),
            addedAtMs = nowMs,
            thumbnailFileName = thumbFileName,
            audioBitrateKbps = metadata.audioBitrateKbps.coerceAtLeast(0),
            contentHash = contentHash,
        )
        store.addOrUpdate(track)
        return ImportOutcome.Added(track)
    }

    fun importFromUris(
        context: Context,
        uris: List<Uri>,
        store: PersonalPlaylistStore,
        rootDir: File,
    ): ImportBatchResult {
        val resolver = context.contentResolver
        val added = mutableListOf<PersonalPlaylistTrack>()
        val duplicates = mutableListOf<PersonalPlaylistTrack>()
        var failed = 0
        rootDir.mkdirs()

        for (uri in uris) {
            val displayName = queryDisplayName(context, uri)
            val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
            val tempFile = File(rootDir, "tmp_import_${UUID.randomUUID()}")
            val copied = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output, 16 * 1024)
                    }
                    true
                } ?: false
            }.getOrDefault(false)

            if (!copied || !tempFile.isFile || tempFile.length() <= 0L) {
                tempFile.delete()
                failed += 1
                continue
            }

            val metadata = readMetadata(tempFile)
            when (
                val outcome = importPreparedFile(
                    store = store,
                    rootDir = rootDir,
                    tempFile = tempFile,
                    displayName = displayName,
                    mimeType = mimeType,
                    metadata = metadata,
                )
            ) {
                is ImportOutcome.Added -> added.add(outcome.track)
                is ImportOutcome.Duplicate -> duplicates.add(outcome.track)
                is ImportOutcome.Failed -> failed += 1
            }
        }

        return ImportBatchResult(
            addedTracks = added,
            duplicateTracks = duplicates,
            failedCount = failed,
        )
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun readMetadata(file: File): ImportedMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                ?: ""
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull() ?: 0L
            val embeddedArt = runCatching { retriever.embeddedPicture }.getOrNull()

            ImportedMetadata(
                title = title,
                author = artist,
                durationSeconds = (durationMs / 1000L).toInt().coerceAtLeast(0),
                audioBitrateKbps = (bitrateBps / 1000L).toInt().coerceAtLeast(0),
                embeddedArt = embeddedArt,
            )
        } catch (_: Exception) {
            ImportedMetadata()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private const val DEFAULT_LOCAL_TITLE = "Áudio do celular"
}

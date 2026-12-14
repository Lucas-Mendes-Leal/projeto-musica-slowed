package com.slowcore.studio

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.slowcore.studio.storage.LocalBackupArchive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

object LocalWavSaver {

    internal const val MAX_WAV_BYTES = 128 * 1024 * 1024
    internal const val MAX_JSON_BYTES = 2 * 1024 * 1024
    internal const val MAX_BACKUP_JSON_BYTES = LocalBackupArchive.MAX_BACKUP_BYTES

    fun sanitizeFileName(rawName: String, fallback: String): String {
        val baseOnly = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = baseOnly
            .replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001F]"), "-")
            .replace(Regex("\\s+"), "-")
            .trim('.')
        return if (cleaned.isNotEmpty()) cleaned else fallback
    }

    internal fun decodeValidatedWavBase64(
        rawBase64: String,
        maxBytes: Int = MAX_WAV_BYTES,
    ): ByteArray? {
        val trimmed = rawBase64.trim()
        if (trimmed.isEmpty()) return null
        val payload = trimmed
            .removePrefix("data:audio/wav;base64,")
            .removePrefix("data:audio/x-wav;base64,")
            .trim()
        if (payload.isEmpty() || payload.length > maxBytes.toLong() * 2L) return null
        val bytes =
            try {
                java.util.Base64.getMimeDecoder().decode(payload)
            } catch (_: IllegalArgumentException) {
                return null
            }
        if (bytes.size < 12 || bytes.size > maxBytes) return null
        // Cabeçalho obrigatório: RIFF....WAVE
        if (
            bytes[0] != 'R'.code.toByte() ||
            bytes[1] != 'I'.code.toByte() ||
            bytes[2] != 'F'.code.toByte() ||
            bytes[3] != 'F'.code.toByte() ||
            bytes[8] != 'W'.code.toByte() ||
            bytes[9] != 'A'.code.toByte() ||
            bytes[10] != 'V'.code.toByte() ||
            bytes[11] != 'E'.code.toByte()
        ) {
            return null
        }
        return bytes
    }

    internal fun validateJsonTextBytes(
        jsonText: String,
        maxBytes: Int = MAX_JSON_BYTES,
    ): ByteArray? {
        if (jsonText.isBlank()) return null
        val bytes = jsonText.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || bytes.size > maxBytes) return null
        return bytes
    }

    fun saveBase64Wav(context: Context, base64Data: String, fileName: String): Boolean {
        val bytes = decodeValidatedWavBase64(base64Data) ?: return false
        return try {
            val cleanName = sanitizeFileName(fileName, "slowcore-musica.wav")
            writeStreamToDownloads(context, cleanName, "audio/wav") { output ->
                output.write(bytes)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun saveJsonText(context: Context, jsonText: String, fileName: String): Boolean {
        val bytes = validateJsonTextBytes(jsonText) ?: return false
        return try {
            val cleanName = sanitizeFileName(fileName, "slowcore-presets.json")
            writeStreamToDownloads(context, cleanName, "application/json") { output ->
                output.write(bytes)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun saveBackupJsonText(context: Context, jsonText: String, fileName: String): Boolean {
        val bytes = validateJsonTextBytes(jsonText, MAX_BACKUP_JSON_BYTES) ?: return false
        return try {
            val cleanName = sanitizeFileName(fileName, "slowcore-backup.json")
                .let { if (it.endsWith(".json", ignoreCase = true)) it else "$it.json" }
            writeStreamToDownloads(context, cleanName, "application/json") { output ->
                output.write(bytes)
            }
        } catch (_: Exception) {
            false
        }
    }

    internal fun readBoundedUtf8(
        input: InputStream,
        maxBytes: Int = MAX_BACKUP_JSON_BYTES,
    ): String? {
        if (maxBytes <= 0) return null
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                return null
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray().toString(Charsets.UTF_8)
    }

    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(),
        0x50,
        0x4E,
        0x47,
        0x0D,
        0x0A,
        0x1A,
        0x0A,
    )

    internal fun decodeValidatedPngBase64(
        rawBase64: String,
        maxBytes: Int = 10 * 1024 * 1024,
    ): ByteArray? {
        val trimmed = rawBase64.trim()
        if (trimmed.isEmpty()) return null
        val payload = trimmed.removePrefix("data:image/png;base64,").trim()
        if (payload.isEmpty() || payload.length > maxBytes * 2) return null
        val bytes =
            try {
                java.util.Base64.getMimeDecoder().decode(payload)
            } catch (_: IllegalArgumentException) {
                return null
            }
        if (bytes.size < 8 || bytes.size > maxBytes) return null
        for (i in PNG_MAGIC.indices) {
            if (bytes[i] != PNG_MAGIC[i]) return null
        }
        return bytes
    }

    private fun writeShareFile(cacheDir: File, bytes: ByteArray, cleanName: String): File {
        val shareDir = File(cacheDir, "shares")
        shareDir.mkdirs()
        val outFile = File(shareDir, cleanName)
        FileOutputStream(outFile).use { output ->
            output.write(bytes)
            output.flush()
        }
        // Mantém no máximo 5 arquivos temporários em cache/shares
        val existing = shareDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        for (stale in existing.drop(5)) {
            stale.delete()
        }
        return outFile
    }

    internal fun prepareSharePngFile(
        cacheDir: File,
        base64Data: String,
        fileName: String,
    ): File? {
        val bytes = decodeValidatedPngBase64(base64Data) ?: return null
        val cleanName = sanitizeFileName(fileName, "slowcore-retrospectiva.png")
            .let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" }
        return writeShareFile(cacheDir, bytes, cleanName)
    }

    internal fun prepareShareJsonFile(
        cacheDir: File,
        jsonText: String,
        fileName: String,
        maxBytes: Int = MAX_BACKUP_JSON_BYTES,
    ): File? {
        val bytes = validateJsonTextBytes(jsonText, maxBytes) ?: return null
        val cleanName = sanitizeFileName(fileName, "slowcore-backup.json")
            .let { if (it.endsWith(".json", ignoreCase = true)) it else "$it.json" }
        return writeShareFile(cacheDir, bytes, cleanName)
    }

    fun saveBase64Png(context: Context, base64Data: String, fileName: String): Boolean {
        val bytes = decodeValidatedPngBase64(base64Data) ?: return false
        val cleanName = sanitizeFileName(fileName, "slowcore-retrospectiva.png")
            .let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/SlowCore Studio",
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                return try {
                    val stream = resolver.openOutputStream(uri)
                        ?: run {
                            resolver.delete(uri, null, null)
                            return false
                        }
                    stream.use { output ->
                        output.write(bytes)
                        output.flush()
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    true
                } catch (_: Exception) {
                    resolver.delete(uri, null, null)
                    false
                }
            }
            val picturesDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                ?: context.filesDir
            val targetDir = File(picturesDir, "SlowCore Studio")
            targetDir.mkdirs()
            val outFile = File(targetDir, cleanName)
            FileOutputStream(outFile).use { output ->
                output.write(bytes)
                output.flush()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun shareFile(
        context: Context,
        outFile: File,
        mimeType: String,
        shareTitle: String,
        fallbackTitle: String,
    ): Boolean {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, outFile)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            clipData = ClipData.newRawUri(shareTitle, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(
            sendIntent,
            shareTitle.trim().ifEmpty { fallbackTitle },
        ).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
        return true
    }

    fun shareBase64Png(
        context: Context,
        base64Data: String,
        fileName: String,
        shareTitle: String,
    ): Boolean {
        return try {
            val outFile = prepareSharePngFile(context.cacheDir, base64Data, fileName) ?: return false
            shareFile(context, outFile, "image/png", shareTitle, "Compartilhar retrospectiva")
        } catch (_: Exception) {
            false
        }
    }

    fun shareJsonText(
        context: Context,
        jsonText: String,
        fileName: String,
        shareTitle: String,
    ): Boolean {
        return try {
            val outFile = prepareShareJsonFile(context.cacheDir, jsonText, fileName) ?: return false
            shareFile(context, outFile, "application/json", shareTitle, "Compartilhar backup do SlowCore")
        } catch (_: Exception) {
            false
        }
    }

    fun copyFileToDownloads(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
    ): Boolean {
        if (!sourceFile.isFile) {
            return false
        }
        return try {
            val cleanName = sanitizeFileName(displayName, sourceFile.name)
            FileInputStream(sourceFile).use { input ->
                writeStreamToDownloads(context, cleanName, mimeType) { output ->
                    copyStream(input, output)
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
    }

    private fun writeStreamToDownloads(
        context: Context,
        displayName: String,
        mimeType: String,
        writer: (OutputStream) -> Unit,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false

            return try {
                val stream = resolver.openOutputStream(uri)
                    ?: run {
                        resolver.delete(uri, null, null)
                        return false
                    }
                stream.use { output ->
                    writer(output)
                    output.flush()
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (_: Exception) {
                resolver.delete(uri, null, null)
                false
            }
        }

        val targetDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        targetDir.mkdirs()
        val outFile = File(targetDir, displayName)
        FileOutputStream(outFile).use { output ->
            writer(output)
            output.flush()
        }
        return true
    }
}

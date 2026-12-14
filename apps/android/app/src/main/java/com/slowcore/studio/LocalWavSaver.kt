package com.slowcore.studio

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

object LocalWavSaver {

    fun sanitizeFileName(rawName: String, fallback: String): String {
        val baseOnly = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = baseOnly
            .replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001F]"), "-")
            .replace(Regex("\\s+"), "-")
            .trim('.')
        return if (cleaned.isNotEmpty()) cleaned else fallback
    }

    fun saveBase64Wav(context: Context, base64Data: String, fileName: String): Boolean {
        return try {
            val cleanName = sanitizeFileName(fileName, "slowcore-musica.wav")
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            writeStreamToDownloads(context, cleanName, "audio/wav") { output ->
                output.write(bytes)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun saveJsonText(context: Context, jsonText: String, fileName: String): Boolean {
        return try {
            val cleanName = sanitizeFileName(fileName, "slowcore-presets.json")
            val bytes = jsonText.toByteArray(Charsets.UTF_8)
            writeStreamToDownloads(context, cleanName, "application/json") { output ->
                output.write(bytes)
            }
        } catch (_: Exception) {
            false
        }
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

    internal fun prepareSharePngFile(
        cacheDir: File,
        base64Data: String,
        fileName: String,
    ): File? {
        val bytes = decodeValidatedPngBase64(base64Data) ?: return null
        val cleanName = sanitizeFileName(fileName, "slowcore-retrospectiva.png")
            .let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" }
        val shareDir = File(cacheDir, "shares")
        shareDir.mkdirs()
        val outFile = File(shareDir, cleanName)
        FileOutputStream(outFile).use { output ->
            output.write(bytes)
            output.flush()
        }
        // Mantém no máximo 5 imagens temporárias em cache/shares
        val existing = shareDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        for (stale in existing.drop(5)) {
            stale.delete()
        }
        return outFile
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

    fun shareBase64Png(
        context: Context,
        base64Data: String,
        fileName: String,
        shareTitle: String,
    ): Boolean {
        return try {
            val outFile = prepareSharePngFile(context.cacheDir, base64Data, fileName) ?: return false
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, outFile)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                clipData = ClipData.newRawUri(shareTitle, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(
                sendIntent,
                shareTitle.trim().ifEmpty { "Compartilhar retrospectiva" },
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(chooser)
            true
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

package com.slowcore.studio

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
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

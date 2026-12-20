package com.slowcore.nativo.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Salva na pasta Música (exportações) ou em Downloads (N5.2d) do celular, onde os outros apps acham. Antes do
 * Android 10, na pasta do app.
 */
object MusicFolder {
    private const val FOLDER = "SlowCore Studio"

    class Saved(val fileName: String, val folder: String)

    /** [write] devolve false se a pessoa cancelou: o arquivo pela metade é apagado e a resposta é null. */
    fun saveWav(context: Context, name: String, write: (OutputStream) -> Boolean): Saved? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return saveInAppFolder(context, Environment.DIRECTORY_MUSIC, name, write)
        val folder = "${Environment.DIRECTORY_MUSIC}/$FOLDER"
        return save(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, folder, "Música/$FOLDER", name, "audio/wav", write)
    }

    /** N5.5b: uma imagem na pasta Imagens, onde a galeria acha. */
    fun savePng(context: Context, name: String, write: (OutputStream) -> Boolean): Saved {
        val saved = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            saveInAppFolder(context, Environment.DIRECTORY_PICTURES, name, write)
        } else {
            val folder = "${Environment.DIRECTORY_PICTURES}/$FOLDER"
            save(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, folder, "Imagens/$FOLDER", name, "image/png", write)
        }
        return saved ?: throw IOException("imagem vazia")
    }

    /** Uma cópia do arquivo, do jeito que ele é. */
    fun saveToDownloads(context: Context, name: String, source: File): Saved =
        saveToDownloads(context, name, source.extension) { out -> source.inputStream().use { it.copyTo(out, 64 * 1024) } > 0 }

    fun saveToDownloads(context: Context, name: String, extension: String, copy: (OutputStream) -> Boolean): Saved {
        val saved = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            saveInAppFolder(context, Environment.DIRECTORY_DOWNLOADS, name, copy)
        } else {
            // o tipo vem da extensão: se os dois não combinam, o Android põe outra extensão no fim do nome
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase()) ?: "application/octet-stream"
            save(context, MediaStore.Downloads.EXTERNAL_CONTENT_URI, Environment.DIRECTORY_DOWNLOADS, "Downloads", name, mime, copy)
        }
        return saved ?: throw IOException("arquivo vazio")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun save(
        context: Context,
        collection: Uri,
        path: String,
        shownFolder: String,
        name: String,
        mime: String,
        write: (OutputStream) -> Boolean,
    ): Saved? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("sem acesso à pasta")
        var ok = false
        try {
            val written = (resolver.openOutputStream(uri) ?: throw IOException("sem acesso ao arquivo")).use(write)
            if (!written) return null
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            ok = true
        } finally {
            if (!ok) resolver.delete(uri, null, null)
        }
        // com um arquivo de mesmo nome, o Android põe "(1)" no fim
        val saved = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        return Saved(saved ?: name, shownFolder)
    }

    private fun saveInAppFolder(context: Context, type: String, name: String, write: (OutputStream) -> Boolean): Saved? {
        val folder = File(context.getExternalFilesDir(type) ?: context.filesDir, FOLDER).apply { mkdirs() }
        val file = File(folder, name)
        var ok = false
        try {
            ok = file.outputStream().use(write)
        } finally {
            if (!ok) file.delete()
        }
        return if (ok) Saved(name, folder.path) else null
    }
}

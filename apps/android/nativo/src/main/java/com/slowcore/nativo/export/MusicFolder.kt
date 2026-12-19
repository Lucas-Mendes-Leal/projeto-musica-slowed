package com.slowcore.nativo.export

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Salva na pasta Música do celular, onde os outros tocadores acham. Antes do Android 10, na pasta do app. */
object MusicFolder {
    private const val FOLDER = "SlowCore Studio"

    class Saved(val fileName: String, val folder: String)

    /** [write] devolve false se a pessoa cancelou: o arquivo pela metade é apagado e a resposta é null. */
    fun saveWav(context: Context, name: String, write: (OutputStream) -> Boolean): Saved? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return saveInAppFolder(context, name, write)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("sem acesso à pasta Música")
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
        return Saved(saved ?: name, "Música/$FOLDER")
    }

    private fun saveInAppFolder(context: Context, name: String, write: (OutputStream) -> Boolean): Saved? {
        val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir, FOLDER).apply { mkdirs() }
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

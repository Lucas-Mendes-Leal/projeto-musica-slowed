package com.slowcore.nativo.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** N5.5b: manda um arquivo para outro app, pela janela de compartilhar do Android. */
object ShareFile {
    private const val FOLDER = "shares"
    private const val KEEP = 5

    /** Escreve o arquivo (fora da linha da tela) e devolve o pedido, para abrir com `startActivity`. */
    fun prepare(context: Context, name: String, mime: String, title: String, write: (OutputStream) -> Boolean): Intent {
        val folder = File(context.cacheDir, FOLDER).apply { mkdirs() }
        val file = File(folder, name)
        if (!file.outputStream().use(write)) {
            file.delete()
            throw IOException("arquivo vazio")
        }
        // os anteriores ficam só até a outra ponta ter lido
        folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(title, uri) // a prévia na janela
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

package com.slowcore.nativo.discover

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** N5.5c: as capas dos lançamentos e das rádios, baixadas uma vez e guardadas no cache do app. */
object WebThumbnails {
    private const val MAX_BYTES = 512 * 1024
    private val HOSTS = listOf("ytimg.com", "ggpht.com", "googleusercontent.com")
    private val SAFE_NAME = Regex("[^A-Za-z0-9_-]")

    /** O arquivo da capa, ou null (sem internet, endereço estranho, imagem grande demais). Fora da linha da tela. */
    fun fetch(context: Context, url: String, key: String): String? {
        val address = runCatching { URL(url) }.getOrNull() ?: return null
        if (address.protocol != "https" || HOSTS.none { address.host == it || address.host.endsWith(".$it") }) return null
        val folder = File(context.cacheDir, "web-thumbs").apply { mkdirs() }
        val file = File(folder, key.replace(SAFE_NAME, "_").take(60) + ".jpg")
        if (file.length() > 0) return file.path
        return runCatching {
            val connection = address.openConnection() as HttpURLConnection
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            try {
                if (connection.responseCode != 200) return null
                val bytes = connection.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        if (out.size() > MAX_BYTES) return null
                    }
                    out.toByteArray()
                }
                val part = File(folder, file.name + ".part")
                part.writeBytes(bytes)
                if (!part.renameTo(file)) part.delete()
                file.path.takeIf { file.length() > 0 }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }
}

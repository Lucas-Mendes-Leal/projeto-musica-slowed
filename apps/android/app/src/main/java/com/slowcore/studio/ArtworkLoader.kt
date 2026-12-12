package com.slowcore.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.PersonalPlaylistStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URL
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

/** Etapa 10.8: capa da notificação, da Minha Playlist (arquivo local) ou da miniatura do YouTube. */
class ArtworkLoader(context: Context) {
    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Chama [onLoaded] na thread principal; sem capa ou com erro, não chama. */
    fun load(url: String, onLoaded: (Bitmap) -> Unit) {
        executor.execute {
            val bitmap = try {
                readBytes(url)?.let(::decode)
            } catch (error: Exception) {
                Log.w("SlowCoreMedia", "Capa não carregou", error)
                null
            }
            if (bitmap != null) mainHandler.post { onLoaded(bitmap) }
        }
    }

    fun close() {
        executor.shutdownNow()
    }

    private fun readBytes(url: String): ByteArray? {
        localFileName(url)?.let { name ->
            val file = File(PersonalPlaylistManager.playlistDir(appContext), name)
            return if (file.isFile && file.length() <= MAX_BYTES) file.readBytes() else null
        }
        if (!isYouTubeThumbnail(url)) return null
        val connection = URL(url).openConnection() as HttpsURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.instanceFollowRedirects = false
        return try {
            if (connection.responseCode != 200) return null
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    out.write(chunk, 0, read)
                    if (out.size() > MAX_BYTES) return null
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE_PX) sample *= 2
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    companion object {
        private const val MAX_BYTES = 4 * 1024 * 1024
        private const val MAX_SIDE_PX = 640
        private const val TIMEOUT_MS = 8_000

        /** Nome do arquivo quando a capa está na Minha Playlist (sem sair da pasta). */
        fun localFileName(url: String): String? {
            if (!url.startsWith(PersonalPlaylistStore.PLAYLIST_URL_PREFIX)) return null
            val name = url.removePrefix(PersonalPlaylistStore.PLAYLIST_URL_PREFIX)
            return name.takeIf { it.matches(Regex("[A-Za-z0-9_.-]+")) && ".." !in it }
        }

        /** Da internet, só a miniatura do próprio YouTube, por HTTPS. */
        fun isYouTubeThumbnail(url: String): Boolean = try {
            val uri = URI(url)
            uri.scheme == "https" && uri.host == "i.ytimg.com"
        } catch (_: Exception) {
            false
        }
    }
}

package com.slowcore.nativo.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.net.toUri
import com.slowcore.nativo.library.LibraryFiles
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * N5.1b: lê o artista e a capa do próprio arquivo da música, numa linha de baixa prioridade. A capa fica
 * guardada já reduzida em `cache/covers` (o Android pode limpar essa pasta; aí o arquivo é lido de novo), e
 * músicas do mesmo álbum dividem a mesma imagem. Quem lê o arquivo é o `MediaMetadataRetriever`, que roda num
 * processo do sistema: um arquivo estragado não derruba o app. [onReady] avisa na linha principal.
 * N5.2b: nas músicas da biblioteca, o artista e a capa são os guardados nela.
 */
class TrackDetailsLibrary(private val context: Context, private val onReady: () -> Unit) {
    private val folder = File(context.cacheDir, "covers")
    private val file = File(context.cacheDir, "track-details.json")
    private val cache = TrackDetails.Cache.fromJson(runCatching { file.readText() }.getOrNull())
    private val known = ConcurrentHashMap<String, TrackDetails>()
    private val checked = ConcurrentHashMap.newKeySet<String>()
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "slowcore-details")
    }
    @Volatile private var wanted: List<String> = emptyList()

    init {
        // o que já foi lido vale desde o começo (o arquivo é conferido depois, em want)
        cache.entries().forEach { (uri, e) -> if (hasCover(e.details)) known[uri] = e.details }
    }

    /** O que se sabe da música; null enquanto não foi lida. */
    fun detailsFor(uri: String): TrackDetails? = known[uri]

    fun coverUri(details: TrackDetails): Uri? = details.cover?.let { Uri.fromFile(File(folder, it)) }

    /** As músicas que vão aparecer logo, na ordem (a atual primeiro). */
    fun want(uris: List<String>) {
        wanted = uris.distinct()
        executor.execute(::work)
    }

    fun release() {
        wanted = emptyList()
        executor.shutdownNow()
    }

    private fun work() {
        val list = wanted
        for (uri in list) {
            // a pessoa pulou para outra música: a lista nova, já na espera, começa por ela
            if (wanted !== list || Thread.currentThread().isInterrupted) return
            if (!checked.add(uri)) continue
            val (size, modified) = stampOf(uri)
            val cached = cache.get(uri, size, modified)
            if (cached != null && hasCover(cached.details)) {
                // marca o uso; vai para o disco junto com a próxima leitura nova
                cache.put(uri, cached.copy(usedAtMs = System.currentTimeMillis()))
                publish(uri, cached.details)
                continue
            }
            val started = System.nanoTime()
            val details = read(uri)
            if (details == null) {
                known.remove(uri)
                continue
            }
            cache.put(uri, TrackDetails.Entry(details, size, modified, System.currentTimeMillis()))
            save()
            Log.i(
                TAG,
                "detalhes lidos em ${(System.nanoTime() - started) / 1_000_000} ms: " +
                    "${if (details.artist == null) "sem" else "com"} artista, ${if (details.cover == null) "sem" else "com"} capa",
            )
            publish(uri, details)
        }
    }

    private fun publish(uri: String, details: TrackDetails) {
        if (known.put(uri, details) != details) main.post(onReady)
    }

    private fun hasCover(details: TrackDetails) = details.cover == null || File(folder, details.cover).isFile

    private fun libraryTrack(uri: String): PersonalPlaylistTrack? {
        val file = LibraryFiles.fileOf(uri, PersonalPlaylistManager.playlistDir(context)) ?: return null
        return PersonalPlaylistManager.getStore(context).list().firstOrNull { it.fileName == file.name }
    }

    /** null se o arquivo não abre. */
    private fun read(uri: String): TrackDetails? {
        libraryTrack(uri)?.let { track ->
            val image = track.thumbnailFileName.takeIf { it.isNotBlank() && '/' !in it }
                ?.let { File(PersonalPlaylistManager.playlistDir(context), it) }?.takeIf { it.isFile }
            return TrackDetails(TrackDetails.cleanArtist(track.author), storeCover { image?.readBytes() })
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri.toUri())
            val artist = TrackDetails.cleanArtist(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST))
                ?: TrackDetails.cleanArtist(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
            TrackDetails(artist, storeCover { retriever.embeddedPicture })
        } catch (e: Exception) {
            Log.w(TAG, "não deu para ler os detalhes: ${e.javaClass.simpleName}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Reduz a capa e guarda; null se não há capa ou se a imagem não presta (a música continua com o artista). */
    private fun storeCover(picture: () -> ByteArray?): String? = try {
        picture()?.let { bytes ->
            val name = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) } + ".jpg"
            val target = File(folder, name)
            if (target.isFile || reduce(bytes)?.let { write(it, target) } == true) name else null
        }
    } catch (e: Exception) {
        Log.w(TAG, "capa não serviu: ${e.javaClass.simpleName}")
        null
    } catch (_: OutOfMemoryError) {
        Log.w(TAG, "capa grande demais para a memória")
        null
    }

    private fun reduce(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sample = TrackDetails.sampleSize(bounds.outWidth, bounds.outHeight) ?: return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val (width, height) = TrackDetails.fit(bitmap.width, bitmap.height)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    /** Escreve ao lado e troca o nome no fim: nunca fica meia imagem guardada. */
    private fun write(bitmap: Bitmap, target: File): Boolean {
        folder.mkdirs()
        val temp = File(folder, "new.tmp")
        val ok = temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return (ok && temp.renameTo(target)).also { if (!it) temp.delete() }
    }

    private fun save() {
        try {
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(cache.toJson())
            if (!temp.renameTo(file)) temp.delete()
            // capas de músicas que saíram da lista
            val used = cache.covers()
            folder.listFiles()?.forEach { if (it.name !in used) it.delete() }
        } catch (e: Exception) {
            Log.w(TAG, "não deu para guardar os detalhes: ${e.javaClass.simpleName}")
        }
    }

    /** Tamanho e data do arquivo (−1 = o Android não diz). */
    private fun stampOf(uri: String): Pair<Long, Long> = runCatching {
        LibraryFiles.fileOf(uri, PersonalPlaylistManager.playlistDir(context))?.let { return@runCatching it.length() to it.lastModified() }
        context.contentResolver.query(uri.toUri(), null, null, null, null)?.use { c ->
            fun long(column: String): Long {
                val i = c.getColumnIndex(column)
                return if (i >= 0 && !c.isNull(i)) c.getLong(i) else -1L
            }
            if (c.moveToFirst()) long(OpenableColumns.SIZE) to long(DocumentsContract.Document.COLUMN_LAST_MODIFIED) else null
        }
    }.getOrNull() ?: (-1L to -1L)

    private companion object {
        const val TAG = "SlowCoreDetails"
    }
}

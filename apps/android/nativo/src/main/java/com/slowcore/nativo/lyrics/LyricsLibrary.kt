package com.slowcore.nativo.lyrics

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.studio.playlist.LyricsText
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.StoredLyrics
import java.util.concurrent.Executors

/** A letra de uma música; [record] null = ela não tem. */
data class TrackLyrics(val key: String, val record: StoredLyrics?, val text: LyricsText.Parsed)

/**
 * N5.4a: a letra da música atual, guardada pelo mesmo `LyricsStore` do app antigo. Vive enquanto o app estiver aberto,
 * então girar a tela não lê de novo. O disco é lido fora da linha da tela.
 */
class LyricsLibrary private constructor(private val context: Context) {
    /** null = nenhuma música, ou ainda lendo do disco. */
    var current by mutableStateOf<TrackLyrics?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-lyrics").apply { isDaemon = true } }

    /** A última pedida: a leitura de uma música já trocada é descartada. */
    private var wanted: String? = null

    fun open(key: String?) {
        if (key == wanted) return
        wanted = key
        current = null
        if (key == null) return
        worker.execute {
            val record = runCatching { StoredLyrics.fromJson(store().loadRawJson(key)) }.getOrNull()
            val text = record?.parsed ?: LyricsText.Parsed.EMPTY
            main.post { if (wanted == key) current = TrackLyrics(key, record, text) }
        }
    }

    /** Guarda a letra da música [key]: aparece na hora e vai para o disco em seguida. */
    fun save(key: String, record: StoredLyrics) {
        val stamped = record.copy(trackKey = key, savedAtMs = System.currentTimeMillis())
        val before = current?.record
        val sameText = before != null && before.syncedLyrics == record.syncedLyrics && before.plainLyrics == record.plainLyrics
        if (wanted == key) current = TrackLyrics(key, stamped, if (sameText) current!!.text else stamped.parsed)
        write("guardar") { store().saveRawJson(key, stamped.toJson()) }
    }

    fun delete(key: String) {
        if (wanted == key) current = TrackLyrics(key, null, LyricsText.Parsed.EMPTY)
        write("apagar") {
            store().delete(key)
            store().loadRawJson(key).isEmpty()
        }
    }

    private fun write(what: String, action: () -> Boolean) = worker.execute {
        val result = runCatching(action)
        if (result.getOrDefault(false)) return@execute
        Log.w(TAG, "não deu para $what a letra: ${result.exceptionOrNull()?.javaClass?.simpleName}")
        main.post { Toast.makeText(context, "Não foi possível $what a letra agora.", Toast.LENGTH_LONG).show() }
    }

    private fun store() = PersonalPlaylistManager.getLyricsStore(context)

    companion object {
        private const val TAG = "SlowCoreLyrics"

        @Volatile private var instance: LyricsLibrary? = null

        fun get(context: Context): LyricsLibrary =
            instance ?: synchronized(this) { instance ?: LyricsLibrary(context.applicationContext).also { instance = it } }

        /**
         * Com que nome a letra fica guardada: o id da música da biblioteca, como no app antigo, ou o endereço dela no
         * celular. null = nada tocando, ou a biblioteca ainda está sendo lida.
         */
        fun keyOf(uri: String?, tracks: List<LibraryTrack>?): String? = when {
            uri == null -> null
            !uri.startsWith("file:") -> uri
            tracks == null -> null
            else -> tracks.firstOrNull { it.uri == uri }?.id ?: uri
        }
    }
}

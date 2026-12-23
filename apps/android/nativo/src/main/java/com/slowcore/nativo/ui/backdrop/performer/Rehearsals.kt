package com.slowcore.nativo.ui.backdrop.performer

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.net.toUri
import com.slowcore.core.audio.SongListener
import com.slowcore.core.audio.SongMap
import com.slowcore.core.audio.SongMapFile
import com.slowcore.studio.playlist.LyricsText
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.text.Normalizer
import java.util.concurrent.Executors

/**
 * N7.5: os ensaios. Só com o Intérprete na tela: ouve a música de agora e depois a próxima da fila, uma vez cada (o que foi
 * ouvido fica no cache do app), e monta a coreografia. [show] é a apresentação pronta. Mora no app, para não ensaiar de
 * novo ao trocar de aba.
 */
internal class Rehearsals private constructor(private val context: Context) {
    private class Wish(val uri: String, val next: String?, val finish: Double, val words: DoubleArray, val style: PerformerStyle?)

    private val folder = File(context.cacheDir, "interprete")
    private val styles = context.getSharedPreferences("performer_style", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        // quem espera está olhando para a tela, mas os toques e o som vêm antes
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 4); r.run() }, "slowcore-ear")
    }
    @Volatile private var wish: Wish? = null

    /** A última apresentação pronta; confira a música dela. */
    var show by mutableStateOf<Show?>(null)
        private set

    /** Uma música que não deu para ouvir: ele fica de pé, respirando. */
    var deaf by mutableStateOf<String?>(null)
        private set

    private var words by mutableStateOf<Pair<String, DoubleArray>?>(null)
    private var chosen by mutableIntStateOf(0)

    /** As sílabas da letra, quando a música tem. Um ajuste fino do tempo dela não muda a dança. */
    fun lyrics(uri: String?, syllables: DoubleArray) {
        if (uri == null || syllables.isEmpty() || words?.let { it.first == uri && it.second.size == syllables.size } == true) return
        words = uri to syllables
    }

    fun wordsFor(uri: String?): DoubleArray = words?.takeIf { it.first == uri }?.second ?: NONE

    /** O jeito escolhido à mão para esta música; null = Automático. */
    fun styleOf(uri: String?): PerformerStyle? {
        chosen // muda quando alguém escolhe
        return uri?.let { PerformerStyle.of(styles.getString(it, null)) }
    }

    fun choose(uri: String, style: PerformerStyle?) {
        styles.edit { if (style == null) remove(uri) else putString(uri, style.id) }
        chosen++
    }

    /** Ensaia [uri] até o segundo [finish] e deixa [next] já ouvida. */
    fun want(uri: String, next: String?, finish: Double) {
        wish = Wish(uri, next, finish, wordsFor(uri), styleOf(uri))
        worker.execute(::work)
    }

    fun rest() {
        wish = null
    }

    private var made: Wish? = null
    private var heard: Pair<String, SongMap>? = null

    private fun work() {
        val w = wish ?: return
        if (made.let { it == null || it.uri != w.uri || it.finish != w.finish || it.words !== w.words || it.style != w.style }) {
            val map = heard?.takeIf { it.first == w.uri }?.second ?: hear(w.uri)
            if (map == null) {
                if (wish?.uri == w.uri) main.post { deaf = w.uri }
                return
            }
            heard = w.uri to map
            if (wish !== w) return // já pediram outra coisa, que está na fila
            val t0 = System.nanoTime()
            val show = Show(w.uri, map, w.words, w.style, w.finish)
            Log.i(TAG, "coreografia pronta em ${(System.nanoTime() - t0) / 1_000_000} ms: ${show.style.label}, ${show.dance.peaks.size} ápices")
            made = w
            main.post { this.show = show }
        }
        if (w.next != null && w.next != w.uri && !saved(w.next).exists()) hear(w.next)
    }

    private fun saved(uri: String) = File(folder, "${uri.hashCode().toUInt().toString(16)}-${uri.length}-${sizeOf(uri)}")

    private fun hear(uri: String): SongMap? {
        val scheme = uri.toUri().scheme
        if (scheme != "content" && scheme != "file") return null // nada é baixado daqui
        val file = saved(uri)
        runCatching { DataInputStream(file.inputStream().buffered()).use(SongMapFile::read) }.getOrNull()?.let {
            file.setLastModified(System.currentTimeMillis())
            return it
        }
        val t0 = System.nanoTime()
        val map = SongListener.listen(context, uri.toUri()) { wish.let { it == null || (it.uri != uri && it.next != uri) } } ?: return null
        Log.i(TAG, "música de ${map.seconds.toInt()} s ouvida em ${(System.nanoTime() - t0) / 1_000_000} ms: ${"%.1f".format(map.bpm)} BPM")
        runCatching {
            folder.mkdirs()
            val temp = File(folder, "novo")
            DataOutputStream(temp.outputStream().buffered()).use { SongMapFile.write(map, it) }
            temp.renameTo(file)
            folder.listFiles()?.sortedByDescending(File::lastModified)?.drop(MOST_SAVED)?.forEach(File::delete)
        }
        return map
    }

    private fun sizeOf(uri: String): Long = runCatching {
        context.contentResolver.openAssetFileDescriptor(Uri.parse(uri), "r")?.use { it.length } ?: -1
    }.getOrDefault(-1L)

    companion object {
        private const val TAG = "SlowCoreEar"
        private const val MOST_SAVED = 300
        private val NONE = DoubleArray(0)
        private var instance: Rehearsals? = null

        /** Só na linha da tela. */
        fun get(context: Context): Rehearsals = instance ?: Rehearsals(context.applicationContext).also { instance = it }

        /**
         * Quando cada sílaba é cantada, mais ou menos: a letra só diz o começo do verso, então as sílabas dele se espalham até o
         * verso seguinte, sem passar do ritmo de uma fala normal.
         */
        fun syllables(lines: List<LyricsText.Line>, toTrack: (Double) -> Double): DoubleArray {
            val out = ArrayList<Double>()
            lines.forEachIndexed { i, line ->
                val n = countSyllables(line.text)
                if (n == 0) return@forEachIndexed
                val from = toTrack(line.timeSeconds)
                val room = (lines.getOrNull(i + 1)?.let { toTrack(it.timeSeconds) - from } ?: 9.0) * 0.92
                val step = minOf(room / n, SLOWEST_SYLLABLE)
                if (step > 0.02) for (k in 0 until n) out += from + step * k
            }
            return out.toDoubleArray().also { it.sort() }
        }

        /** Os grupos de vogais; no japonês, no chinês e no coreano, cada letra. */
        fun countSyllables(text: String): Int {
            if (text.startsWith('[') && text.endsWith(']')) return 0
            var n = 0
            var vowel = false
            for (c in Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)) {
                if (c in '\u0300'..'\u036F') continue
                if (c.code >= 0x2E80 && c.isLetter()) n++
                val now = c in VOWELS
                if (now && !vowel) n++
                vowel = now
            }
            return n
        }

        private const val VOWELS = "aeiouyаеиоуыэюяαεηιουω"
        private const val SLOWEST_SYLLABLE = 0.3
    }
}

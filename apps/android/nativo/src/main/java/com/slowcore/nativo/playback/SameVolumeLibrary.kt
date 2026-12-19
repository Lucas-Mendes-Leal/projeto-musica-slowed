package com.slowcore.nativo.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import com.slowcore.core.audio.TrackAnalyzer
import com.slowcore.core.audio.TrackLoudness
import com.slowcore.core.audio.TrackRhythm
import com.slowcore.core.audio.TrackWaveform
import com.slowcore.core.presets.AutoBpm
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * N4.7b: mede as músicas da fila numa linha de execução de baixa prioridade (a atual primeiro, depois as
 * seguintes) e guarda as medidas em `files/same-volume.json`, para cada música ser medida uma vez só.
 * O ganho de cada faixa sai de [gainFor], chamado pelo motor no começo de cada faixa.
 *
 * Diferente do app antigo, que decodifica a música inteira antes de tocar, aqui a música começa na hora:
 * se ela nunca foi medida, toca no volume original até a medida ficar pronta e então desliza devagar
 * (uns 3 s) para o volume igualado. O decodificador do Android mede uns 6 a 7 s de música por segundo num
 * celular de entrada, então as próximas da fila são medidas enquanto a atual toca. [onMeasured] avisa
 * (na linha principal) quando uma medida nova chega.
 *
 * N4.10a: a mesma leitura acha o ritmo e o timbre ([rhythmFor]), que ficam prontos antes do volume: só
 * dependem de 45 s da música. N4.10b: [bpmFor] é o ritmo que vale, com a correção feita à mão, que fica
 * guardada por música. N5.1c: a onda sai da mesma leitura ([waveFor]).
 */
class SameVolumeLibrary(private val context: Context, private val onMeasured: () -> Unit) {
    private val file = File(context.filesDir, FILE_NAME)
    private val cache: SameVolume.Cache = SameVolume.Cache.fromJson(runCatching { file.readText() }.getOrNull())
    private val known = ConcurrentHashMap<String, SameVolume.Entry>()
    private val checked = ConcurrentHashMap.newKeySet<String>()

    /** Ritmos achados em músicas cuja medida ainda não terminou. */
    private val earlyRhythm = ConcurrentHashMap<String, TrackRhythm.Result>()
    private val manualPrefs = context.getSharedPreferences(MANUAL_BPM_PREFS, Context.MODE_PRIVATE)
    private val manualBpm = ConcurrentHashMap<String, Int>()
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "slowcore-volume")
    }
    @Volatile private var wanted: List<String> = emptyList()

    /** Ligado por padrão, como no app antigo. */
    @Volatile var enabled: Boolean = true

    init {
        // o que já foi medido vale desde o começo (o tamanho do arquivo é conferido depois, na fila)
        cache.entries().forEach { (uri, entry) -> known[uri] = entry }
        manualPrefs.all.forEach { (uri, bpm) -> if (bpm is Int && AutoBpm.isValidBpm(bpm)) manualBpm[uri] = bpm }
    }

    /** O ganho da faixa (1 desligado ou sem medida). Rápido: chamado na linha do áudio. */
    fun gainFor(item: MediaItem): Float {
        if (!enabled) return 1f
        val e = known[item.mediaId] ?: return 1f
        return TrackLoudness.gainLinear(e.lufs, e.peak).toFloat()
    }

    /** O ganho em dB de uma música, se já foi medida (para o rótulo do botão). */
    fun gainDbFor(uri: String?): Double? = uri?.let { known[it]?.gainDb }

    fun lufsFor(uri: String?): Double? = uri?.let { known[it]?.lufs }

    /** O ritmo e o timbre de uma música, se já foram achados. */
    fun rhythmFor(uri: String?): TrackRhythm.Result? = uri?.let { known[it]?.rhythm ?: earlyRhythm[it] }

    /** A onda da música ([TrackWaveform.decode]), se já foi medida. */
    fun waveFor(uri: String?): String? = uri?.let { known[it]?.wave }

    fun manualBpmFor(uri: String?): Int? = uri?.let { manualBpm[it] }

    /** O ritmo que vale para o Automático: o corrigido à mão ou o detectado. */
    fun bpmFor(uri: String?): Int? = manualBpmFor(uri) ?: rhythmFor(uri)?.rhythm?.bpm

    fun timbreFor(uri: String?): AutoBpm.SpectralProfile? =
        rhythmFor(uri)?.timbre?.let { AutoBpm.SpectralProfile(it.subBassPct, it.muddinessPct, it.sibilancePct, it.brightnessHz) }

    /** Corrige o ritmo de uma música; null volta ao detectado. */
    fun setManualBpm(uri: String, bpm: Int?) {
        if (bpm == null) {
            manualBpm.remove(uri)
            manualPrefs.edit().remove(uri).apply()
        } else {
            manualBpm[uri] = bpm
            manualPrefs.edit().putInt(uri, bpm).apply()
        }
    }

    /** As músicas a medir, na ordem (a atual primeiro). Pode ser chamado de novo a qualquer hora. */
    fun want(uris: List<String>) {
        wanted = uris.distinct()
        executor.execute(::work)
    }

    fun release() {
        wanted = emptyList()
        executor.shutdownNow()
    }

    private fun work() {
        for (uri in wanted) {
            if (Thread.currentThread().isInterrupted) return
            if (uri in checked) continue
            val size = sizeOf(uri)
            val cached = cache.get(uri, size)
            if (cached != null) {
                known[uri] = cached
                if (cached.rhythm != null && cached.wave != null) {
                    checked += uri
                    continue
                }
            } else {
                known.remove(uri) // arquivo trocado: a medida antiga não vale mais
            }
            earlyRhythm.remove(uri)
            val t0 = System.nanoTime()
            val result = TrackAnalyzer.analyze(
                context,
                uri.toUri(),
                onRhythm = {
                    earlyRhythm[uri] = it
                    Log.i(TAG, "ritmo achado em ${(System.nanoTime() - t0) / 1_000_000} ms: ${it.rhythm.bpm ?: "não detectado"} BPM")
                    main.post(onMeasured)
                },
                isCancelled = { uri !in wanted || Thread.currentThread().isInterrupted },
            )
            if (result == null) {
                if (uri in wanted) checked += uri // não abre: não tenta de novo nesta sessão
                continue
            }
            val ms = (System.nanoTime() - t0) / 1_000_000
            val loudness = result.loudness
            val entry = SameVolume.Entry(loudness.lufs, loudness.peak, size, System.currentTimeMillis(), result.rhythm, TrackWaveform.encode(result.waveform))
            known[uri] = entry
            earlyRhythm.remove(uri)
            checked += uri
            cache.put(uri, entry)
            save()
            Log.i(
                TAG,
                "música medida em $ms ms: ${"%.1f".format(loudness.lufs)} LUFS, pico ${"%.2f".format(loudness.peak)} → " +
                    TrackLoudness.gainLabel(entry.gainDb) + ", ritmo ${result.rhythm.rhythm.bpm ?: "não detectado"} BPM",
            )
            main.post(onMeasured)
        }
    }

    private fun save() {
        try {
            val temp = File(file.parentFile, "$FILE_NAME.tmp")
            temp.writeText(cache.toJson())
            if (!temp.renameTo(file)) temp.delete()
        } catch (e: Exception) {
            Log.w(TAG, "não deu para guardar as medidas: ${e.javaClass.simpleName}")
        }
    }

    private fun sizeOf(uri: String): Long = runCatching {
        val u = Uri.parse(uri)
        when (u.scheme) {
            "file" -> File(u.path!!).length()
            "content" -> context.contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            } ?: -1L
            else -> -1L
        }
    }.getOrDefault(-1L)

    private companion object {
        const val TAG = "SlowCoreVolume"
        const val FILE_NAME = "same-volume.json"
        const val MANUAL_BPM_PREFS = "manual-bpm"
    }
}

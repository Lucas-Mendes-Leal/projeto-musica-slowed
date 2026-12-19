package com.slowcore.core.audio

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log

/**
 * Analisa uma música inteira do jeito do app antigo, decodificando o arquivo uma vez só, aos pedaços, fora
 * da linha do áudio: o volume (LUFS) e o pico ([TrackLoudness], N4.7b) e o ritmo e o timbre ([TrackRhythm],
 * N4.10a).
 */
object TrackAnalyzer {
    data class Analysis(val loudness: TrackLoudness.Result, val rhythm: TrackRhythm.Result)

    /**
     * null se foi cancelado ou o arquivo não abre. [onRhythm] recebe o ritmo assim que os 45 s dele foram
     * decodificados, bem antes do fim de uma música comprida.
     */
    fun analyze(
        context: Context,
        uri: Uri,
        onRhythm: (TrackRhythm.Result) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Analysis? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val durationUs = audioDurationUs(extractor)
            var meter: TrackLoudness.Meter? = null
            var collector: TrackRhythm.Collector? = null
            var rhythm: TrackRhythm.Result? = null
            var meterChannels = 0
            var meterRate = 0
            val done = AudioDecoder.decode(extractor, { samples, count, channels, rate ->
                if (meter == null || channels != meterChannels || rate != meterRate) {
                    // o formato só muda antes do primeiro pedaço; se mudar depois, recomeça a medida
                    meter = TrackLoudness.Meter(rate, channels)
                    collector = TrackRhythm.Collector(rate, channels, Math.round(durationUs * rate / 1e6))
                    rhythm = null
                    meterChannels = channels
                    meterRate = rate
                }
                meter!!.add(samples, count)
                if (collector?.add(samples, count) == true) {
                    rhythm = collector!!.result().also(onRhythm)
                    collector = null // solta os 45 s da memória
                }
            }, isCancelled)
            if (!done) return null
            Analysis(
                loudness = meter?.result() ?: TrackLoudness.Result(TrackLoudness.MIN_MUSIC_LUFS, 0.0),
                rhythm = rhythm ?: collector?.result() ?: TrackRhythm.analyze(FloatArray(0), 0, 48000),
            )
        } catch (e: Exception) {
            Log.w("SlowCoreVolume", "não deu para medir a música: ${e.javaClass.simpleName}")
            null
        } finally {
            extractor.release()
        }
    }

    /** A duração escrita no arquivo, 0 se não houver. */
    private fun audioDurationUs(extractor: MediaExtractor): Long {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") != true) continue
            return if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        }
        return 0L
    }
}

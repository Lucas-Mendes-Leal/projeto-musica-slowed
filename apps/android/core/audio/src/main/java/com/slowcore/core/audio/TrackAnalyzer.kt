package com.slowcore.core.audio

import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import android.util.Log

/**
 * N4.7b: mede o volume (LUFS) e o pico de uma música inteira do jeito do app antigo ([TrackLoudness]),
 * decodificando o arquivo aos pedaços, sem guardar a música na memória. Fica fora da linha do áudio.
 */
object TrackAnalyzer {
    /** null se foi cancelado ou o arquivo não abre. */
    fun analyze(context: Context, uri: Uri, isCancelled: () -> Boolean = { false }): TrackLoudness.Result? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var meter: TrackLoudness.Meter? = null
            var meterChannels = 0
            var meterRate = 0
            val done = AudioDecoder.decode(extractor, { samples, count, channels, rate ->
                if (meter == null || channels != meterChannels || rate != meterRate) {
                    // o formato só muda antes do primeiro pedaço; se mudar depois, recomeça a medida
                    meter = TrackLoudness.Meter(rate, channels)
                    meterChannels = channels
                    meterRate = rate
                }
                meter!!.add(samples, count)
            }, isCancelled)
            if (done) meter?.result() ?: TrackLoudness.Result(TrackLoudness.MIN_MUSIC_LUFS, 0.0) else null
        } catch (e: Exception) {
            Log.w("SlowCoreVolume", "não deu para medir a música: ${e.javaClass.simpleName}")
            null
        } finally {
            extractor.release()
        }
    }
}

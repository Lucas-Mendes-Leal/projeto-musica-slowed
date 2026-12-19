package com.slowcore.core.audio

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import java.nio.ByteOrder

/**
 * Analisa uma música inteira do jeito do app antigo, decodificando o arquivo uma vez só, aos pedaços, fora
 * da linha do áudio: o volume (LUFS) e o pico ([TrackLoudness], N4.7b) e o ritmo e o timbre ([TrackRhythm],
 * N4.10a) e a onda ([TrackWaveform], N5.1c).
 */
object TrackAnalyzer {
    data class Analysis(val loudness: TrackLoudness.Result, val rhythm: TrackRhythm.Result, val waveform: IntArray)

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
            val format = audioFormat(extractor)
            var meter: TrackLoudness.Meter? = null
            var collector: TrackRhythm.Collector? = null
            var wave: TrackWaveform.Collector? = null
            var rhythm: TrackRhythm.Result? = null
            var meterChannels = 0
            var meterRate = 0
            val done = AudioDecoder.decode(extractor, { samples, count, channels, rate ->
                if (meter == null || channels != meterChannels || rate != meterRate) {
                    // o formato só muda antes do primeiro pedaço; se mudar depois, recomeça a medida
                    meter = TrackLoudness.Meter(rate, channels)
                    val expected = expectedFrames(format, rate)
                    collector = TrackRhythm.Collector(rate, channels, expected)
                    wave = TrackWaveform.Collector(channels, expected)
                    rhythm = null
                    meterChannels = channels
                    meterRate = rate
                }
                meter!!.add(samples, count)
                wave!!.add(samples, count)
                if (collector?.add(samples, count) == true) {
                    rhythm = collector!!.result().also(onRhythm)
                    collector = null // solta os 45 s da memória
                }
            }, isCancelled)
            if (!done) return null
            Analysis(
                loudness = meter?.result() ?: TrackLoudness.Result(TrackLoudness.MIN_MUSIC_LUFS, 0.0),
                rhythm = rhythm ?: collector?.result() ?: TrackRhythm.analyze(FloatArray(0), 0, 48000),
                waveform = wave?.result() ?: IntArray(TrackWaveform.BARS),
            )
        } catch (e: Exception) {
            Log.w("SlowCoreVolume", "não deu para medir a música: ${e.javaClass.simpleName}")
            null
        } finally {
            extractor.release()
        }
    }

    internal fun audioFormat(extractor: MediaExtractor): MediaFormat? =
        (0 until extractor.trackCount).map(extractor::getTrackFormat)
            .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }

    /** Quantos quadros a música tem depois de decodificada, pela duração escrita no arquivo; 0 se não houver. */
    internal fun expectedFrames(format: MediaFormat?, rate: Int): Long {
        if (format == null || !format.containsKey(MediaFormat.KEY_DURATION)) return 0L
        val declared = Math.round(format.getLong(MediaFormat.KEY_DURATION) * rate / 1e6)
        fun trimmed(key: String) = format.containsKey(key) && format.getInteger(key) > 0
        return when (format.getString(MediaFormat.KEY_MIME)) {
            MediaFormat.MIMETYPE_AUDIO_OPUS -> {
                // csd-1: o começo a descartar, em nanossegundos
                val skip = format.getByteBuffer("csd-1")?.duplicate()?.order(ByteOrder.nativeOrder())
                val skipNs = if (skip != null && skip.remaining() >= 8) skip.getLong(skip.position()) else 0L
                TrackRhythm.decodedFrames(declared, OPUS_PACKET_FRAMES, Math.round(skipNs * rate / 1e9).toInt())
            }
            MediaFormat.MIMETYPE_AUDIO_AAC ->
                if (trimmed(MediaFormat.KEY_ENCODER_DELAY) || trimmed(MediaFormat.KEY_ENCODER_PADDING)) declared
                else TrackRhythm.decodedFrames(declared, AAC_PACKET_FRAMES, 0)
            else -> declared
        }
    }

    /** 20 ms em 48 kHz, o pacote comum do Opus. */
    private const val OPUS_PACKET_FRAMES = 960
    private const val AAC_PACKET_FRAMES = 1024
}

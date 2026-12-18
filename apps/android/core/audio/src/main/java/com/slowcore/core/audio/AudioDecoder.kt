package com.slowcore.core.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteOrder

/**
 * Decodifica a primeira trilha de áudio de um arquivo com o decodificador do Android, aos pedaços, em PCM
 * 16 bits intercalado (o mesmo que o ExoPlayer entrega ao motor). Usado pela chuva (N4.6c, o arquivo
 * inteiro) e pela análise do "mesmo volume" (N4.7b, medido aos pedaços, sem guardar a música).
 */
object AudioDecoder {
    fun interface Sink {
        /** `samples[0 until count]`, intercalado, com os canais e a taxa de agora. */
        fun accept(samples: ShortArray, count: Int, channels: Int, sampleRate: Int)
    }

    /** Decodifica tudo; [isCancelled] é consultado entre os pedaços. Devolve false se foi cancelado. */
    fun decode(extractor: MediaExtractor, sink: Sink, isCancelled: () -> Boolean = { false }): Boolean {
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw IllegalArgumentException("o arquivo não tem áudio")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var floatPcm = false
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        var shorts = ShortArray(16384)
        var floats = FloatArray(0)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            /** Trata uma saída do decodificador; true no fim da música. */
            fun take(index: Int): Boolean {
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val out = codec.outputFormat
                    channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floatPcm = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        out.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    return false
                }
                if (index < 0) return false
                val bytes = codec.getOutputBuffer(index)!!
                bytes.position(info.offset)
                bytes.limit(info.offset + info.size)
                bytes.order(ByteOrder.nativeOrder())
                val count = if (floatPcm) info.size / 4 else info.size / 2
                if (shorts.size < count) shorts = ShortArray(count)
                if (floatPcm) {
                    if (floats.size < count) floats = FloatArray(count)
                    bytes.asFloatBuffer().get(floats, 0, count)
                    for (k in 0 until count) shorts[k] = (floats[k] * 32768f).coerceIn(-32768f, 32767f).toInt().toShort()
                } else {
                    bytes.asShortBuffer().get(shorts, 0, count)
                }
                codec.releaseOutputBuffer(index, false)
                if (count > 0) sink.accept(shorts, count, channels, sampleRate)
                return info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            }
            while (true) {
                if (isCancelled()) return false
                var progressed = false
                // entrega todos os pacotes que couberem, sem esperar
                while (!inputDone) {
                    val index = codec.dequeueInputBuffer(0)
                    if (index < 0) break
                    val read = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    if (read < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, read, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                    progressed = true
                }
                // recolhe tudo o que já saiu, sem esperar (e volta a entregar pacotes logo em seguida)
                while (true) {
                    val index = codec.dequeueOutputBuffer(info, 0L)
                    if (index == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    progressed = true
                    if (take(index)) return true
                }
                // nada para fazer agora: espera um pouco pela próxima saída (o decodificador roda noutro processo)
                if (!progressed) {
                    val index = codec.dequeueOutputBuffer(info, WAIT_US)
                    if (index != MediaCodec.INFO_TRY_AGAIN_LATER && take(index)) return true
                }
            }
        } finally {
            codec.stop()
            codec.release()
        }
    }

    private const val WAIT_US = 2_000L
}

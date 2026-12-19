package com.slowcore.core.audio

import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * N4.10c: a música inteira com o efeito, num WAV de 16 bits em −1 dBTP, como o `renderAudioOffline` do app
 * antigo: mesmo tamanho (com a cauda do reverb), a chuva seguindo o volume da música inteira, sem o "mesmo
 * volume" nem a trava do volume geral, que são do tocador.
 *
 * O volume final só se sabe no fim, então o som passa por um arquivo temporário em float: [render] grava e
 * mede o pico, [writeWav] ajusta o volume e converte. Nada da música fica inteiro na memória.
 * Diferente do app antigo, o −1 é do pico verdadeiro (entre as amostras), não só o das amostras.
 */
object TrackExporter {
    /** O som em [file] (float estéreo); [peak] é o pico verdadeiro (1 = 0 dBFS). */
    class Rendered(val file: File, val frames: Long, val sampleRate: Int, val peak: Float) {
        val seconds: Double get() = frames.toDouble() / sampleRate
    }

    class NoSpaceException : IOException("sem espaço")

    /**
     * Decodifica, aplica o efeito e grava em [temp]. [musicLufs] é o volume da música (só a chuva usa).
     * [onProgress] vai de 0 a 1. Devolve null se foi cancelado; falha com exceção se o arquivo não abre.
     */
    fun render(
        context: Context,
        uri: Uri,
        settings: EngineSettings,
        temp: File,
        rain: RainTextures? = null,
        musicLufs: Double? = null,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Rendered? {
        val extractor = MediaExtractor()
        var pass: Pass? = null
        try {
            extractor.setDataSource(context, uri, null)
            val format = TrackAnalyzer.audioFormat(extractor)
            val done = AudioDecoder.decode(extractor, { samples, count, channels, rate ->
                val p = pass ?: run {
                    val expected = TrackAnalyzer.expectedFrames(format, rate)
                    Pass(settings, channels, rate, expected, temp, rain, musicLufs).also { pass = it }
                }
                if (channels != p.channels || rate != p.rate) throw IOException("o formato mudou no meio da música")
                p.add(samples, count)
                if (p.expectedFrames > 0) onProgress((p.inputFrames.toFloat() / p.expectedFrames).coerceAtMost(1f))
            }, isCancelled)
            if (!done) return null
            val p = pass ?: throw IOException("a música não tem som")
            return p.finish()
        } finally {
            pass?.release()
            extractor.release()
        }
    }

    /** O som de [rendered] em WAV de 16 bits, com o pico verdadeiro em −1 dBTP. False se foi cancelado. */
    fun writeWav(
        rendered: Rendered,
        out: OutputStream,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Boolean {
        val gain = WavFormat.gainFor(rendered.peak)
        out.write(WavFormat.header(rendered.frames, rendered.sampleRate))
        val input = ByteBuffer.allocate(COPY_FRAMES * FLOAT_FRAME_BYTES).order(ByteOrder.nativeOrder())
        val floats = FloatArray(COPY_FRAMES * 2)
        val bytes = ByteArray(COPY_FRAMES * WavFormat.FRAME_BYTES)
        val shorts = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        RandomAccessFile(rendered.file, "r").use { file ->
            var left = rendered.frames
            while (left > 0) {
                if (isCancelled()) return false
                val frames = minOf(left, COPY_FRAMES.toLong()).toInt()
                input.clear().limit(frames * FLOAT_FRAME_BYTES)
                while (input.hasRemaining()) if (file.channel.read(input) < 0) throw IOException("arquivo temporário incompleto")
                input.flip()
                input.asFloatBuffer().get(floats, 0, frames * 2)
                shorts.clear()
                for (i in 0 until frames * 2) shorts.putShort(WavFormat.toPcm16(floats[i] * gain))
                out.write(bytes, 0, frames * WavFormat.FRAME_BYTES)
                left -= frames
                onProgress(1f - left.toFloat() / rendered.frames)
            }
        }
        return true
    }

    /** Uma passada pelo motor, com o som indo direto para o arquivo. */
    private class Pass(
        private val settings: EngineSettings,
        val channels: Int,
        val rate: Int,
        val expectedFrames: Long,
        private val temp: File,
        rain: RainTextures?,
        musicLufs: Double?,
    ) {
        var inputFrames = 0L
            private set
        private var written = 0L
        private val file: RandomAccessFile
        private var engine = 0L
        private var meter = 0L
        private val input = ByteBuffer.allocateDirect(BLOCK_FRAMES * channels * 2).order(ByteOrder.nativeOrder())
        private val output: ByteBuffer
        private val outputFrames: Int
        /** O atraso da trava extra, que o app antigo não tem: some do começo. */
        private var skip = if (settings.effectsOn) NativeEngine.peakGuardDelayFrames() else 0

        init {
            if (channels !in 1..2) throw IOException("música com $channels canais")
            // o arquivo temporário e o WAV, os dois ao mesmo tempo no fim
            val needed = WavFormat.totalFrames(expectedFrames, rate, settings) * (FLOAT_FRAME_BYTES + WavFormat.FRAME_BYTES)
            if ((temp.absoluteFile.parentFile?.usableSpace ?: Long.MAX_VALUE) < needed + SPARE_BYTES) throw NoSpaceException()
            file = RandomAccessFile(temp, "rw").apply { setLength(0) }
            engine = NativeEngine.create(rate.toFloat(), channels, BLOCK_FRAMES)
            meter = NativeEngine.truePeakCreate()
            NativeEngine.setSpeed(engine, settings.speed, settings.detuneCents)
            with(settings) {
                NativeEngine.setEffects(
                    engine, effectsOn, highPassHz, lowPassHz, bassBoostDb, midGainDb, trebleGainDb, saturation,
                    reverbRoomCode, reverbWet, pan8d, pan8dRateHz, wowFlutter, tapeHiss, rainLevel, stormLevel,
                )
            }
            for (kind in RainTextures.Kind.entries) {
                val level = if (kind == RainTextures.Kind.RAIN) settings.rainLevel else settings.stormLevel
                if (!settings.effectsOn || level <= 0.0) continue
                val texture = rain?.awaitTexture(kind, rate) ?: 0L
                if (texture != 0L) NativeEngine.setRainTexture(engine, kind.code, texture)
            }
            NativeEngine.reset(engine)
            if (musicLufs != null) NativeEngine.setFixedMusicLoudness(engine, musicLufs)
            outputFrames = maxOf(BLOCK_FRAMES, NativeEngine.maxOutputBytes(engine, input.capacity()) / 4)
            output = ByteBuffer.allocateDirect(outputFrames * FLOAT_FRAME_BYTES).order(ByteOrder.nativeOrder())
        }

        fun add(samples: ShortArray, count: Int) {
            var at = 0
            while (at < count) {
                val n = minOf(count - at, BLOCK_FRAMES * channels)
                input.clear()
                input.asShortBuffer().put(samples, at, n)
                write(NativeEngine.processFloat(engine, input, n * 2, output, outputFrames), Long.MAX_VALUE)
                at += n
            }
            inputFrames += count / channels
        }

        fun finish(): Rendered {
            while (true) {
                val n = NativeEngine.finishFloat(engine, output, outputFrames)
                if (n == 0) break
                write(n, Long.MAX_VALUE)
            }
            val total = WavFormat.totalFrames(inputFrames, rate, settings)
            while (written < total) {
                val n = minOf(outputFrames.toLong(), total - written + skip).toInt()
                NativeEngine.tailFloat(engine, output, n)
                write(n, total)
            }
            file.setLength(total * FLOAT_FRAME_BYTES)
            val peak = NativeEngine.truePeakFinish(meter)
            meter = 0L
            return Rendered(temp, total, rate, peak)
        }

        private fun write(frames: Int, limit: Long) {
            val from = minOf(skip, frames)
            skip -= from
            val n = minOf((frames - from).toLong(), limit - written).toInt()
            if (n <= 0) return
            NativeEngine.truePeakAdd(meter, output, from, n)
            output.limit((from + n) * FLOAT_FRAME_BYTES).position(from * FLOAT_FRAME_BYTES)
            while (output.hasRemaining()) file.channel.write(output)
            output.clear()
            written += n
        }

        fun release() {
            file.close()
            if (meter != 0L) NativeEngine.truePeakFinish(meter)
            if (engine != 0L) NativeEngine.release(engine)
            meter = 0L
            engine = 0L
        }
    }

    private const val BLOCK_FRAMES = 8192
    private const val COPY_FRAMES = 16384
    private const val FLOAT_FRAME_BYTES = 8
    private const val SPARE_BYTES = 32L shl 20
}

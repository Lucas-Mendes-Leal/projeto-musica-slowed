package com.slowcore.bench

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Processador do Media3 da bancada: VELOCIDADE PRIMEIRO (interpolação linear, como o Web Audio)
 * e depois a cadeia de efeitos, tudo em C++ numa chamada JNI por bloco.
 * Guarda o mapa "quadros de saída -> quadros de entrada" para o Media3 calcular a posição certa.
 */
@UnstableApi
class BenchProcessor : BaseAudioProcessor() {
    private var handle = 0L
    private var sampleRate = 44100
    @Volatile private var pendingRate = BenchConfig.rate
    private var rate = BenchConfig.rate
    private var direct: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var outDirect: ByteBuffer = ByteBuffer.allocateDirect(0)
    // segmentos (saídaInicial, entradaInicial, velocidade) desde o último flush
    private val segOut = ArrayList<Long>(); private val segIn = ArrayList<Double>(); private val segRate = ArrayList<Float>()
    private var outFrames = 0L
    @Volatile var processedBlocks = 0L; private set
    @Volatile var processNanos = 0L; private set
    @Volatile var maxBlockNanos = 0L; private set

    fun setRate(r: Float) { pendingRate = r }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        android.util.Log.i("SlowBench", "flush {\"rate\":$rate}")
        if (handle != 0L) NativeChain.releaseStream(handle)
        handle = NativeChain.createStream(sampleRate.toFloat(), rate, BenchConfig.irSeconds, BenchConfig.partition, BenchConfig.reverb, BenchConfig.textures)
        resetMap()
    }

    private fun resetMap() {
        segOut.clear(); segIn.clear(); segRate.clear(); outFrames = 0
        segOut.add(0); segIn.add(0.0); segRate.add(rate)
    }

    override fun onReset() {
        if (handle != 0L) NativeChain.releaseStream(handle)
        handle = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        if (handle == 0L) onFlush(AudioProcessor.StreamMetadata.DEFAULT)
        val r = pendingRate
        if (r != rate) {
            segIn.add(inputFramesAt(outFrames)); segOut.add(outFrames); segRate.add(r)
            rate = r; NativeChain.setStreamRate(handle, r)
        }
        if (direct.capacity() < bytes) direct = ByteBuffer.allocateDirect(bytes * 2).order(ByteOrder.nativeOrder())
        direct.clear(); direct.put(inputBuffer); direct.flip()
        val outCap = ((bytes / 4) / 0.5f + 16).toInt() * 4
        if (outDirect.capacity() < outCap) outDirect = ByteBuffer.allocateDirect(outCap * 2).order(ByteOrder.nativeOrder())
        val t0 = System.nanoTime()
        val written = NativeChain.processStream(handle, direct, 0, bytes, outDirect, outDirect.capacity(), BenchConfig.ftz)
        val dt = System.nanoTime() - t0
        processNanos += dt; processedBlocks++; if (dt > maxBlockNanos) maxBlockNanos = dt
        val out = replaceOutputBuffer(written)
        outDirect.position(0); outDirect.limit(written)
        out.put(outDirect); out.flip()
        outFrames += written / 4
    }

    private fun inputFramesAt(o: Long): Double {
        var i = segOut.size - 1
        while (i > 0 && segOut[i] > o) i--
        return segIn[i] + (o - segOut[i]) * segRate[i]
    }

    /** Duração de mídia (us) correspondente a playoutUs de saída desde o último ponto de controle. */
    fun mediaDurationUs(playoutUs: Long): Long {
        val o = playoutUs * sampleRate / 1_000_000L
        return (inputFramesAt(o) * 1_000_000.0 / sampleRate).toLong()
    }
}

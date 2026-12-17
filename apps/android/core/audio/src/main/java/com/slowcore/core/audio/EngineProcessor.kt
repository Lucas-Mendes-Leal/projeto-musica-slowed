package com.slowcore.core.audio

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * O único processador da cadeia do Media3 (ADR 014): entrega cada bloco ao motor C++ numa chamada
 * só. Aceita PCM 16 bits mono ou estéreo e devolve sempre estéreo 16 bits na mesma taxa.
 * Outros formatos passam direto (processador inativo), sem efeito.
 */
@UnstableApi
class EngineProcessor : BaseAudioProcessor() {
    private var handle = 0L
    private var configured: AudioProcessor.AudioFormat? = null
    private var input: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var output: ByteBuffer = ByteBuffer.allocateDirect(0)

    /** Blocos processados desde que o fluxo abriu (para diagnóstico e testes). */
    @Volatile var processedBlocks: Long = 0L
        private set

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!EngineFormats.isSupported(inputAudioFormat.encoding, inputAudioFormat.channelCount)) {
            return AudioProcessor.AudioFormat.NOT_SET // não suportado: o Media3 passa o áudio direto
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val format = inputAudioFormat
        if (format == configured && handle != 0L) {
            NativeEngine.reset(handle) // pulou para outro ponto: zera caudas
            return
        }
        releaseEngine()
        handle = NativeEngine.create(format.sampleRate.toFloat(), format.channelCount, MAX_BLOCK_FRAMES)
        configured = format
        processedBlocks = 0
        Log.i(TAG, "motor ligado: ${format.sampleRate} Hz, ${format.channelCount} canal(is) → estéreo 16 bits")
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val channels = inputAudioFormat.channelCount
        val outBytes = bytes / channels * 2
        if (input.capacity() < bytes) input = ByteBuffer.allocateDirect(bytes * 2).order(ByteOrder.nativeOrder())
        if (output.capacity() < outBytes) output = ByteBuffer.allocateDirect(outBytes * 2).order(ByteOrder.nativeOrder())
        input.clear()
        input.put(inputBuffer)
        input.flip()
        val written = NativeEngine.process(handle, input, bytes, output, output.capacity())
        val out = replaceOutputBuffer(written)
        output.position(0)
        output.limit(written)
        out.put(output)
        out.flip()
        processedBlocks++
    }

    override fun onReset() {
        releaseEngine()
        configured = null
    }

    private fun releaseEngine() {
        if (handle != 0L) NativeEngine.release(handle)
        handle = 0L
    }

    private companion object {
        const val MAX_BLOCK_FRAMES = 8192
        const val TAG = "SlowCoreEngine"
    }
}

/** Regras de formato do motor, testáveis sem o Android. */
object EngineFormats {
    fun isSupported(encoding: Int, channelCount: Int): Boolean =
        encoding == C.ENCODING_PCM_16BIT && channelCount in 1..2
}

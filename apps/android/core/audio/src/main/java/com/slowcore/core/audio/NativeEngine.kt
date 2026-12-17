package com.slowcore.core.audio

import java.nio.ByteBuffer

/** Ponte JNI com o núcleo C++ (`src/main/cpp`). Um objeto `Engine` por fluxo de áudio. */
internal object NativeEngine {
    init {
        System.loadLibrary("slowcore_engine")
    }

    external fun create(sampleRate: Float, inputChannels: Int, maxBlockFrames: Int): Long

    /** Processa `inputBytes` de PCM 16 bits (buffers diretos); devolve os bytes escritos (estéreo). */
    external fun process(handle: Long, input: ByteBuffer, inputBytes: Int, output: ByteBuffer, outputCapacityBytes: Int): Int

    external fun reset(handle: Long)

    external fun release(handle: Long)
}

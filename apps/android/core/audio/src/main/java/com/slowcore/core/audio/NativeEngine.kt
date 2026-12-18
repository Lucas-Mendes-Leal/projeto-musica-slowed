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

    /** Fim do fluxo: as últimas amostras, que esperavam a próxima entrada. Devolve os bytes escritos. */
    external fun finish(handle: Long, output: ByteBuffer, outputCapacityBytes: Int): Int

    /** Bytes de saída que cabem com segurança para `inputBytes` de entrada, no ritmo atual. */
    external fun maxOutputBytes(handle: Long, inputBytes: Int): Int

    /** Velocidade (1 = normal) e tom em cents, aplicados a partir do próximo quadro. */
    external fun setSpeed(handle: Long, speed: Float, detuneCents: Float)

    /**
     * Efeitos ligados/desligados, os 5 filtros, a saturação e o reverb (sala em `EngineSettings.reverbRoomCode`
     * e quantidade de 0 a 1) o 8D (liga/desliga e ritmo em Hz) e a fita (wow/flutter e chiado, de 0 a 1); deslizam até o valor novo (sem estalo). A primeira vez que uma sala é usada,
     * o motor prepara a convolução dela (alguns milissegundos).
     */
    external fun setEffects(
        handle: Long,
        active: Boolean,
        highPassHz: Float,
        lowPassHz: Float,
        bassBoostDb: Float,
        midGainDb: Float,
        trebleGainDb: Float,
        saturation: Double,
        reverbRoom: Int,
        reverbWet: Double,
        pan8d: Boolean,
        pan8dRateHz: Double,
        wowFlutter: Double,
        tapeHiss: Double,
    )

    /** Posição de leitura na entrada, em quadros desde o último reset. */
    external fun readPosition(handle: Long): Double

    external fun reset(handle: Long)

    external fun release(handle: Long)
}

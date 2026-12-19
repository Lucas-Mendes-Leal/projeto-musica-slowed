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

    /** N4.7b: ganho da entrada ("mesmo volume"); `immediate` troca na hora, senão desliza com a constante `glideSeconds`. */
    external fun setInputGain(handle: Long, gain: Float, immediate: Boolean, glideSeconds: Double)

    /**
     * Efeitos ligados/desligados, os 5 filtros, a saturação, o reverb (sala em `EngineSettings.reverbRoomCode`
     * e quantidade de 0 a 1), o 8D (liga/desliga e ritmo em Hz), a fita (wow/flutter e chiado, de 0 a 1) e a
     * chuva e a tempestade (níveis de 0 a 1); deslizam até o valor novo (sem estalo). A primeira vez que uma
     * sala é usada, o motor prepara a convolução dela (alguns milissegundos).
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
        rainLevel: Double,
        stormLevel: Double,
    )

    /** Posição de leitura na entrada, em quadros desde o último reset. */
    external fun readPosition(handle: Long): Double

    external fun reset(handle: Long)

    external fun release(handle: Long)

    /**
     * Prepara um loop de chuva (PCM 16 bits decodificado, 1 ou 2 canais) na taxa do motor. Demora (converte a
     * taxa): chamar fora da linha do áudio. Devolve um ponteiro para [setRainTexture] e [releaseRainTexture].
     */
    external fun createRainTexture(pcm: ShortArray, channels: Int, inRate: Int, outRate: Int, lufs: Double): Long

    /** Quadros do loop já convertido (testes). */
    external fun rainTextureFrames(texture: Long): Int

    /** Solta o loop (o motor que ainda o usa fica com a própria cópia do ponteiro até trocar). */
    external fun releaseRainTexture(texture: Long)

    /** Liga o loop a uma camada (0 = chuva, 1 = tempestade; 0L = nenhum). Barato: pode ser na linha do áudio. */
    external fun setRainTexture(handle: Long, kind: Int, texture: Long)

    /** Volume da música medido para a chuva (LUFS aproximado), NaN antes da primeira medida. */
    external fun musicLoudness(handle: Long): Double

    /** Ganho atual de uma camada de chuva (0 = chuva, 1 = tempestade). */
    external fun rainGain(handle: Long, kind: Int): Double

    // ---------- N4.10c: exportar ----------

    /** A chuva segue um volume fixo da música (o da música inteira), em vez do medidor ao vivo. */
    external fun setFixedMusicLoudness(handle: Long, lufs: Double)

    /** Depois do fim da música: `frames` quadros do que os efeitos ainda soam (float, buffer direto). */
    external fun tailFloat(handle: Long, output: ByteBuffer, frames: Int)

    /** O atraso da trava extra de pico, que só existe com os efeitos ligados. */
    external fun peakGuardDelayFrames(): Int

    /** Medidor de pico verdadeiro (estéreo em float); [truePeakFinish] devolve o pico e solta o medidor. */
    external fun truePeakCreate(): Long

    external fun truePeakAdd(meter: Long, stereo: ByteBuffer, offsetFrames: Int, frames: Int)

    external fun truePeakFinish(meter: Long): Float

    // ---------- N4.7c2: passagem suave ----------

    /** Como [process], com a saída em float estéreo antes da trava (buffer direto); devolve os quadros escritos. */
    external fun processFloat(handle: Long, input: ByteBuffer, inputBytes: Int, output: ByteBuffer, outputCapacityFrames: Int): Int

    /** Como [finish], com a saída em float antes da trava; devolve os quadros escritos. */
    external fun finishFloat(handle: Long, output: ByteBuffer, outputCapacityFrames: Int): Int

    /** A mistura: `incoming` é o motor da faixa que entra, lendo o começo dela (`head`, 16 bits, buffer direto). */
    external fun crossfadeCreate(incoming: Long, head: ByteBuffer, headFrames: Int, rampFrames: Double): Long

    /** Puxa `frames` quadros (float) da faixa que entra; o que faltar sai em zero. Devolve os quadros com som. */
    external fun crossfadePullHead(xf: Long, output: ByteBuffer, frames: Int): Int

    /** Entrega ao motor que entra os próximos `frames` quadros do começo inteiros; devolve os quadros de saída. */
    external fun crossfadeFeedHead(xf: Long, frames: Int, output: ByteBuffer, outputCapacityFrames: Int): Int

    /** Soma (A × rampa que desce + B × rampa que sobe), a trava e 16 bits; `outgoing` nulo = A já acabou. */
    external fun crossfadeMix(xf: Long, outgoing: ByteBuffer?, incoming: ByteBuffer, frames: Int, output: ByteBuffer)

    external fun crossfadeHeadConsumed(xf: Long): Long

    external fun crossfadeRampDone(xf: Long): Boolean

    external fun crossfadeRelease(xf: Long)
}

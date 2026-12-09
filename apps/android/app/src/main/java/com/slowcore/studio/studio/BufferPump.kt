package com.slowcore.studio.studio

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/**
 * Fila de áudio em memória (Etapa 5C.4.3) entre a cópia (chega a 1×) e a saída do SlowCore
 * (toca mais devagar no Slowed de verdade). Só memória: nada vai para arquivo.
 * Amostras intercaladas (L, R, L, R…); tamanhos em amostras, não em quadros.
 */
class PcmFifo(capacitySamples: Int) {
    private val data = ShortArray(capacitySamples)
    private val lock = ReentrantLock()
    private val notEmpty = lock.newCondition()
    private var readPos = 0
    private var size = 0

    val capacity: Int get() = data.size

    val buffered: Int get() = lock.withLock { size }

    /** Total jogado fora (excesso, aparas e limpezas): mantém a conta "amostra copiada → tocada". */
    @Volatile
    var droppedSamples = 0L
        private set

    /** Guarda o que couber; retorna quantas amostras entraram (o resto é descartado). */
    fun write(src: ShortArray, length: Int): Int = lock.withLock {
        val n = minOf(length, data.size - size)
        var writePos = (readPos + size) % data.size
        for (i in 0 until n) {
            data[writePos] = src[i]
            writePos = if (writePos + 1 == data.size) 0 else writePos + 1
        }
        size += n
        droppedSamples += length - n
        if (n > 0) notEmpty.signalAll()
        n
    }

    /** Lê até [maxLength] amostras, esperando até [timeoutMs] se estiver vazia. 0 = nada chegou. */
    fun read(dst: ShortArray, maxLength: Int, timeoutMs: Long): Int = lock.withLock {
        if (size == 0 && timeoutMs > 0) notEmpty.await(timeoutMs, TimeUnit.MILLISECONDS)
        val n = minOf(maxLength, size)
        for (i in 0 until n) {
            dst[i] = data[readPos]
            readPos = if (readPos + 1 == data.size) 0 else readPos + 1
        }
        size -= n
        n
    }

    /** Joga fora o mais antigo até sobrar [keepSamples] (volta a tocar "ao vivo"). */
    fun trimTo(keepSamples: Int) = lock.withLock {
        val drop = size - keepSamples.coerceAtLeast(0)
        if (drop <= 0) return@withLock
        readPos = (readPos + drop) % data.size
        size -= drop
        droppedSamples += drop
    }

    fun clear() = trimTo(0)
}

/**
 * "Bomba de buffer" do Slowed de verdade (pesquisa §Camada C): a cópia chega a 1× e sai a
 * 0,85×, então a fila cresce. Acima de [highMs] o SlowCore pausa o app; abaixo de [lowMs] dá
 * play de novo. Só retoma o que ele mesmo pausou.
 */
class BufferPump(private val highMs: Long = 6_000, private val lowMs: Long = 2_000) {
    enum class Action { NONE, PAUSE_SOURCE, PLAY_SOURCE }

    init {
        require(lowMs in 0 until highMs) { "limites inválidos: $lowMs/$highMs" }
    }

    @Volatile
    var pausedByUs = false
        private set

    fun decide(bufferedMs: Long): Action = when {
        !pausedByUs && bufferedMs >= highMs -> {
            pausedByUs = true
            Action.PAUSE_SOURCE
        }
        pausedByUs && bufferedMs <= lowMs -> {
            pausedByUs = false
            Action.PLAY_SOURCE
        }
        else -> Action.NONE
    }

    /** O usuário mexeu no app (play ou pause dele): a bomba esquece a pausa dela. */
    fun forget() {
        pausedByUs = false
    }
}

/**
 * Etapa 5C.4.4: começa a saída com um buffer pequeno (pouco atraso) e só cresce quando o
 * Android avisa que faltou som (*underrun*), como o "latency tuner" do Oboe. Nunca encolhe.
 */
class OutputBufferTuner(startFrames: Int, private val stepFrames: Int, private val maxFrames: Int) {
    var sizeFrames = startFrames.coerceIn(1, maxFrames)
        private set
    private var lastUnderruns: Int? = null

    /** Retorna o novo tamanho se precisar crescer; null se está bom. */
    fun onUnderruns(count: Int): Int? {
        val previous = lastUnderruns
        lastUnderruns = count
        if (previous == null || count <= previous || sizeFrames >= maxFrames) return null
        sizeFrames = (sizeFrames + stepFrames).coerceAtMost(maxFrames)
        return sizeFrames
    }
}

object VinylPlan {
    /** Faixa do Slowed de verdade: mais lento que isso vira outro efeito; mais rápido é impossível ao vivo. */
    const val MIN_SPEED = 0.5f
    const val MAX_SPEED = 0.99f

    fun clampSpeed(speed: Float): Float = speed.coerceIn(MIN_SPEED, MAX_SPEED)

    /** Taxa de reprodução que deixa o som mais lento e grave junto, como um disco. */
    fun playbackRateHz(sampleRate: Int, speed: Float?): Int =
        if (speed == null) sampleRate else (sampleRate * clampSpeed(speed)).roundToInt()

    /**
     * Atraso da cópia (5C.4.4): quanto tempo uma amostra leva do ponto onde o Android a copia
     * até sair pelo SlowCore. [recFramePos] foi copiado em [recNanos]; [playedFramePos] (já
     * convertido para a contagem da cópia) tocou em [trackNanos].
     */
    fun latencyMs(recFramePos: Long, recNanos: Long, playedFramePos: Long, trackNanos: Long, sampleRate: Int): Double =
        (trackNanos - recNanos + (recFramePos - playedFramePos) * 1e9 / sampleRate) / 1e6

    fun samplesToMs(samples: Int, sampleRate: Int, channels: Int): Long =
        samples.toLong() * 1000 / (sampleRate.toLong() * channels)

    /**
     * Troca de faixa: se o app chegou ao fim sozinho, o resto da fila é o final da música e
     * continua tocando; se o usuário pulou, a fila é descartada para a música nova entrar já.
     */
    fun isNaturalEnd(positionMs: Long?, durationMs: Long?, marginMs: Long = 5_000): Boolean =
        positionMs != null && durationMs != null && durationMs > 0 && positionMs >= durationMs - marginMs
}

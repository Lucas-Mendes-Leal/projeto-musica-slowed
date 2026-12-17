package com.slowcore.core.audio

import kotlin.math.pow

/**
 * N4.2b: velocidade e tom juntos, como o `playbackRate` + `detune` do motor web. A taxa é a mesma
 * conta do C++ (`Varispeed::rateFor`), que é a do Chromium: velocidade × 2^(cents / 1200), com a
 * divisão em float.
 */
object EngineSpeed {
    const val MIN_RATE = 0.25
    const val MAX_RATE = 4.0

    fun rateFor(speed: Float, detuneCents: Float): Double {
        val rate = speed.toDouble() * 2.0.pow((detuneCents / 1200f).toDouble())
        return if (rate.isNaN() || rate < MIN_RATE) MIN_RATE else minOf(rate, MAX_RATE)
    }
}

/**
 * Mapa "quadros de saída → quadros de entrada" desde o último flush. O Media3 pergunta quanto da
 * música já tocou a partir do tempo que já saiu no alto-falante (`getMediaDuration`); com a
 * velocidade mudando no meio, cada trecho tem o seu ritmo. Puro Kotlin, testável na JVM.
 */
class SpeedMap {
    private var outStart = LongArray(8)
    private var inStart = DoubleArray(8)
    private var rates = DoubleArray(8)
    private var count = 0

    /** Recomeça do zero (flush): nada tocou ainda, no ritmo `rate`. */
    fun reset(rate: Double) {
        count = 0
        add(0, 0.0, rate)
    }

    /** A partir do quadro de saída `outFrames`, que lê a entrada em `inputPosition`, o ritmo é `rate`. */
    fun change(outFrames: Long, inputPosition: Double, rate: Double) {
        if (count > 0 && outStart[count - 1] == outFrames) count-- // troca antes de sair qualquer quadro
        add(outFrames, inputPosition, rate)
    }

    /** Quadros da música lidos até o quadro de saída `outFrames`. */
    fun inputFramesAt(outFrames: Long): Double {
        if (count == 0) return outFrames.toDouble()
        var i = count - 1
        while (i > 0 && outStart[i] > outFrames) i--
        return inStart[i] + (outFrames - outStart[i]) * rates[i]
    }

    val segments: Int get() = count

    private fun add(out: Long, input: Double, rate: Double) {
        if (count == outStart.size) {
            outStart = outStart.copyOf(count * 2)
            inStart = inStart.copyOf(count * 2)
            rates = rates.copyOf(count * 2)
        }
        outStart[count] = out
        inStart[count] = input
        rates[count] = rate
        count++
    }
}

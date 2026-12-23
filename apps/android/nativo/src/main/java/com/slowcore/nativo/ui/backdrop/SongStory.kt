package com.slowcore.nativo.ui.backdrop

import com.slowcore.core.audio.TrackWaveform
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.random.Random

/**
 * N7.4: o relevo de uma música, para os visuais com história: a força em cada momento ([force]), de 0 a 1, e um sorteio
 * que é sempre o mesmo para ela. Muitas músicas têm volume quase igual do começo ao fim: o volume dá os vales grandes, a
 * posição de cada ponto na lista dá o relevo pequeno, e colinas próprias da música preenchem as partes planas.
 */
internal class SongStory(private val wave: FloatArray, val seconds: Float) {
    val seed: Int = wave.foldIndexed(7) { i, sum, v -> sum * 31 + (v * 100).toInt() * (i + 7) }
    private val notes = Random(seed).let { r -> FloatArray(512) { r.nextFloat() } }
    private val big = stretch(gauss(wave, 2f))
    val walk: FloatArray
    private val work: FloatArray

    init {
        val sorted = wave.sortedArray()
        val fine = stretch(gauss(FloatArray(wave.size) { i -> sorted.indexOfFirst { it >= wave[i] }.toFloat() / wave.size }, 2.6f))
        walk = stretch(gauss(FloatArray(wave.size) { big[it] * 0.42f + fine[it] * 0.26f + noise(it / 6.5f + 200) * 0.44f }, 1.5f))
        var sum = 0f
        work = FloatArray(walk.size) { i -> sum.also { sum += 0.3f + walk[i] * 1.4f } }
    }

    /** Um sobe e desce suave e sem fim, de 0 a 1. */
    fun noise(x: Float): Float {
        val i = floor(x).toInt()
        val f = x - i
        return lerp(notes[i and 511], notes[(i + 1) and 511], f * f * (3 - 2 * f))
    }

    fun force(u: Float): Float = at(walk, u)

    /** Só os vales e morros grandes, para as montanhas do fundo. */
    fun slow(u: Float): Float = at(big, u)

    /** O quanto do trabalho está feito em [u]: parte calma rende pouco, parte forte rende muito. */
    fun done(u: Float): Float = if (u >= 1) 1f else at(work, u) / work.last()

    /** O ponto mais alto da música, de 0 a 1. */
    val peak: Float = walk.indices.maxBy { walk[it] } / (walk.size - 1f)

    companion object {
        /** [wave] como `TrackWaveform.encode`; ainda sem medida, um relevo inventado, sempre o mesmo para [uri]. */
        fun of(wave: String?, uri: String?, durationMs: Long): SongStory {
            val bars = TrackWaveform.decode(wave)?.let { b -> FloatArray(b.size) { b[it] / 1000f } }
                ?: Random(uri.hashCode()).let { r -> FloatArray(TrackWaveform.BARS) { 0.6f + 0.4f * r.nextFloat() } }
            return SongStory(bars, (durationMs / 1000f).coerceAtLeast(20f))
        }

        private fun at(values: FloatArray, u: Float): Float {
            val x = u.coerceIn(0f, 1f) * (values.size - 1)
            val i = minOf(values.size - 2, x.toInt())
            return lerp(values[i], values[i + 1], smooth(0f, 1f, x - i))
        }

        private fun gauss(values: FloatArray, width: Float): FloatArray {
            val reach = ceil(width * 3).toInt()
            return FloatArray(values.size) { i ->
                var sum = 0f
                var weights = 0f
                for (k in -reach..reach) {
                    val weight = exp(-k * k / (2 * width * width))
                    sum += values[(i + k).coerceIn(0, values.size - 1)] * weight
                    weights += weight
                }
                sum / weights
            }
        }

        private fun stretch(values: FloatArray): FloatArray {
            val sorted = values.sortedArray()
            val low = sorted[(sorted.size * 0.04f).toInt()]
            val high = sorted[(sorted.size * 0.97f).toInt()]
            return FloatArray(values.size) { ((values[it] - low) / max(0.001f, high - low)).coerceIn(0f, 1f) }
        }
    }
}

internal fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

internal fun smooth(from: Float, to: Float, v: Float): Float {
    val t = ((v - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/** De 0 a 1 passando um pouco do ponto e voltando. */
internal fun overshoot(v: Float): Float {
    val t = v.coerceIn(0f, 1f) - 1
    return 1 + 2.4f * t * t * t + 1.4f * t * t
}

/** O resto da divisão, sempre positivo. */
internal fun wrap(a: Float, n: Float): Float = ((a % n) + n) % n

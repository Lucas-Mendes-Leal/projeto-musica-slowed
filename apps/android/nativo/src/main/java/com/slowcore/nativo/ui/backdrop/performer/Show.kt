package com.slowcore.nativo.ui.backdrop.performer

import com.slowcore.core.audio.SongMap
import kotlin.math.pow

/** N7.5: a apresentação pronta de uma música: o que foi ouvido, a coreografia e o movimento gravado. Não muda depois. */
internal class Show(val uri: String, map: SongMap, words: DoubleArray, wanted: PerformerStyle?, finish: Double = map.seconds) {
    val dance = Choreographer(map, words, wanted, finish)
    private val motion = Motion(dance)
    val style: PerformerStyle get() = dance.style
    val seconds: Double get() = dance.seconds
    private val force = map.force.doubles()
    private val low = map.low.doubles()
    private val tone = map.tone.doubles()

    fun pose(t: Double, out: DoubleArray) = motion.at(t, out)

    /** O molejo na força do momento ([share] de 1 é o normal). */
    fun groove(t: Double, v: DoubleArray, amount: Double) = motion.groove(t, v, amount)

    fun groove(t: Double): Double = 0.12 + 1.35 * energy(t).pow(1.4)

    /** De 0 a 1,2, seguindo os altos e baixos. */
    fun energy(t: Double): Double = dance.feel.energy(t)

    /** De 0 (contida) a 2 (com tudo), devagar. */
    fun level(t: Double): Float = (2 * (dance.feel.slow(t) * 1.04).limit()).toFloat()

    fun force(t: Double): Float = (force.at(t) / 99).toFloat()

    fun low(t: Double): Float = (low.at(t) / 99).toFloat()

    fun tone(t: Double): Float = (tone.at(t) / 99).toFloat()

    /** Qual é a batida em [t]. */
    fun beat(t: Double): Int = (dance.grid.lower(t) - 1).coerceIn(0, dance.grid.size - 2)

    /** O quanto da batida já passou, de 0 a 1. */
    fun beatShare(t: Double): Float {
        val i = beat(t)
        return ((t - dance.grid[i]) / (dance.grid[i + 1] - dance.grid[i])).limit().toFloat()
    }

    /** O tamanho da batida de [t], em segundos. */
    fun beatLong(t: Double): Double = beat(t).let { dance.grid[it + 1] - dance.grid[it] }
}

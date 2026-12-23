package com.slowcore.nativo.ui.backdrop.world

import com.slowcore.core.audio.SongMap
import com.slowcore.nativo.ui.backdrop.SongStory
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.smooth
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** N7.6: o que o Mundo da Música guarda de uma música já ouvida: a força, as batidas, as pancadas e os ápices. */
internal class SongPulse(map: SongMap) {
    private val beats = map.beats
    val perSecond = (map.bpm / 60).toFloat()
    private val slow = level(map.force, 9)
    private val quick = level(map.force, 2)

    /** As pancadas fortes: graves e estalos, ou tudo, quando a música tem poucas. */
    private val hits = map.hits.filter { it.kind != 2 && it.strength > 0.22 }.let { if (it.size < 40) map.hits.filter { h -> h.strength > 0.2 } else it }
    private val drops = map.drops

    fun force(t: Double): Float = at(slow, t)

    fun now(t: Double): Float = at(quick, t)

    /** Em que batida a música está, com a parte já andada. */
    fun beat(t: Double): Float {
        if (beats.size < 2) return (t * perSecond).toFloat()
        val i = last(beats.size, t) { beats[it] }
        return when {
            i < 0 -> ((t - beats[0]) * perSecond).toFloat()
            i >= beats.size - 1 -> beats.size - 1 + ((t - beats.last()) * perSecond).toFloat()
            else -> i + ((t - beats[i]) / (beats[i + 1] - beats[i])).toFloat()
        }
    }

    /** A última pancada até [t]; -1 = nenhuma ainda. */
    fun hit(t: Double): Int = last(hits.size, t) { hits[it].at }

    fun hitAge(i: Int, t: Double): Float = if (i < 0) FAR else (t - hits[i].at).toFloat()

    fun hitStrength(i: Int): Float = if (i < 0) 0f else hits[i].strength.toFloat()

    fun drop(t: Double): Int = last(drops.size, t) { drops[it].at }

    fun dropAge(i: Int, t: Double): Float = if (i < 0 || i >= drops.size) FAR else (t - drops[i].at).toFloat()

    fun dropStrength(i: Int): Float = if (i < 0) 0f else drops[i].strength.toFloat()

    companion object {
        const val FAR = 99f

        private inline fun last(size: Int, t: Double, at: (Int) -> Double): Int {
            var from = 0
            var to = size
            while (from < to) {
                val m = (from + to) / 2
                if (at(m) <= t) from = m + 1 else to = m
            }
            return from - 1
        }

        /** Uma curva de dez pontos por segundo, alisada e de 0 a 1. */
        private fun level(values: IntArray, reach: Int): FloatArray {
            if (values.isEmpty()) return FloatArray(2)
            var out = FloatArray(values.size) { values[it].toFloat() }
            repeat(2) {
                val from = out
                var sum = 0f
                var n = 0
                out = FloatArray(from.size)
                for (i in -reach until from.size) {
                    if (i + reach in from.indices) { sum += from[i + reach]; n++ }
                    if (i - reach - 1 >= 0) { sum -= from[i - reach - 1]; n-- }
                    if (i >= 0) out[i] = sum / max(1, n)
                }
            }
            val high = out.sortedArray()[(out.size * 0.97f).toInt()].let { if (it <= 0) 1f else it }
            return FloatArray(out.size) { (out[it] / high).coerceIn(0f, 1f) }
        }

        private fun at(values: FloatArray, t: Double): Float {
            val x = (t * 10).coerceIn(0.0, max(0.0, values.size - 1.01)).toFloat()
            val i = x.toInt()
            return lerp(values[i], values[min(values.size - 1, i + 1)], x - i)
        }
    }
}

/** O que a música está fazendo neste instante. */
internal class Moment {
    /** A força, de 0 a 1: devagar e na hora. */
    var force = 0f
        private set
    var quick = 0f
        private set

    /** Em que batida está, e o brilho que cada uma acende e apaga. */
    var beat = 0f
        private set
    val count: Int get() = floor(beat).toInt()
    var pulse = 0f
        private set

    /** A última pancada forte: qual, há quantos segundos de música e o tranco que ainda resta. */
    var hit = -1
        private set
    var hitAge = SongPulse.FAR
        private set
    var kick = 0f
        private set

    /** O último ápice: qual, há quanto tempo e o quanto dele ainda está no ar; [hold] = o mundo prende o ar antes do próximo. */
    var drop = -1
        private set
    var since = SongPulse.FAR
        private set
    var burst = 0f
        private set
    var hold = 0f
        private set
    var pulseOf: SongPulse? = null
        private set
    private var time = 0.0

    /** Sem [pulse], a música ainda está sendo ouvida: o mundo anda num passo calmo, pelo relevo que já se conhece. */
    fun listen(pulse: SongPulse?, story: SongStory, t: Double) {
        time = t
        pulseOf = pulse
        if (pulse == null) {
            force = story.force((t / story.seconds).toFloat())
            quick = force
            beat = (t * CALM_STEPS).toFloat()
            this.pulse = 0.12f
            hit = -1
            hitAge = SongPulse.FAR
            kick = 0f
            drop = -1
            since = SongPulse.FAR
            burst = 0f
            hold = 0f
            return
        }
        force = pulse.force(t)
        quick = pulse.now(t)
        beat = pulse.beat(t)
        val alive = 0.35f + 0.65f * force
        this.pulse = exp(-(beat - floor(beat)) * 4.5f) * alive
        hit = pulse.hit(t)
        hitAge = pulse.hitAge(hit, t)
        kick = if (hit < 0) 0f else (pulse.hitStrength(hit) * 1.15f).coerceAtMost(1f) * exp(-hitAge * 6.5f) * alive
        drop = pulse.drop(t)
        since = pulse.dropAge(drop, t)
        burst = if (drop < 0) 0f else lerp(0.6f, 1f, pulse.dropStrength(drop)) * exp(-since * 0.55f)
        val next = pulse.dropAge(drop + 1, t)
        hold = if (next == SongPulse.FAR) 0f else smooth(-1.7f, -0.15f, next)
    }

    val perSecond: Float get() = pulseOf?.perSecond ?: CALM_STEPS

    /** Uma pancada de antes: 0 é a última. */
    fun ageOf(back: Int): Float = pulseOf?.takeIf { hit - back >= 0 }?.hitAge(hit - back, time) ?: SongPulse.FAR

    fun strengthOf(back: Int): Float = pulseOf?.takeIf { hit - back >= 0 }?.hitStrength(hit - back) ?: 0f

    private companion object {
        const val CALM_STEPS = 1.6f
    }
}

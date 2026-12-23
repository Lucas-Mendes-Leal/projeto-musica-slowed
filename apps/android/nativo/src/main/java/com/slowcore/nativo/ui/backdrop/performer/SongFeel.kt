package com.slowcore.nativo.ui.backdrop.performer

import com.slowcore.core.audio.SongMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * N7.5: o que a música faz sentir, de 0 a 1,2, dez vezes por segundo e sempre em relação a ela mesma: volume, grave,
 * brilho e quantidade de batidas. É o que faz o Intérprete crescer e encolher com ela.
 */
internal class SongFeel(map: SongMap) {
    private val near: DoubleArray

    /** A energia do momento, comparada com o que veio logo antes. */
    private val energy: DoubleArray

    /** A mesma, devagar: decide quem está na cena. */
    private val slow: DoubleArray

    init {
        val n = map.force.size
        val count = DoubleArray(n)
        for (h in map.hits) (h.at * 10).toInt().let { if (it < n) count[it] += h.strength }
        fun DoubleArray.spread(): DoubleArray {
            val s = sortedArray()
            val low = s[(n * 0.06).toInt()]
            val high = s[(n * 0.96).toInt()]
            val room = (high - low).let { if (it == 0.0) 1.0 else it }
            return DoubleArray(n) { ((this[it] - low) / room).limit(to = 1.1) }
        }
        val force = map.force.doubles().soft(1.2).spread()
        val low = map.low.doubles().soft(2.0).spread()
        val tone = map.tone.doubles().soft(3.0).spread()
        val busy = count.soft(4.0).spread()
        val raw = DoubleArray(n) { 0.5 * force[it] + 0.18 * low[it] + 0.14 * tone[it] * force[it] + 0.18 * busy[it] }
        val line = raw.spread()
        val rank = DoubleArray(n)
        raw.indices.sortedBy { raw[it] }.forEachIndexed { k, i -> rank[i] = k / n.toDouble() }
        near = DoubleArray(n) { 0.6 * line[it] + 0.4 * rank[it] }
        val now = near.soft(2.4)
        val wide = near.soft(55.0)
        val base = near.soft(8.0)
        energy = DoubleArray(n) { (base[it] * 0.9 + 0.95 * (now[it] - wide[it]) + 0.04).limit(to = 1.2) * ease(0.0, 0.12, force[it]) }.soft(1.4)
        slow = energy.soft(11.0)
    }

    fun energy(t: Double): Double = energy.at(t)

    fun slow(t: Double): Double = slow.at(t)

    private fun average(from: Double, to: Double): Double {
        var sum = 0.0
        var n = 0
        var t = from
        while (t < to) {
            sum += near.at(t)
            n++
            t += 0.1
        }
        return sum / n
    }

    /** Onde a música sobe de uma vez ou explode, com a força de cada um (0,5 a 1). Poucos, para que cada um valha. */
    fun peaks(map: SongMap, grid: DoubleArray, first: Int, end: Double, hitNear: (Double, Double) -> SongMap.Hit?): List<Peak> {
        class Found(val at: Double, val score: Double)
        val found = ArrayList<Found>()
        for (i in grid.indices) {
            val t = grid[i]
            if (t < 4 || t > end - 4) continue
            val drop = map.drops.firstOrNull { abs(it.at - t) < 0.35 }
            val hit = hitNear(t, 0.07)
            val after = average(t, t + 2.2)
            val up = after - average(t - 2.4, t - 0.15)
            val score = up * 1.15 + 0.5 * after + (if (drop != null) 0.25 + drop.strength * 0.6 else 0.0) + (if (hit != null) hit.strength * 0.14 else 0.0) + (if ((i - first) % 4 == 0) 0.1 else 0.0)
            if (after > 0.5 && (up > 0.07 || drop != null)) found += Found(hit?.at ?: t, score)
        }
        val chosen = ArrayList<Found>()
        val most = max(3, floor(map.seconds / 27 + 0.5).toInt())
        // as explosões que o ouvido já marcou entram primeiro, no instante exato
        for (d in map.drops.sortedByDescending { it.strength }) {
            if (d.strength > 0.45 && d.at > 4 && d.at < end - 4 && chosen.all { abs(it.at - d.at) > 8.5 }) chosen += Found(hitNear(d.at, 0.08)?.at ?: d.at, 0.9 + d.strength * 0.5)
        }
        for (p in found.sortedByDescending { it.score }) if (chosen.size < most && p.score > 0.52 && chosen.all { abs(it.at - p.at) > 8.5 }) chosen += p
        val top = max(1.0, chosen.maxOfOrNull { it.score } ?: 1.0)
        return chosen.map { Peak(it.at, (0.5 + 0.5 * it.score / top).limit(0.55, 1.0) * if (it.score > 0.7) 1.0 else 0.88) }.sortedBy { it.at }
    }
}

/** Um ápice: encolhe antes, explode em [at] e comemora até [end]. */
internal class Peak(val at: Double, val strength: Double) {
    var end = at
}

internal fun IntArray.doubles() = DoubleArray(size) { this[it].toDouble() }

/** O valor no segundo [t] de uma curva com dez pontos por segundo. */
internal fun DoubleArray.at(t: Double): Double {
    val u = (t * 10).limit(0.0, size - 1.01)
    val i = floor(u).toInt()
    return this[i] + (this[i + 1] - this[i]) * (u - i)
}

private fun DoubleArray.soft(width: Double): DoubleArray {
    val r = ceil(width * 2.6).toInt()
    val w = DoubleArray(2 * r + 1) { exp(-(it - r).toDouble() * (it - r) / (2 * width * width)) }
    val sum = w.sum()
    return DoubleArray(size) { i ->
        var s = 0.0
        for (k in -r..r) s += this[max(0, min(size - 1, i + k))] * w[k + r]
        s / sum
    }
}

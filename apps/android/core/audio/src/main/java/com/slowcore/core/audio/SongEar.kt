package com.slowcore.core.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * N7.5: o que O Intérprete sabe de uma música, ouvida inteira uma vez: o pulso, cada batida e a força dela, onde as
 * partes trocam, onde a música explode e três curvas (dez pontos por segundo, de 0 a 99) de força, grave e brilho.
 */
class SongMap(
    val seconds: Double,
    val bpm: Double,
    val beats: DoubleArray,
    val hits: List<Hit>,
    val parts: List<Part>,
    /** Quando a música cresce de uma vez, e o quanto (0 a 1). */
    val drops: List<Drop>,
    val force: IntArray,
    val low: IntArray,
    val tone: IntArray,
) {
    /** [kind]: 0 = grave, 1 = estalo, 2 = os dois juntos. */
    class Hit(val at: Double, val kind: Int, val strength: Double)

    class Drop(val at: Double, val strength: Double)

    /** O meio de cada medida na parte: o volume, o quanto o som é rasgado, batidas por segundo e o peso do grave. */
    class Part(val from: Double, val to: Double, val loud: Double, val rough: Double, val density: Double, val bass: Double)
}

/**
 * Ouve a música aos pedaços ([add]) e, no fim, devolve o [SongMap]. É a escuta do protótipo aprovado (`analyze.js`),
 * conferida contra ele número por número. Trabalha com um canal só, em 22 050 pontos por segundo.
 */
class SongEar(sampleRate: Int, private val channels: Int) {
    private val down = Downsampler(sampleRate, RATE)
    private var mono = FloatArray(4096)
    private var out = FloatArray(4096)

    private val blocks = ArrayList<ShortArray>()
    private var filled = 0
    private var count = 0

    fun add(samples: ShortArray, size: Int) {
        val frames = size / channels
        if (mono.size < frames) mono = FloatArray(frames)
        for (i in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) sum += samples[i * channels + c]
            mono[i] = sum / (channels * 32768f)
        }
        val most = (frames.toLong() * RATE / down.from).toInt() + 2
        if (out.size < most) out = FloatArray(most)
        addMono(out, down.run(mono, frames, out))
    }

    internal fun addMono(values: FloatArray, size: Int) {
        for (i in 0 until size) {
            if (count >= MAX_SECONDS * RATE) return
            if (filled == 0) blocks += ShortArray(BLOCK)
            blocks.last()[filled] = (values[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
            filled = (filled + 1) % BLOCK
            count++
        }
    }

    private fun sample(i: Int): Float = blocks[i / BLOCK][i % BLOCK] / 32767f

    private lateinit var rms: FloatArray
    private lateinit var low: FloatArray
    private lateinit var mid: FloatArray
    private lateinit var high: FloatArray
    private lateinit var flat: FloatArray
    private lateinit var bass: FloatArray
    private lateinit var bright: FloatArray
    private lateinit var voice: FloatArray

    /** null se foi cancelado, se a música é muito curta ou se é só silêncio. */
    fun result(isCancelled: () -> Boolean = { false }): SongMap? {
        val n = (count - N) / HOP
        if (n < 12 * FPS) return null
        if (!measure(n, isCancelled)) return null
        blocks.clear()
        val seconds = count / RATE.toDouble()
        val p95 = pct(rms, 95)
        if (p95 < 1e-4) return null
        for (i in 0 until n) if (rms[i] < p95 * 0.08f) flat[i] = 0f
        val env = FloatArray(n) { (low[it] + mid[it] * 1.3 + high[it] * 0.5).toFloat() }
        var pulse = pulse(env, null)

        val raw = ArrayList<SongMap.Hit>()
        for (kind in 0..1) {
            val x = if (kind == 0) low else mid
            val m = if (kind == 0) 1.5 else 1.7
            val base = median(x, floor(FPS * 1.5).toInt() or 1)
            val top = x.fold(0f) { a, v -> max(a, v) }
            val rise = FloatArray(n) { max(0.0, x[it] - base[it] * m - 0.02 * top).toFloat() }
            val full = pct(rise.filter { it > 0 }.toFloatArray(), 97).let { if (it == 0f) 1f else it }.toDouble()
            for (i in peaks(rise, full * 0.18, floor((if (kind == 0) 0.13 else 0.1) * FPS).toInt())) {
                raw += SongMap.Hit(i / FPS + N / 2.0 / RATE, kind, min(1.0, rise[i] / full))
            }
        }
        val joined = ArrayList<SongMap.Hit>()
        for (h in raw.sortedBy { it.at }) {
            val a = joined.lastOrNull()
            if (a != null && h.at - a.at < 0.055) {
                val strong = min(1.0, max(a.strength, h.strength) + 0.25 * min(a.strength, h.strength))
                joined[joined.size - 1] = SongMap.Hit(a.at, if (a.kind != h.kind) 2 else a.kind, strong)
            } else {
                joined += h
            }
        }
        val calm = smooth(rms, FPS * 0.25)
        val loudest = pct(calm, 90).toDouble()
        val hits = joined.map { SongMap.Hit(it.at, it.kind, it.strength * ramp(calm[min(n - 1, floor(it.at * FPS).toInt())] / loudest, 0.05, 0.5)) }.filter { it.strength > 0.12 }
        thirds(pulse, hits)?.let { pulse = pulse(env, it) }
        val beats = pulse.beats

        val steps = floor(seconds / STEP).toInt()
        fun bins(x: FloatArray, middle: Boolean = false) = FloatArray(steps) {
            val a = floor(it * STEP * FPS).toInt()
            val z = max(a + 1, floor((it + 1) * STEP * FPS).toInt())
            if (middle) pct(x.copyOfRange(min(a, n), min(z, n)), 50) else mean(x, a, z).toFloat()
        }
        val loud = bins(rms).also { for (i in it.indices) it[i] = it[i] / p95 }
        val rough = bins(flat, middle = true)
        val flux = bins(FloatArray(n) { low[it] + mid[it] + high[it] })
        val heavy = bins(bass)
        val sung = bins(voice)
        val dense = FloatArray(steps) { i -> (hits.sumOf { if (it.at >= i * STEP - 1 && it.at < i * STEP + 1.5) it.strength else 0.0 } / 2.5).toFloat() }
        val looks = listOf(
            FloatArray(steps) { (loud[it] * 3.0).toFloat() }, FloatArray(steps) { (ln(rough[it] + 0.01) * 0.8).toFloat() }, FloatArray(steps) { (flux[it] * 8.0).toFloat() },
            FloatArray(steps) { (dense[it] * 0.5).toFloat() }, FloatArray(steps) { (heavy[it] * 3.0).toFloat() }, FloatArray(steps) { (sung[it] / 8.0).toFloat() },
        ).map { smooth(it, 1.5) }
        val change = FloatArray(steps)
        for (i in 6 until steps - 6) change[i] = sqrt(looks.sumOf { (mean(it, i - 14, i) - mean(it, i, i + 14)).let { d -> d * d } }).toFloat()
        fun onBeat(t: Double): Double {
            var best = t
            var d = 0.5
            for (b in beats) if (abs(b - t) < d) {
                d = abs(b - t)
                best = b
            }
            return best
        }
        val cuts = listOf(0.0) + peaks(change, max(0.35, pct(change, 60).toDouble()), 14).map { it * STEP }.filter { it > 5 && it < seconds - 4 }.map(::onBeat).distinct() + seconds
        val parts = ArrayList<SongMap.Part>()
        for (c in 0 until cuts.size - 1) {
            val i = ceil(cuts[c] / STEP).toInt()
            val j = max(i + 1, ceil(cuts[c + 1] / STEP).toInt())
            if (cuts[c + 1] - cuts[c] < 1) continue
            fun middle(x: FloatArray) = pct(x.copyOfRange(min(i, steps), min(j, steps)), 50).toDouble()
            parts += SongMap.Part(cuts[c], cuts[c + 1], middle(loud), middle(rough), middle(dense), middle(heavy))
        }
        if (parts.isEmpty()) return null
        val drops = ArrayList<SongMap.Drop>()
        for (p in parts.drop(1)) {
            val i = floor(p.from * FPS).toInt()
            val wide = floor(2.5 * FPS).toInt()
            fun db(v: Double) = 20 * log10(v + 1e-3)
            val up = db(mean(rms, i, i + wide)) - db(mean(rms, i - wide, i - floor(0.1 * FPS).toInt()))
            if (up <= 2.2) continue
            var at = p.from
            var strongest = 0.0
            for (h in hits) if (abs(h.at - p.from) < 0.8 && h.strength > strongest) {
                strongest = h.strength
                at = h.at
            }
            drops += SongMap.Drop(at, min(1.0, up / 9))
        }
        return SongMap(
            seconds, pulse.bpm, beats, hits, parts, drops,
            force = curve(rms, seconds), low = curve(FloatArray(n) { (rms[it] * sqrt(bass[it].toDouble())).toFloat() }, seconds), tone = curve(bright, seconds, 600.0, 4200.0),
        )
    }

    /** Lê o som em janelas de 46 ms, 86 por segundo. */
    private fun measure(n: Int, isCancelled: () -> Boolean): Boolean {
        var sum = 0.0
        for (i in 0 until count step 3) sample(i).let { sum += it.toDouble() * it }
        val gain = 0.1 / (sqrt(sum / (count / 3.0)) + 1e-9)
        rms = FloatArray(n)
        low = FloatArray(n)
        mid = FloatArray(n)
        high = FloatArray(n)
        flat = FloatArray(n)
        bass = FloatArray(n)
        bright = FloatArray(n)
        voice = FloatArray(n)
        val re = FloatArray(N)
        val im = FloatArray(N)
        val half = N / 2 + 1
        val past = Array(3) { FloatArray(half) }
        val (lowA, lowB, midA, midB, highA, highB) = intArrayOf(30, 150, 300, 3400, 5000, 10500).map(::bin).let { Bands(it[0], it[1], it[2], it[3], it[4], it[5]) }
        val flatA = bin(500)
        val flatB = bin(6000)
        val bassB = bin(160)
        val voiceB = bin(3000)
        for (t in 0 until n) {
            if (t % 512 == 0 && isCancelled()) return false
            for (i in 0 until N) {
                re[i] = (sample(t * HOP + i) * WINDOW[i] * gain).toFloat()
                im[i] = 0f
            }
            fft(re, im)
            var total = 0.0
            var lo = 0.0
            var mi = 0.0
            var hi = 0.0
            var ba = 0.0
            var vo = 0.0
            var weight = 0.0
            var sizes = 0.0
            var logs = 0.0
            var plain = 0.0
            val now = past[t % 3]
            val one = past[(t + 2) % 3]
            val two = past[(t + 1) % 3]
            for (k in 1 until half) {
                val power = re[k].toDouble() * re[k] + im[k].toDouble() * im[k]
                val m = sqrt(power)
                val v = ln1p(20 * m)
                val d = max(0.0, v - maxOf(one[k], two[k], now[k]))
                now[k] = v.toFloat()
                total += power
                weight += m * k
                sizes += m
                if (k in lowA until lowB) lo += d
                if (k in midA until midB) mi += d
                if (k in highA until highB) hi += d
                if (k in lowA until bassB) ba += power
                if (k in midA until voiceB) vo += power
                if (k in flatA until flatB) {
                    logs += ln(power + 1e-7)
                    plain += power
                }
            }
            rms[t] = sqrt(total).toFloat()
            if (t > 2) {
                low[t] = (lo / (lowB - lowA)).toFloat()
                mid[t] = (mi / (midB - midA)).toFloat()
                high[t] = (hi / (highB - highA)).toFloat()
            }
            val w = (flatB - flatA).toDouble()
            flat[t] = (exp(logs / w) / (plain / w + 1e-7)).toFloat()
            bass[t] = (ba / (total + 1e-9)).toFloat()
            voice[t] = (20 * log10(sqrt(vo) + 0.01)).toFloat()
            bright[t] = (weight / (sizes + 1e-6) * RATE / N).toFloat()
        }
        return true
    }

    private data class Bands(val a: Int, val b: Int, val c: Int, val d: Int, val e: Int, val f: Int)

    private class Pulse(val bpm: Double, val beats: DoubleArray)

    /** O intervalo que mais se repete e, depois, o melhor caminho por ele. */
    private fun pulse(env: FloatArray, fixed: Double?): Pulse {
        val n = env.size
        val m = mean(env)
        val sd = sqrt(env.sumOf { (it - m) * (it - m) } / n).let { if (it == 0.0) 1.0 else it }
        val e = smooth(FloatArray(n) { (env[it] / sd).toFloat() }, 1.0)
        val z = FloatArray(n) { (e[it] - m / sd).toFloat() }
        var gap = 40
        var best = 0.0
        for (lag in jsRound(FPS * 60 / 210)..jsRound(FPS * 60 / 62)) {
            var s = 0.0
            for (i in lag until n) s += z[i].toDouble() * z[i - lag]
            s = s / n * exp(-0.5 * (log2(60 * FPS / lag / 118) / 0.75).let { it * it })
            if (s > best) {
                best = s
                gap = lag
            }
        }
        if (fixed != null) gap = jsRound(fixed * FPS)
        val cost = DoubleArray(2 * gap + 1) { if (it == 0) 0.0 else ln(it.toDouble() / gap).let { l -> 90 * l * l } }
        val score = FloatArray(n)
        val back = IntArray(n) { -1 }
        for (i in 0 until n) {
            var b = 0.0
            var from = -1
            for (k in max(0, i - 2 * gap)..i - (gap shr 1)) {
                val v = score[k] - cost[i - k]
                if (v > b) {
                    b = v
                    from = k
                }
            }
            score[i] = (e[i] + b).toFloat()
            back[i] = from
        }
        var i = n - 1
        for (k in max(0, n - gap) until n) if (score[k] > score[i]) i = k
        val beats = ArrayList<Double>()
        while (i >= 0) {
            beats += i / FPS + N / 2.0 / RATE
            i = back[i]
        }
        return Pulse(60 * FPS / gap, beats.reversed().toDoubleArray())
    }

    /** Contou de 3 em 3 onde a música vai de 2 em 2? As batidas nos terços do pulso denunciam; devolve o pulso certo. */
    private fun thirds(pulse: Pulse, hits: List<SongMap.Hit>): Double? {
        val beats = pulse.beats
        var third = 0.0
        var half = 0.0
        var all = 1e-9
        var i = 0
        for (h in hits) {
            while (i + 1 < beats.size && beats[i + 1] <= h.at) i++
            if (i + 1 >= beats.size || beats[i] > h.at) continue
            val p = (h.at - beats[i]) / (beats[i + 1] - beats[i])
            all += h.strength
            if (abs(p - 1.0 / 3) < 0.05 || abs(p - 2.0 / 3) < 0.05) third += h.strength
            if (abs(p - 0.5) < 0.05) half += h.strength
        }
        if (third / all <= 0.26 || half / all >= 0.1) return null
        val gap = 60 / pulse.bpm * 2 / 3
        return if (gap < 0.31) gap * 2 else gap
    }

    private fun curve(x: FloatArray, seconds: Double, from: Double = 0.0, to: Double? = null): IntArray {
        val s = smooth(x, FPS * 0.05)
        val top = to ?: pct(s, 97).toDouble()
        return IntArray(floor(seconds * 10).toInt()) { jsRound(ramp(s[min(x.size - 1, floor(it / 10.0 * FPS).toInt())].toDouble(), from, top) * 99) }
    }

    companion object {
        const val RATE = 22050

        /** Uma gravação de horas não cabe na memória: o resto fica sem dança. */
        const val MAX_SECONDS = 15 * 60
        private const val BLOCK = 1 shl 16
        private const val N = 1024
        private const val HOP = 256
        private const val FPS = RATE / HOP.toDouble()

        /** O passo com que as partes da música são procuradas, em segundos. */
        private const val STEP = 0.5

        private val WINDOW = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }
        private val COS = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }
        private val SIN = FloatArray(N / 2) { -sin(2 * PI * it / N).toFloat() }
        private val SWAP = IntArray(N) { Integer.reverse(it) ushr 22 }

        private fun bin(hz: Int): Int = ceil(hz.toDouble() * N / RATE).toInt()

        private fun fft(re: FloatArray, im: FloatArray) {
            for (i in 0 until N) {
                val j = SWAP[i]
                if (j > i) {
                    re[i] = re[j].also { re[j] = re[i] }
                    im[i] = im[j].also { im[j] = im[i] }
                }
            }
            var size = 2
            while (size <= N) {
                val half = size / 2
                val q = N / size
                for (i in 0 until N step size) for (k in 0 until half) {
                    val c = COS[k * q]
                    val s = SIN[k * q]
                    val a = i + k
                    val b = a + half
                    val x = re[b] * c - im[b] * s
                    val y = re[b] * s + im[b] * c
                    re[b] = re[a] - x
                    im[b] = im[a] - y
                    re[a] += x
                    im[a] += y
                }
                size *= 2
            }
        }

        private fun jsRound(v: Double): Int = floor(v + 0.5).toInt()

        private fun ramp(x: Double, a: Double, b: Double): Double = ((x - a) / (b - a)).coerceIn(0.0, 1.0)

        /** O valor que deixa [p] por cento abaixo dele. */
        private fun pct(x: FloatArray, p: Int): Float {
            if (x.isEmpty()) return 0f
            val s = x.sortedArray()
            return s[min(s.size - 1, s.size * p / 100)]
        }

        private fun mean(x: FloatArray, from: Int = 0, to: Int = x.size): Double {
            val a = max(0, from)
            val b = min(x.size, to)
            var s = 0.0
            for (i in a until b) s += x[i]
            return s / max(1, b - a)
        }

        private fun smooth(x: FloatArray, width: Double): FloatArray {
            val r = ceil(width * 3).toInt()
            val w = DoubleArray(2 * r + 1) { exp(-(it - r).toDouble() * (it - r) / (2 * width * width)) }
            val sum = w.sum()
            return FloatArray(x.size) { i ->
                var s = 0.0
                for (j in -r..r) s += x[(i + j).coerceIn(0, x.size - 1)] * w[j + r]
                (s / sum).toFloat()
            }
        }

        /** O valor do meio numa janela que anda. */
        private fun median(x: FloatArray, size: Int): FloatArray {
            val half = size shr 1
            val w = FloatArray(size + 1)
            var n = 0
            fun place(v: Float): Int {
                var a = 0
                var b = n
                while (a < b) {
                    val m = (a + b) ushr 1
                    if (w[m] < v) a = m + 1 else b = m
                }
                return a
            }
            val out = FloatArray(x.size)
            for (i in -half until x.size) {
                if (i + half < x.size) {
                    val at = place(x[i + half])
                    System.arraycopy(w, at, w, at + 1, n - at)
                    w[at] = x[i + half]
                    n++
                }
                if (i - half - 1 >= 0) {
                    val at = place(x[i - half - 1])
                    System.arraycopy(w, at + 1, w, at, n - at - 1)
                    n--
                }
                if (i >= 0) out[i] = w[n shr 1]
            }
            return out
        }

        /** Os pontos altos acima de [least], os maiores primeiro, com pelo menos [gap] entre eles. */
        private fun peaks(x: FloatArray, least: Double, gap: Int): List<Int> {
            val tops = (1 until x.size - 1).filter { x[it] >= least && x[it] > x[it - 1] && x[it] >= x[it + 1] }.sortedByDescending { x[it] }
            val taken = BooleanArray(x.size)
            val out = ArrayList<Int>()
            for (i in tops) {
                if (taken[i]) continue
                out += i
                for (j in max(0, i - gap + 1) until min(x.size, i + gap)) taken[j] = true
            }
            return out.sorted()
        }
    }
}

/** Troca a taxa do som para uma menor, cortando antes os agudos que não cabem nela. */
internal class Downsampler(val from: Int, private val to: Int) {
    private val step = from.toDouble() / to
    private val reach = ceil(ZEROS * max(1.0, step)).toInt()
    private val bank: Array<FloatArray>
    private val phases: Int

    init {
        var a = from
        var b = to
        while (b != 0) a = b.also { b = a % b }
        phases = min(MAX_PHASES, to / a)
        val cut = min(1.0, 1 / step) * 0.94
        bank = Array(phases) { p ->
            val shift = p.toDouble() / phases
            val taps = DoubleArray(2 * reach) { i ->
                val d = i - reach + 1 - shift
                val x = PI * d * cut
                (if (abs(x) < 1e-9) 1.0 else sin(x) / x) * (0.5 + 0.5 * cos(PI * (d / (reach + 1)).coerceIn(-1.0, 1.0)))
            }
            val sum = taps.sum()
            FloatArray(taps.size) { (taps[it] / sum).toFloat() }
        }
    }

    private val tail = FloatArray(2 * reach)
    private var work = FloatArray(0)

    /** A posição do próximo ponto, contada do começo de [work]. */
    private var at = 2.0 * reach

    /** Devolve quantos pontos escreveu em [out]. */
    fun run(input: FloatArray, size: Int, out: FloatArray): Int {
        val held = tail.size
        if (work.size < held + size) work = FloatArray(held + size)
        System.arraycopy(tail, 0, work, 0, held)
        System.arraycopy(input, 0, work, held, size)
        val end = held + size
        var n = 0
        while (true) {
            val i = floor(at).toInt()
            if (i + reach >= end || n >= out.size) break
            val taps = bank[min(phases - 1, ((at - i) * phases + 1e-6).toInt())]
            var s = 0f
            val first = i - reach + 1
            for (k in taps.indices) s += taps[k] * work[first + k]
            out[n++] = s
            at += step
        }
        System.arraycopy(work, end - held, tail, 0, held)
        at -= size
        return n
    }

    private companion object {
        const val ZEROS = 10
        const val MAX_PHASES = 512
    }
}

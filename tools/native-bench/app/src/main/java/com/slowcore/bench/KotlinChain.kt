package com.slowcore.bench

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Bancada da N0.3: a MESMA cadeia do bench_chain.cpp escrita em Kotlin puro, com a mesma FFT
 * ingênua da versão C++ "naive". Serve só de comparação de linguagem (custo por bloco).
 */
class KotlinChain(
    private val fs: Float,
    private var rate: Float,
    irSeconds: Float,
    partition: Int,
    private val reverb: Boolean,
    private val textures: Boolean,
) {
    private class Biquad {
        var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
        val x1 = DoubleArray(2); val x2 = DoubleArray(2); val y1 = DoubleArray(2); val y2 = DoubleArray(2)
        fun set(b0_: Double, b1_: Double, b2_: Double, a0: Double, a1_: Double, a2_: Double) {
            b0 = b0_ / a0; b1 = b1_ / a0; b2 = b2_ / a0; a1 = a1_ / a0; a2 = a2_ / a0
        }
        fun lowpass(fs: Double, f: Double, q: Double) {
            val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
            set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al)
        }
        fun highpass(fs: Double, f: Double, q: Double) {
            val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
            set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al)
        }
        fun bandpass(fs: Double, f: Double, q: Double) {
            val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
            set(al, 0.0, -al, 1 + al, -2 * c, 1 - al)
        }
        fun peaking(fs: Double, f: Double, q: Double, db: Double) {
            val a = 10.0.pow(db / 40); val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
            set(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
        }
        fun shelf(fs: Double, f: Double, db: Double, high: Boolean) {
            val a = 10.0.pow(db / 40); val w = 2 * PI * f / fs; val c = cos(w); val s = sin(w)
            val al = s / 2 * sqrt(2.0); val k = 2 * sqrt(a) * al
            if (!high) set(a * ((a + 1) - (a - 1) * c + k), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - k),
                (a + 1) + (a - 1) * c + k, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - k)
            else set(a * ((a + 1) + (a - 1) * c + k), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - k),
                (a + 1) - (a - 1) * c + k, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - k)
        }
        fun run(ch: Int, xin: Float): Float {
            val x = xin.toDouble()
            val y = b0 * x + b1 * x1[ch] + b2 * x2[ch] - a1 * y1[ch] - a2 * y2[ch]
            x2[ch] = x1[ch]; x1[ch] = x; y2[ch] = y1[ch]; y1[ch] = y
            return y.toFloat()
        }
    }

    private class NaiveFft(val n: Int) {
        val cosT = DoubleArray(n / 2) { cos(2 * PI * it / n) }
        val sinT = DoubleArray(n / 2) { -sin(2 * PI * it / n) }
        val rev = IntArray(n)
        init {
            var bits = 0; while ((1 shl bits) < n) bits++
            for (i in 0 until n) { var r = 0; for (b in 0 until bits) if (i and (1 shl b) != 0) r = r or (1 shl (bits - 1 - b)); rev[i] = r }
        }
        fun run(re: FloatArray, im: FloatArray, inverse: Boolean) {
            for (i in 0 until n) { val r = rev[i]; if (r > i) { var t = re[i]; re[i] = re[r]; re[r] = t; t = im[i]; im[i] = im[r]; im[r] = t } }
            var len = 2
            while (len <= n) {
                val step = n / len; val half = len / 2
                var i = 0
                while (i < n) {
                    for (j in 0 until half) {
                        val wr = cosT[j * step].toFloat()
                        val wi = (if (inverse) -sinT[j * step] else sinT[j * step]).toFloat()
                        val a = i + j; val b = a + half
                        val tr = re[b] * wr - im[b] * wi; val ti = re[b] * wi + im[b] * wr
                        re[b] = re[a] - tr; im[b] = im[a] - ti; re[a] += tr; im[a] += ti
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }

    private class Convolver(ir: FloatArray, private val b: Int) {
        private val n = 2 * b
        private val p = (ir.size + b - 1) / b
        private val fft = NaiveFft(n)
        private val irRe = FloatArray(p * n); private val irIm = FloatArray(p * n)
        private val fdlRe = FloatArray(p * n); private val fdlIm = FloatArray(p * n)
        private val accRe = FloatArray(n); private val accIm = FloatArray(n)
        private val inBuf = FloatArray(n); private val outBuf = FloatArray(b)
        private val re = FloatArray(n); private val im = FloatArray(n)
        private var pos = 0; private var head = 0
        init {
            for (part in 0 until p) {
                java.util.Arrays.fill(re, 0f); java.util.Arrays.fill(im, 0f)
                for (i in 0 until b) { val k = part * b + i; if (k < ir.size) re[i] = ir[k] }
                fft.run(re, im, false)
                System.arraycopy(re, 0, irRe, part * n, n); System.arraycopy(im, 0, irIm, part * n, n)
            }
        }
        fun run(x: Float): Float {
            inBuf[b + pos] = x
            val y = outBuf[pos]
            if (++pos == b) { block(); pos = 0 }
            return y
        }
        private fun block() {
            head = (head + p - 1) % p
            System.arraycopy(inBuf, 0, re, 0, n); java.util.Arrays.fill(im, 0f)
            fft.run(re, im, false)
            System.arraycopy(re, 0, fdlRe, head * n, n); System.arraycopy(im, 0, fdlIm, head * n, n)
            java.util.Arrays.fill(accRe, 0f); java.util.Arrays.fill(accIm, 0f)
            for (part in 0 until p) {
                val xo = ((head + part) % p) * n; val ho = part * n
                for (k in 0 until n) {
                    val xr = fdlRe[xo + k]; val xi = fdlIm[xo + k]; val hr = irRe[ho + k]; val hi = irIm[ho + k]
                    accRe[k] += xr * hr - xi * hi; accIm[k] += xr * hi + xi * hr
                }
            }
            fft.run(accRe, accIm, true)
            for (i in 0 until b) outBuf[i] = accRe[b + i] / n
            System.arraycopy(inBuf, b, inBuf, 0, b)
        }
    }

    private class HalfBand(taps: Int) {
        val h = FloatArray(taps) { i ->
            val m = i - (taps - 1) / 2.0
            val s = if (m == 0.0) 0.5 else sin(PI * m / 2) / (PI * m)
            val w = 0.42 - 0.5 * cos(2 * PI * i / (taps - 1)) + 0.08 * cos(4 * PI * i / (taps - 1))
            (s * w).toFloat()
        }
        val z = arrayOf(FloatArray(taps * 2), FloatArray(taps * 2)); val idx = IntArray(2)
        fun run(ch: Int, x: Float): Float {
            val n = h.size; val zz = z[ch]
            idx[ch] = (idx[ch] + n - 1) % n; zz[idx[ch]] = x; zz[idx[ch] + n] = x
            val o = idx[ch]; var acc = 0f
            for (i in 0 until n) acc += zz[o + i] * h[i]
            return acc
        }
    }

    private var rng = 0x534c4f57
    private fun noise(): Float {
        rng = rng xor (rng shl 13); rng = rng xor (rng ushr 17); rng = rng xor (rng shl 5)
        return (rng.toUInt().toFloat() / 4294967296f) * 2f - 1f
    }

    private val hp = Biquad(); private val ls = Biquad(); private val pk = Biquad(); private val hs = Biquad(); private val lp = Biquad()
    private val revHp1 = Biquad(); private val revHp2 = Biquad(); private val hissBp = Biquad(); private val rainLp = Biquad()
    private val up = HalfBand(48); private val down = HalfBand(48)
    private val curve = FloatArray(4096) { i -> (tanh(1.8 * (2.0 * i / 4095 - 1)) / tanh(1.8)).toFloat() }
    private val conv: Array<Convolver?>
    private val wet = 0.35f
    private var lfoPhase = 0.0; private var wowPhase = 0.0; private var flutterPhase = 0.0
    private val delay = arrayOf(FloatArray(4096), FloatArray(4096)); private var dPos = 0
    private val lLen = (0.006 * fs).toInt()
    private val look = arrayOf(FloatArray(lLen), FloatArray(lLen)); private var lPos = 0
    private var compGain = 1f; private var limGain = 1f
    private val s = FloatArray(2)
    var peak = 0f; private set

    init {
        val f = fs.toDouble()
        hp.highpass(f, 40.0, 0.707); ls.shelf(f, 150.0, 4.0, false); pk.peaking(f, 1000.0, 0.8, -2.0)
        hs.shelf(f, 6000.0, -3.0, true); lp.lowpass(f, 9000.0, 0.707)
        revHp1.highpass(f, 200.0, 0.707); revHp2.highpass(f, 200.0, 0.707)
        hissBp.bandpass(f, 5000.0, 0.7); rainLp.lowpass(f, 3000.0, 0.707)
        conv = Array(2) { ch ->
            if (!reverb) null else {
                val len = (irSeconds * fs).toInt()
                var r = 0x534c4f57 xor (0x9e3779b9.toInt() * (ch + 1))
                val decay = 6.9 / (irSeconds * fs)
                val ir = FloatArray(len) { i ->
                    r = r xor (r shl 13); r = r xor (r ushr 17); r = r xor (r shl 5)
                    ((r.toUInt().toFloat() / 4294967296f) * 2f - 1f) * exp(-decay * i).toFloat() * 0.02f
                }
                Convolver(ir, partition)
            }
        }
    }

    private fun shape(x: Float): Float {
        val p = (x + 1f) * 0.5f * (curve.size - 1)
        if (p <= 0f) return curve[0]
        if (p >= curve.size - 1) return curve[curve.size - 1]
        val i = p.toInt(); val f = p - i
        return curve[i] + (curve[i + 1] - curve[i]) * f
    }

    private fun effects() {
        for (ch in 0..1) {
            var x = s[ch]
            x = hp.run(ch, x); x = ls.run(ch, x); x = pk.run(ch, x); x = hs.run(ch, x); x = lp.run(ch, x)
            val a = shape(up.run(ch, x * 2f)); val b = shape(up.run(ch, 0f))
            down.run(ch, a); x = down.run(ch, b) * 0.5f
            val c = conv[ch]
            if (c != null) {
                val w = c.run(revHp2.run(ch, revHp1.run(ch, x)))
                x = x * (1f - wet) + w * wet * 4f
            }
            s[ch] = x
        }
        val pan = sin(lfoPhase).toFloat(); lfoPhase += 2 * PI * 0.14 / fs
        val ang = (pan + 1) * 0.25 * PI
        val gl = cos(ang).toFloat(); val gr = sin(ang).toFloat()
        val m = (s[0] + s[1]) * 0.5f; s[0] = s[0] * 0.5f + m * gl * 0.5f; s[1] = s[1] * 0.5f + m * gr * 0.5f
        if (textures) {
            val d = 0.003 * fs + 0.0015 * fs * sin(wowPhase) + 0.0002 * fs * sin(flutterPhase)
            wowPhase += 2 * PI * 0.6 / fs; flutterPhase += 2 * PI * 7.0 / fs
            for (ch in 0..1) {
                val dl = delay[ch]
                dl[dPos] = s[ch]
                var rp = dPos - d; while (rp < 0) rp += dl.size
                val i0 = rp.toInt(); val f = (rp - i0).toFloat(); val i1 = (i0 + 1) % dl.size
                s[ch] = dl[i0] + (dl[i1] - dl[i0]) * f
            }
            dPos = (dPos + 1) % delay[0].size
            val hiss = hissBp.run(0, noise()) * 0.01f
            val rain = rainLp.run(0, noise()) * 0.02f + (if (noise() > 0.9995f) noise() * 0.1f else 0f)
            s[0] += hiss + rain; s[1] += hiss + rainLp.run(1, noise()) * 0.02f
        }
        val in0 = s[0]; val in1 = s[1]
        val peakNow = max(abs(in0), abs(in1))
        val db = 20f * log10(max(peakNow, 1e-9f))
        val over = db + 1.5f
        var red = 0f
        if (over > 1.5f) red = over * (1f - 1f / 18f)
        else if (over > -1.5f) red = (over + 1.5f) * (over + 1.5f) / 6f * (1f - 1f / 18f)
        val target = 10f.pow(-red / 20f) * 1.047f
        val coef = if (target < compGain) 0.0069f else 0.0000833f
        compGain += (target - compGain) * coef
        val o0 = look[0][lPos] * compGain; val o1 = look[1][lPos] * compGain
        look[0][lPos] = in0; look[1][lPos] = in1; lPos = (lPos + 1) % lLen
        val lim = 0.891f; val a0 = max(abs(o0), abs(o1))
        val need = if (a0 * limGain > lim) lim / a0 else 1f
        limGain = min(need, limGain + (1f - limGain) * 0.0005f)
        s[0] = o0 * limGain; s[1] = o1 * limGain
    }

    /** Mesmo contrato do Chain::process em C++. */
    fun process(src: FloatArray, srcFrames: Int, readPos: DoubleArray, out: FloatArray, outFrames: Int) {
        var pos = readPos[0]
        for (i in 0 until outFrames) {
            val i0 = pos.toInt(); val f = (pos - i0).toFloat()
            if (i0 + 1 < srcFrames) {
                s[0] = src[2 * i0] + (src[2 * i0 + 2] - src[2 * i0]) * f
                s[1] = src[2 * i0 + 1] + (src[2 * i0 + 3] - src[2 * i0 + 1]) * f
            } else { s[0] = 0f; s[1] = 0f }
            pos += rate
            effects()
            out[2 * i] = s[0]; out[2 * i + 1] = s[1]
            peak = max(peak, max(abs(s[0]), abs(s[1])))
        }
        readPos[0] = pos
    }
}

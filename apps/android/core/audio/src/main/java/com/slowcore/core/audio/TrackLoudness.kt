package com.slowcore.core.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * N4.7b: o "mesmo volume" do tocador do app antigo (`apps/extension/src/audio/rainTextures.ts`):
 * mede o volume percebido de uma música inteira (LUFS, BS.1770-4) e o pico, e calcula o ganho que leva
 * a música a −14 LUFS sem passar de −1 dBFS.
 *
 * A medida é a de `measureLoudnessAndPeak`: ponderação K, blocos de 0,4 s sem sobreposição (o último
 * pode ser menor), cada canal somado, porta absoluta de −70 LUFS e relativa de −10 LU, mínimo de −40 LUFS.
 * Uma diferença de propósito: o app antigo mede o som já convertido para a taxa do aparelho (48 kHz no
 * celular e no PC) com os coeficientes de 48 kHz; aqui os coeficientes são calculados para a taxa do
 * arquivo (as fórmulas da BS.1770), o que dá o mesmo valor sem converter. Em 48 kHz a conta é a mesma.
 * Kotlin puro: roda nos testes do PC.
 */
object TrackLoudness {
    // LOUDNESS_NORMALIZATION_CONFIG
    const val TARGET_LUFS = -14.0
    const val MAX_BOOST_DB = 6.0
    const val MAX_CUT_DB = -18.0
    const val PEAK_CEILING_DBFS = -1.0
    const val ABSOLUTE_GATE_LUFS = -70.0
    const val RELATIVE_GATE_OFFSET_LU = -10.0
    const val BLOCK_DURATION_SECONDS = 0.4
    const val MIN_VALID_LUFS = -39.5

    /** RAIN_LEVEL_CONFIG.minMusicLufs: o menor valor que a medida devolve. */
    const val MIN_MUSIC_LUFS = -40.0

    /** O que a medida devolve: volume (LUFS) e pico (linear, 1 = 0 dBFS). */
    data class Result(val lufs: Double, val peak: Double)

    /** `computeNormalizationGainDb`: o ganho em dB para a música chegar ao alvo sem estourar. */
    fun gainDb(lufs: Double?, peak: Double?): Double {
        if (lufs == null || !lufs.isFinite() || lufs <= MIN_VALID_LUFS) return 0.0
        val delta = TARGET_LUFS - lufs
        val clamped = min(MAX_BOOST_DB, max(MAX_CUT_DB, delta))
        if (clamped > 0 && peak != null && peak.isFinite() && peak > 0) {
            val peakDbfs = 20 * log10(peak)
            val safeBoostDb = max(0.0, PEAK_CEILING_DBFS - peakDbfs)
            return min(clamped, safeBoostDb)
        }
        return clamped
    }

    /** `computeNormalizationGainLinear`: desligado ou sem medida, 1. */
    fun gainLinear(lufs: Double?, peak: Double?, enabled: Boolean = true): Double {
        if (!enabled) return 1.0
        val db = gainDb(lufs, peak)
        return if (db == 0.0) 1.0 else 10.0.pow(db / 20)
    }

    /** O rótulo do botão do app antigo: "+2.1 dB" vira "+2,1 dB" (uma casa, arredondada como `Math.round`). */
    fun gainLabel(db: Double): String {
        val rounded = (kotlin.math.floor(db * 10 + 0.5) / 10).let { if (it == 0.0) 0.0 else it } // sem "-0,0"
        val text = String.format(java.util.Locale.ROOT, "%.1f", rounded).replace('.', ',')
        return if (rounded > 0) "+$text dB" else "$text dB"
    }

    /** Coeficientes de um biquad (a0 = 1). */
    internal class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    /** A ponderação K da BS.1770-4 calculada para uma taxa (em 48 kHz dá a tabela da norma). */
    internal fun kWeighting(sampleRate: Int): Pair<Biquad, Biquad> {
        val f0 = 1681.974450955533
        val g = 3.999843853973347
        val q = 0.7071752369554196
        var k = tan(PI * f0 / sampleRate)
        val vh = 10.0.pow(g / 20)
        val vb = vh.pow(0.4996667741545416)
        var a0 = 1 + k / q + k * k
        val shelf = Biquad(
            (vh + vb * k / q + k * k) / a0,
            2 * (k * k - vh) / a0,
            (vh - vb * k / q + k * k) / a0,
            2 * (k * k - 1) / a0,
            (1 - k / q + k * k) / a0,
        )
        val hpF0 = 38.13547087602444
        val hpQ = 0.5003270373238773
        k = tan(PI * hpF0 / sampleRate)
        a0 = 1 + k / hpQ + k * k
        val highPass = Biquad(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / hpQ + k * k) / a0)
        return shelf to highPass
    }

    /**
     * Mede aos pedaços (o arquivo decodificado aos poucos, sem guardar a música inteira): [add] com
     * amostras intercaladas, [result] no fim.
     */
    class Meter(sampleRate: Int, private val channels: Int) {
        private val blockSize = max(1, (sampleRate * BLOCK_DURATION_SECONDS).roundToInt())
        private val shelf: Biquad
        private val highPass: Biquad
        private val state = Array(channels) { DoubleArray(8) } // x1 x2 y1 y2 u1 u2 z1 z2
        private val sums = DoubleArray(channels)
        private var inBlock = 0
        private var blocks = DoubleArray(1024)
        private var blockCount = 0
        private var peak = 0.0
        private var frames = 0L

        init {
            require(channels >= 1) { "sem canais" }
            val (s, h) = kWeighting(if (sampleRate > 0) sampleRate else 48000)
            shelf = s
            highPass = h
        }

        /** Amostras em float (1 = 0 dBFS), intercaladas, `frames` quadros a partir de `offset`. */
        fun add(samples: FloatArray, offset: Int = 0, frames: Int = (samples.size - offset) / channels) {
            for (f in 0 until frames) {
                val base = offset + f * channels
                for (c in 0 until channels) push(c, samples[base + c].toDouble())
                endFrame()
            }
        }

        /** Amostras de 16 bits intercaladas (o que o decodificador do Android entrega), como float de −1 a 1. */
        fun add(samples: ShortArray, count: Int) {
            for (f in 0 until count / channels) {
                val base = f * channels
                for (c in 0 until channels) push(c, (samples[base + c] / 32768f).toDouble())
                endFrame()
            }
        }

        private fun push(c: Int, x: Double) {
            val a = abs(x)
            if (a > peak) peak = a
            val s = state[c]
            val y = shelf.b0 * x + shelf.b1 * s[0] + shelf.b2 * s[1] - shelf.a1 * s[2] - shelf.a2 * s[3]
            s[1] = s[0]; s[0] = x; s[3] = s[2]; s[2] = y
            val z = highPass.b0 * y + highPass.b1 * s[4] + highPass.b2 * s[5] - highPass.a1 * s[6] - highPass.a2 * s[7]
            s[5] = s[4]; s[4] = y; s[7] = s[6]; s[6] = z
            sums[c] += z * z
        }

        private fun endFrame() {
            frames++
            inBlock++
            if (inBlock == blockSize) closeBlock()
        }

        /** Como no TypeScript: cada canal soma a média do bloco (o último bloco, menor, também conta). */
        private fun closeBlock() {
            var power = 0.0
            for (c in 0 until channels) {
                power += sums[c] / inBlock
                sums[c] = 0.0
            }
            if (blockCount == blocks.size) blocks = blocks.copyOf(blocks.size * 2)
            blocks[blockCount++] = power
            inBlock = 0
        }

        fun result(): Result {
            if (inBlock > 0) closeBlock()
            if (frames == 0L) return Result(MIN_MUSIC_LUFS, 0.0)
            val absThreshold = 10.0.pow((ABSOLUTE_GATE_LUFS + 0.691) / 10)
            var absSum = 0.0
            var absCount = 0
            for (b in 0 until blockCount) {
                if (blocks[b] >= absThreshold) {
                    absSum += blocks[b]
                    absCount++
                }
            }
            if (absCount == 0 || absSum <= 0) return Result(MIN_MUSIC_LUFS, peak)
            val relThreshold = absSum / absCount * 10.0.pow(RELATIVE_GATE_OFFSET_LU / 10)
            var gatedSum = 0.0
            var gatedCount = 0
            for (b in 0 until blockCount) {
                val p = blocks[b]
                if (p >= absThreshold && p >= relThreshold) {
                    gatedSum += p
                    gatedCount++
                }
            }
            if (gatedCount == 0 || gatedSum <= 0) return Result(MIN_MUSIC_LUFS, peak)
            return Result(max(MIN_MUSIC_LUFS, -0.691 + 10 * log10(gatedSum / gatedCount)), peak)
        }
    }
}

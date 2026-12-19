package com.slowcore.core.audio

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * N4.10a: o ritmo (BPM) e o timbre de uma música para o modo Automático, com as contas do app antigo
 * (`estimateBpmFromChannels` e `analyzeSpectralProfileFromChannels` de `apps/extension/src/audio/bpmEstimator.ts`).
 * As contas são em double e o que o app antigo guarda em `Float32Array` é guardado em float aqui também.
 *
 * Só um pedaço da música entra na conta: 45 s, a partir de 10 % dela (do começo, se tiver até 30 s). O
 * [Collector] junta esse pedaço enquanto a música é decodificada, então o resultado sai antes do fim.
 * O app antigo analisa o som já convertido para a taxa do aparelho, 48 kHz. As faixas do timbre são
 * estreitas e mudam de lugar com a taxa (o limite de 90 Hz do subgrave pega um pedaço a mais em 44,1 kHz),
 * então o pedaço também é convertido para 48 kHz antes das contas. Kotlin puro: roda nos testes do PC.
 */
object TrackRhythm {
    /** [bpm] é null quando não dá para achar o ritmo com segurança. */
    data class Rhythm(val bpm: Int?, val confidence: Double)

    /** `SpectralProfile`: quanto da energia é subgrave, embolado e sibilância (%), e o brilho (Hz). */
    data class Timbre(val subBassPct: Double, val muddinessPct: Double, val sibilancePct: Double, val brightnessHz: Double)

    /** [timbre] é null em silêncio ou som curto demais. */
    data class Result(val rhythm: Rhythm, val timbre: Timbre?)

    private val NO_RHYTHM = Rhythm(null, 0.0)

    private const val MIN_DURATION_SECONDS = 2.0
    private const val SKIP_INTRO_THRESHOLD_SECONDS = 30.0
    private const val SKIP_INTRO_RATIO = 0.1
    private const val MAX_ANALYSIS_SECONDS = 45.0
    private const val LOWPASS_CUTOFF_HZ = 180.0
    private const val MID_HIGH_CUTOFF_HZ = 3600.0
    private const val ENVELOPE_HOP_SECONDS = 0.01
    private const val MIN_SEARCH_BPM = 60
    private const val MAX_SEARCH_BPM = 200
    private const val PREFERRED_CENTER_BPM = 118
    private const val PREFERRED_OCTAVE_SIGMA = 0.55
    private const val ONSET_MEAN_HALF_WINDOW = 15

    /** `AUDIO_LIMITS.bpm` (conferido contra o app antigo no teste). */
    private const val MIN_BPM = 40
    private const val MAX_BPM = 240

    /** A taxa em que o app antigo analisa no celular e no PC. */
    const val ANALYSIS_RATE = 48000

    private const val FFT_SIZE = 2048
    private const val FFT_FRAMES = 24
    private const val TAPS = 32

    /** O quadro em que a análise começa numa música de [totalFrames] quadros. */
    fun windowStart(totalFrames: Long, sampleRate: Int): Long =
        if (totalFrames.toDouble() / sampleRate > SKIP_INTRO_THRESHOLD_SECONDS) floor(totalFrames * SKIP_INTRO_RATIO).toLong() else 0L

    /**
     * Quantos quadros vão sair do decodificador, para o começo da análise cair no mesmo quadro do app antigo
     * (que decodifica tudo antes). A duração escrita no arquivo é um pouco maior: o som vem em pacotes
     * inteiros de [packetFrames], menos os [skippedFrames] que o formato manda descartar. Em música de ritmo
     * pouco marcado, 1 ms de diferença no começo já muda o BPM achado.
     */
    fun decodedFrames(declaredFrames: Long, packetFrames: Int, skippedFrames: Int): Long =
        max(0L, Math.round(declaredFrames.toDouble() / packetFrames) * packetFrames - skippedFrames)

    /** `adjustBpmHalfDouble`: os botões ½x e 2x. */
    fun halve(bpm: Int): Int = clampBpm(bpm * 0.5)

    fun double(bpm: Int): Int = clampBpm(bpm * 2.0)

    private fun clampBpm(value: Double): Int = min(MAX_BPM.toLong(), max(MIN_BPM.toLong(), Math.round(value))).toInt()

    /**
     * Junta o pedaço da música que entra na conta, em mono. [totalFrames] vem da duração escrita no arquivo
     * (0 se não souber: analisa do começo). [add] devolve true quando o pedaço acabou de ficar completo.
     */
    class Collector(
        private val sampleRate: Int,
        private val channels: Int,
        totalFrames: Long,
        private val analysisRate: Int = ANALYSIS_RATE,
    ) {
        private val start = windowStart(totalFrames, sampleRate)
        private val capacity = floor(sampleRate * MAX_ANALYSIS_SECONDS).toInt()
        private var mono = FloatArray(min(capacity.toLong(), if (totalFrames > start) totalFrames - start else capacity.toLong()).toInt())
        private var seen = 0L
        private var count = 0

        val isFull: Boolean get() = count == capacity

        fun add(samples: ShortArray, sampleCount: Int): Boolean = add(sampleCount) { samples[it] / 32768.0 }

        fun add(samples: FloatArray, sampleCount: Int = samples.size): Boolean = add(sampleCount) { samples[it].toDouble() }

        private inline fun add(sampleCount: Int, sample: (Int) -> Double): Boolean {
            if (isFull) return false
            val frames = sampleCount / channels
            var frame = max(0L, start - seen).coerceAtMost(frames.toLong()).toInt()
            seen += frames
            while (frame < frames && count < capacity) {
                // a duração escrita no arquivo pode ser menor que a música
                if (count == mono.size) mono = mono.copyOf(min(capacity.toLong(), mono.size * 2L + FFT_SIZE).toInt())
                var sum = 0.0
                val at = frame * channels
                for (ch in 0 until channels) sum += sample(at + ch)
                mono[count++] = (sum / channels).toFloat()
                frame++
            }
            return isFull
        }

        fun result(): Result {
            if (sampleRate == analysisRate) return analyze(mono, count, sampleRate)
            val converted = resample(mono, count, sampleRate, analysisRate)
            return analyze(converted, converted.size, analysisRate)
        }
    }

    /** O ritmo e o timbre de um pedaço em mono. */
    fun analyze(mono: FloatArray, count: Int, sampleRate: Int): Result =
        Result(rhythm(mono, count, sampleRate), timbre(mono, count, sampleRate))

    /** Converte a taxa com um sinc de 32 pontos e janela de Blackman, como o conversor do Chromium. */
    internal fun resample(input: FloatArray, count: Int, from: Int, to: Int): FloatArray {
        var a = from
        var b = to
        while (b != 0) { val rest = a % b; a = b; b = rest }
        val up = to / a
        val down = from / a
        val cutoff = 0.9 * min(1.0, to.toDouble() / from)
        // um filtro por posição entre duas amostras; em 44,1 → 48 kHz são 160
        val filters = Array(up) { phase ->
            val taps = DoubleArray(TAPS) { k ->
                val x = k - (TAPS / 2 - 1) - phase.toDouble() / up
                val w = (x + TAPS / 2) / TAPS
                val window = 0.42 - 0.5 * StrictMath.cos(2 * Math.PI * w) + 0.08 * StrictMath.cos(4 * Math.PI * w)
                window * if (x == 0.0) cutoff else StrictMath.sin(Math.PI * cutoff * x) / (Math.PI * x)
            }
            val gain = 1 / taps.sum()
            FloatArray(TAPS) { (taps[it] * gain).toFloat() }
        }
        return FloatArray((count.toLong() * up / down).toInt()) { i ->
            val at = i.toLong() * down
            val first = (at / up).toInt() - (TAPS / 2 - 1)
            val taps = filters[(at % up).toInt()]
            var sum = 0f
            for (k in max(0, -first) until min(TAPS, count - first)) sum += input[first + k] * taps[k]
            sum
        }
    }

    private class Onset(val values: FloatArray, val energySum: Double)

    /** As batidas de uma faixa do som: o quanto ela cresce a cada 10 ms, acima da média em volta. */
    private fun bandOnset(energy: FloatArray): Onset {
        val n = energy.size
        val raw = FloatArray(n)
        var top = 0.0
        for (i in 1 until n) {
            val diff = max(0.0, energy[i].toDouble() - energy[i - 1].toDouble())
            raw[i] = diff.toFloat()
            if (diff > top) top = diff
        }
        val onset = FloatArray(n)
        if (top <= 1e-8) return Onset(onset, 0.0)
        var energySum = 0.0
        for (i in 0 until n) {
            val from = max(0, i - ONSET_MEAN_HALF_WINDOW)
            val to = min(n - 1, i + ONSET_MEAN_HALF_WINDOW)
            var local = 0.0
            for (j in from..to) local += raw[j]
            val value = max(0.0, raw[i] - local / (to - from + 1))
            onset[i] = value.toFloat()
            energySum += value * value
        }
        return Onset(onset, energySum)
    }

    private fun rhythm(mono: FloatArray, count: Int, sampleRate: Int): Rhythm {
        if (count.toDouble() / sampleRate < MIN_DURATION_SECONDS) return NO_RHYTHM

        // 1. volume do grave (até 180 Hz) e dos médios (180 a 3600 Hz) a cada 10 ms
        val dt = 1.0 / sampleRate
        val alphaLow = dt / (1 / (2 * Math.PI * LOWPASS_CUTOFF_HZ) + dt)
        val alphaMid = dt / (1 / (2 * Math.PI * MID_HIGH_CUTOFF_HZ) + dt)
        val hop = max(1L, Math.round(sampleRate * ENVELOPE_HOP_SECONDS)).toInt()
        val envRate = sampleRate.toDouble() / hop
        val frames = count / hop
        if (frames < ceil(envRate * MIN_DURATION_SECONDS)) return NO_RHYTHM
        val low = FloatArray(frames)
        val mid = FloatArray(frames)
        var lpLow = 0.0
        var lpMid = 0.0
        var lowSum = 0.0
        var midSum = 0.0
        var peak = 0.0
        for (frame in 0 until frames) {
            var lowSq = 0.0
            var midSq = 0.0
            val base = frame * hop
            for (s in 0 until hop) {
                val x = mono[base + s].toDouble()
                if (abs(x) > peak) peak = abs(x)
                lpLow += alphaLow * (x - lpLow)
                lpMid += alphaMid * (x - lpMid)
                val m = lpMid - lpLow
                lowSq += lpLow * lpLow
                midSq += m * m
            }
            val lowRms = sqrt(lowSq / hop)
            val midRms = sqrt(midSq / hop)
            low[frame] = lowRms.toFloat()
            mid[frame] = midRms.toFloat()
            lowSum += lowRms * lowRms
            midSum += midRms * midRms
        }
        if (peak < 1e-4) return NO_RHYTHM

        // 2. as batidas das duas faixas somadas, cada uma com o peso do seu volume
        val lowOnset = bandOnset(low)
        val midOnset = bandOnset(mid)
        val lowRms = sqrt(lowSum / frames)
        val midRms = sqrt(midSum / frames)
        val dominant = max(lowRms, midRms)
        val lowActive = lowOnset.energySum > 1e-10 && lowRms >= dominant * 0.08
        val midActive = midOnset.energySum > 1e-10 && midRms >= dominant * 0.08
        if (!lowActive && !midActive) return NO_RHYTHM
        val lowWeight = when {
            lowActive && midActive -> lowRms * 1.35 / (lowRms * 1.35 + midRms)
            lowActive -> 1.0
            else -> 0.0
        }
        val midWeight = if (lowActive && midActive) 1 - lowWeight else if (lowActive) 0.0 else 1.0
        val lowInv = if (lowActive) 1 / sqrt(lowOnset.energySum / frames) else 0.0
        val midInv = if (midActive) 1 / sqrt(midOnset.energySum / frames) else 0.0
        val onset = FloatArray(frames) {
            (lowWeight * lowOnset.values[it] * lowInv + midWeight * midOnset.values[it] * midInv).toFloat()
        }

        // 3. qual intervalo entre batidas mais se repete, de 60 a 200 BPM, com preferência por perto de 118
        var best = PREFERRED_CENTER_BPM
        var bestWeighted = -1.0
        var bestCorr = 0.0
        var total = 0.0
        var candidates = 0
        val corrs = FloatArray(MAX_SEARCH_BPM + 1)
        for (bpm in MIN_SEARCH_BPM..MAX_SEARCH_BPM) {
            val lag = 60 * envRate / bpm
            val lagFloor = floor(lag).toInt()
            val frac = lag - lagFloor
            val limit = frames - lagFloor - 1
            if (limit <= 10) continue
            var sum = 0.0
            for (i in 0 until limit) {
                val a = onset[i + lagFloor].toDouble()
                val b = onset[i + lagFloor + 1].toDouble()
                sum += onset[i] * (a + (b - a) * frac)
            }
            val corr = sum / limit
            corrs[bpm] = corr.toFloat()
            val octave = log2(bpm.toDouble() / PREFERRED_CENTER_BPM) / PREFERRED_OCTAVE_SIGMA
            val weighted = corr * StrictMath.exp(-0.5 * (octave * octave))
            total += corr
            candidates++
            if (weighted > bestWeighted) {
                bestWeighted = weighted
                bestCorr = corr
                best = bpm
            }
        }

        // 4. não dobrar uma balada nem cortar uma música rápida pela metade
        fun strongest(from: Int, to: Int, center: Int): Pair<Int, Double> {
            var at = center
            var corr = 0.0
            for (b in from..to) if (corrs[b] > corr) { corr = corrs[b].toDouble(); at = b }
            return at to corr
        }
        if (best >= 135) {
            val center = Math.round(best / 2.0).toInt()
            val (half, corr) = strongest(max(MIN_SEARCH_BPM, center - 1), min(MAX_SEARCH_BPM, center + 1), center)
            if (corr > bestCorr * 1.12) { best = half; bestCorr = corr }
        } else if (best <= 95) {
            val center = best * 2
            if (center in 150..MAX_SEARCH_BPM) {
                val (twice, corr) = strongest(max(150, center - 1), min(MAX_SEARCH_BPM, center + 1), center)
                if (corr >= bestCorr * 0.92) { best = twice; bestCorr = corr }
            }
        }

        if (candidates == 0 || bestCorr <= 0) return NO_RHYTHM
        val mean = total / candidates
        val peakToMean = if (mean > 0) bestCorr / mean else 0.0
        if (peakToMean < 1.15) return NO_RHYTHM
        val confidence = min(1.0, max(0.1, (peakToMean - 1) / 4))
        return Rhythm(clampBpm(best.toDouble()), Math.round(confidence * 100) / 100.0)
    }

    private fun log2(x: Double) = StrictMath.log(x) / StrictMath.log(2.0)

    private val hann by lazy { FloatArray(FFT_SIZE) { (0.5 * (1 - StrictMath.cos(2 * Math.PI * it / (FFT_SIZE - 1)))).toFloat() } }

    private fun timbre(mono: FloatArray, count: Int, sampleRate: Int): Timbre? {
        if (count < FFT_SIZE) return null
        val frames = min(FFT_FRAMES, max(1, count / (FFT_SIZE / 2)))
        val span = (count - FFT_SIZE).toLong()
        val binHz = sampleRate.toDouble() / FFT_SIZE
        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)
        var energy = 0.0
        var totalPower = 0.0
        var subBass = 0.0
        var muddiness = 0.0
        var sibilance = 0.0
        var magFreq = 0.0
        var magSum = 0.0
        for (frame in 0 until frames) {
            val start = if (frames > 1) (frame * span / (frames - 1)).toInt() else 0
            for (i in 0 until FFT_SIZE) {
                val x = mono[start + i].toDouble()
                energy += x * x
                re[i] = (x * hann[i]).toFloat()
                im[i] = 0f
            }
            fft(re, im)
            for (bin in 1..FFT_SIZE / 2) {
                val r = re[bin].toDouble()
                val m = im[bin].toDouble()
                val p = r * r + m * m
                val mag = sqrt(p)
                val freq = bin * binHz
                totalPower += p
                magFreq += freq * mag
                magSum += mag
                if (freq in 20.0..90.0) subBass += p
                if (freq in 150.0..350.0) muddiness += p
                if (freq in 5000.0..8500.0) sibilance += p
            }
        }
        if (sqrt(energy / (frames * FFT_SIZE)) < 1e-4 || totalPower <= 1e-12) return null
        fun pct(part: Double) = Math.round(min(100.0, max(0.0, part / totalPower * 100)) * 100) / 100.0
        return Timbre(
            subBassPct = pct(subBass),
            muddinessPct = pct(muddiness),
            sibilancePct = pct(sibilance),
            brightnessHz = if (magSum > 1e-12) Math.round(magFreq / magSum * 10) / 10.0 else 0.0,
        )
    }

    /** `fftInPlaceRadix2`: contas em double, guardadas em float a cada passo. */
    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val r = re[i]; re[i] = re[j]; re[j] = r
                val m = im[i]; im[i] = im[j]; im[j] = m
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2 * Math.PI / len
            val stepRe = StrictMath.cos(angle)
            val stepIm = StrictMath.sin(angle)
            val half = len shr 1
            for (i in 0 until n step len) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in i until i + half) {
                    val oddRe = re[k + half].toDouble()
                    val oddIm = im[k + half].toDouble()
                    val tRe = oddRe * wRe - oddIm * wIm
                    val tIm = oddRe * wIm + oddIm * wRe
                    re[k + half] = (re[k] - tRe).toFloat()
                    im[k + half] = (im[k] - tIm).toFloat()
                    re[k] = (re[k] + tRe).toFloat()
                    im[k] = (im[k] + tIm).toFloat()
                    val nextRe = wRe * stepRe - wIm * stepIm
                    wIm = wRe * stepIm + wIm * stepRe
                    wRe = nextRe
                }
            }
            len = len shl 1
        }
    }
}

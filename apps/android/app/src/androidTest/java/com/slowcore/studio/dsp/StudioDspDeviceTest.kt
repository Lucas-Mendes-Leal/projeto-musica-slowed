package com.slowcore.studio.dsp

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Motor nativo da Camada B no aparelho: tom de verdade, teto do limiter e tempo real. */
@RunWith(AndroidJUnit4::class)
class StudioDspDeviceTest {
    private val rate = 48_000
    private val block = 960 // 20 ms, como na passagem

    private fun sine(seconds: Double, freq: Double, amplitude: Double): ShortArray {
        val frames = (seconds * rate).toInt()
        return ShortArray(frames * 2) { i ->
            (amplitude * 32767 * sin(2 * PI * freq * (i / 2) / rate)).roundToInt().toShort()
        }
    }

    private fun processAll(dsp: StudioDsp, audio: ShortArray) {
        val chunk = ShortArray(block * 2)
        var pos = 0
        while (pos < audio.size) {
            val n = minOf(chunk.size, audio.size - pos)
            System.arraycopy(audio, pos, chunk, 0, n)
            dsp.process(chunk, n)
            System.arraycopy(chunk, 0, audio, pos, n)
            pos += n
        }
    }

    /** Frequência pelo número de subidas pelo zero no canal esquerdo. */
    private fun frequency(audio: ShortArray, fromFrame: Int, toFrame: Int): Double {
        var crossings = 0
        for (f in fromFrame + 1 until toFrame) {
            if (audio[(f - 1) * 2] < 0 && audio[f * 2] >= 0) crossings++
        }
        return crossings * rate.toDouble() / (toFrame - fromFrame)
    }

    @Test
    fun blocos_pequenos_tem_menos_atraso_e_mesma_afinacao() {
        StudioDsp(rate, 2, quality = StudioDsp.Quality.LOW_LATENCY).use { dsp ->
            dsp.setPitchSemitones(12f)
            val audio = sine(3.0, 440.0, 0.4)
            val start = System.nanoTime()
            processAll(dsp, audio)
            val loadPercent = (System.nanoTime() - start) / 1e9 / 3.0 * 100
            val latencyMs = dsp.latencyFrames * 1000 / rate
            val freq = frequency(audio, rate, 3 * rate)
            Log.i(TAG, "blocos 60/15: 440 Hz +12 -> ${"%.1f".format(freq)} Hz, atraso $latencyMs ms, carga ${"%.1f".format(loadPercent)} %")
            assertTrue("atraso $latencyMs ms", latencyMs in 1..100)
            assertEquals(880.0, freq, 880.0 * 0.03)
        }
    }

    @Test
    fun anti_chiado_corta_agudos_e_deixa_o_meio() {
        fun rmsAfter(freq: Double): Double {
            StudioDsp(rate, 2).use { dsp ->
                dsp.setLowPassHz(16_000f)
                val audio = sine(1.0, freq, 0.5)
                processAll(dsp, audio)
                var sum = 0.0
                for (i in rate until audio.size) sum += audio[i].toDouble() * audio[i]
                return kotlin.math.sqrt(sum / (audio.size - rate))
            }
        }
        val mid = rmsAfter(1_000.0)
        val high = rmsAfter(20_000.0)
        Log.i(TAG, "anti-chiado 16 kHz: 1 kHz rms ${"%.0f".format(mid)}, 20 kHz rms ${"%.0f".format(high)}")
        assertTrue("1 kHz deve passar", mid > 0.5 * 0.7 * 32767 * 0.95)
        assertTrue("20 kHz deve cair", high < mid * 0.5)
    }

    @Test
    fun tom_zero_eh_passagem_limpa() {
        StudioDsp(rate, 2).use { dsp ->
            val original = sine(1.0, 440.0, 0.5)
            val audio = original.copyOf()
            processAll(dsp, audio)
            assertEquals(0, dsp.latencyFrames)
            var maxDiff = 0
            for (i in audio.indices) maxDiff = maxOf(maxDiff, abs(audio[i] - original[i]))
            assertTrue("diferença máxima $maxDiff", maxDiff <= 1)
        }
    }

    @Test
    fun uma_oitava_acima_dobra_a_frequencia() {
        StudioDsp(rate, 2).use { dsp ->
            dsp.setPitchSemitones(12f)
            val audio = sine(3.0, 440.0, 0.4)
            processAll(dsp, audio)
            assertTrue(dsp.latencyFrames > 0)
            val freq = frequency(audio, rate, 3 * rate) // ignora o 1º segundo (atraso do motor)
            Log.i(TAG, "440 Hz +12 semitons -> ${"%.1f".format(freq)} Hz, atraso ${dsp.latencyFrames * 1000 / rate} ms")
            assertEquals(880.0, freq, 880.0 * 0.03)
        }
    }

    @Test
    fun nightcore_leve_e_slowed_seguem_a_formula() {
        for ((semitones, expected) in listOf(4.274f to 440.0 * 1.28, -2.81f to 440.0 * 0.85)) {
            StudioDsp(rate, 2).use { dsp ->
                dsp.setPitchSemitones(semitones)
                val audio = sine(3.0, 440.0, 0.4)
                processAll(dsp, audio)
                val freq = frequency(audio, rate, 3 * rate)
                Log.i(TAG, "440 Hz ${"%+.2f".format(semitones)} st -> ${"%.1f".format(freq)} Hz (esperado ${"%.1f".format(expected)})")
                assertEquals(expected, freq, expected * 0.03)
            }
        }
    }

    @Test
    fun limiter_segura_menos_1_dbfs() {
        StudioDsp(rate, 2).use { dsp ->
            dsp.setGainDb(12f)
            dsp.setPitchSemitones(4.274f)
            val audio = sine(2.0, 220.0, 0.99)
            processAll(dsp, audio)
            val ceiling = (32768 * 0.8913).toInt() + 1 // -1 dBFS
            val peak = audio.maxOf { abs(it.toInt()) }
            Log.i(TAG, "pico com +12 dB: $peak (teto $ceiling)")
            assertTrue("pico $peak acima do teto $ceiling", peak <= ceiling)
        }
    }

    @Test
    fun processa_bem_mais_rapido_que_o_tempo_real() {
        StudioDsp(rate, 2).use { dsp ->
            dsp.setPitchSemitones(4.274f)
            val audio = sine(10.0, 330.0, 0.4)
            val t0 = SystemClock.elapsedRealtimeNanos()
            processAll(dsp, audio)
            val seconds = (SystemClock.elapsedRealtimeNanos() - t0) / 1e9
            val load = seconds / 10.0 * 100
            Log.i(TAG, "10 s de áudio em ${"%.2f".format(seconds)} s (carga ${"%.1f".format(load)}%)")
            assertTrue("carga $load% alta demais para tempo real", load < 50)
        }
    }

    @Test
    fun valores_fora_da_faixa_nao_quebram() {
        StudioDsp(rate, 2).use { dsp ->
            dsp.setPitchSemitones(Float.NaN)
            dsp.setPitchSemitones(99f)
            dsp.setGainDb(Float.POSITIVE_INFINITY)
            val audio = sine(0.5, 440.0, 0.3)
            processAll(dsp, audio)
        }
        val closed = StudioDsp(rate, 2)
        closed.close()
        closed.process(ShortArray(4), 4) // depois de fechar: ignora, sem travar
    }

    private companion object {
        const val TAG = "StudioDspTest"
    }
}

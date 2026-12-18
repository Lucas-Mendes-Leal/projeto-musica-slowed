package com.slowcore.core.audio

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N4.7b: o "mesmo volume" do app nativo contra o do app antigo. Os valores vêm de
 * `packages/audio-reference/reference/loudness-web.json`, que um teste do TypeScript gera e confere com o
 * código real (`rainTextures.ts`). Os sinais são refeitos aqui pelas mesmas regras.
 */
class TrackLoudnessParityTest {
    private val reference = JSONObject(
        File(System.getProperty("slowcore.referenceDir") ?: "../../../../packages/audio-reference/reference", "loudness-web.json").readText(),
    )

    @Test
    fun measureEqualsTheOldApp() {
        val signals = reference.getJSONArray("signals")
        assertTrue("sem sinais na referência", signals.length() >= 10)
        for (i in 0 until signals.length()) {
            val s = signals.getJSONObject(i)
            val id = s.getString("id")
            val rate = s.getInt("rate")
            val channels = s.getInt("channels")
            val tolerance = s.getDouble("toleranceLu")
            val samples = render(s, rate, channels)
            // aos pedaços de tamanhos variados, como o decodificador entrega
            val meter = TrackLoudness.Meter(rate, channels)
            val frames = samples.size / channels
            var at = 0
            var chunk = 1
            while (at < frames) {
                val n = minOf(chunk, frames - at)
                meter.add(samples, at * channels, n)
                at += n
                chunk = chunk * 3 + 7
            }
            val got = meter.result()
            val wantLufs = s.getDouble("webLufs")
            val wantPeak = s.getDouble("webPeak")
            println("$id: ${"%.6f".format(got.lufs)} LUFS (app antigo ${"%.6f".format(wantLufs)}), pico ${"%.4f".format(got.peak)}")
            assertEquals("$id: LUFS", wantLufs, got.lufs, tolerance)
            assertEquals("$id: pico", wantPeak, got.peak, if (rate == s.getInt("webRate")) 0.0 else 2e-3)
            assertEquals("$id: ganho", s.getDouble("webGainDb"), TrackLoudness.gainDb(got.lufs, got.peak), tolerance + 1e-9)
        }
    }

    @Test
    fun gainEqualsTheOldApp() {
        val gains = reference.getJSONArray("gains")
        for (i in 0 until gains.length()) {
            val g = gains.getJSONObject(i)
            val lufs = if (g.isNull("lufs")) null else g.getDouble("lufs")
            val peak = if (g.isNull("peak")) null else g.getDouble("peak")
            assertEquals("ganho para $lufs LUFS e pico $peak", g.getDouble("gainDb"), TrackLoudness.gainDb(lufs, peak), 0.0)
        }
        assertEquals(140, gains.length())
        assertEquals(1.0, TrackLoudness.gainLinear(-20.0, 0.1, enabled = false), 0.0)
        assertEquals(1.0, TrackLoudness.gainLinear(null, null), 0.0)
        assertEquals(Math.pow(10.0, 6.0 / 20), TrackLoudness.gainLinear(-20.0, 0.1), 1e-15)
    }

    @Test
    fun int16InputIsTheSameAsFloat() {
        val shorts = ShortArray(48000 * 2) { ((if (it % 2 == 0) 1 else -1) * ((it * 37) % 20000)).toShort() }
        val a = TrackLoudness.Meter(48000, 2).apply { add(shorts, shorts.size) }.result()
        val b = TrackLoudness.Meter(48000, 2).apply { add(FloatArray(shorts.size) { shorts[it] / 32768f }) }.result()
        assertEquals(b, a)
    }

    @Test
    fun labelLikeTheOldButton() {
        assertEquals("+2,1 dB", TrackLoudness.gainLabel(2.06))
        assertEquals("-7,9 dB", TrackLoudness.gainLabel(-7.94))
        assertEquals("0,0 dB", TrackLoudness.gainLabel(0.0))
        assertEquals("0,0 dB", TrackLoudness.gainLabel(-0.04))
        assertEquals("+0,1 dB", TrackLoudness.gainLabel(0.05))
        assertEquals("+6,0 dB", TrackLoudness.gainLabel(6.0))
    }

    /** As regras de `loudnessReference.test.ts`: seno com StrictMath.sin, sorteio de 32 bits e silêncio. */
    private fun render(s: JSONObject, rate: Int, channels: Int): FloatArray {
        val parts = s.getJSONArray("parts")
        val lengths = (0 until parts.length()).map { Math.round(parts.getJSONObject(it).getDouble("seconds") * rate).toInt() }
        val total = lengths.sum()
        val out = FloatArray(total * channels)
        for (ch in 0 until channels) {
            var at = 0
            for (p in 0 until parts.length()) {
                val part = parts.getJSONObject(p)
                val n = lengths[p]
                when (part.getString("type")) {
                    "sine" -> {
                        val hz = part.getDouble("hz")
                        val amp = part.getDouble("amp")
                        for (i in 0 until n) out[(at + i) * channels + ch] = (amp * StrictMath.sin(2 * Math.PI * hz * i / rate)).toFloat()
                    }
                    "noise" -> {
                        val amp = part.getDouble("amp")
                        var seed = (part.getLong("seed") + ch * 1000L) and 0xFFFFFFFFL
                        for (i in 0 until n) {
                            seed = (seed * 1664525L + 1013904223L) % 4294967296L
                            out[(at + i) * channels + ch] = (amp * (seed / 4294967296.0 * 2 - 1)).toFloat()
                        }
                    }
                }
                at += n
            }
        }
        return out
    }
}

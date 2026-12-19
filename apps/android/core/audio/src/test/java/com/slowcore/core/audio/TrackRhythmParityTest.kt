package com.slowcore.core.audio

import java.io.File
import kotlin.math.abs
import kotlin.math.max
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N4.10a: o ritmo e o timbre do app nativo contra os do app antigo. Os valores vêm de
 * `packages/audio-reference/reference/analysis-web.json`, que um teste do TypeScript gera e confere com o
 * código real (`bpmEstimator.ts`). Os sinais são refeitos aqui pelas mesmas regras.
 */
class TrackRhythmParityTest {
    private val reference = JSONObject(
        File(System.getProperty("slowcore.referenceDir") ?: "../../../../packages/audio-reference/reference", "analysis-web.json").readText(),
    )

    @Test
    fun rhythmAndTimbreEqualTheOldApp() {
        val signals = reference.getJSONArray("signals")
        assertTrue("sem sinais na referência", signals.length() >= 20)
        var worstPct = 0.0
        var worstHz = 0.0
        for (i in 0 until signals.length()) {
            val s = signals.getJSONObject(i)
            val id = s.getString("id")
            val rate = s.getInt("rate")
            val channels = s.getInt("channels")
            val samples = render(s, rate, channels)
            val frames = samples.size / channels
            val collector = TrackRhythm.Collector(rate, channels, frames.toLong(), s.getInt("webRate"))
            // aos pedaços de tamanhos variados, como o decodificador entrega
            var at = 0
            var chunk = 1
            var completedAt = -1
            while (at < frames) {
                val n = minOf(chunk, frames - at)
                if (collector.add(samples.copyOfRange(at * channels, (at + n) * channels))) {
                    assertEquals("$id: avisou duas vezes", -1, completedAt)
                    completedAt = at + n
                }
                at += n
                chunk = (chunk * 3 + 7) % 5000
            }
            val got = collector.result()
            val web = s.getJSONObject("web")
            val sameRate = rate == s.getInt("webRate")
            println("$id: $got")
            assertEquals("$id: BPM", if (web.isNull("bpm")) null else web.getInt("bpm"), got.rhythm.bpm)
            assertEquals("$id: confiança", web.getDouble("confidence"), got.rhythm.confidence, if (sameRate) 1e-9 else 0.02)
            if (web.isNull("timbre")) {
                assertNull("$id: timbre", got.timbre)
            } else {
                val want = web.getJSONObject("timbre")
                val t = got.timbre!!
                val pct = if (sameRate) 1e-9 else 0.1
                val hz = if (sameRate) 1e-9 else 10.0 // o arquivo não tem os agudos acima da metade da taxa dele
                assertEquals("$id: subgrave", want.getDouble("subBassPct"), t.subBassPct, pct)
                assertEquals("$id: embolado", want.getDouble("muddinessPct"), t.muddinessPct, pct)
                assertEquals("$id: sibilância", want.getDouble("sibilancePct"), t.sibilancePct, pct)
                assertEquals("$id: brilho", want.getDouble("brightnessHz"), t.brightnessHz, hz)
                if (!sameRate) {
                    worstPct = max(worstPct, abs(want.getDouble("subBassPct") - t.subBassPct))
                    worstPct = max(worstPct, abs(want.getDouble("muddinessPct") - t.muddinessPct))
                    worstPct = max(worstPct, abs(want.getDouble("sibilancePct") - t.sibilancePct))
                    worstHz = max(worstHz, abs(want.getDouble("brightnessHz") - t.brightnessHz))
                }
            }
            // numa música comprida, o resultado sai quando os 45 s acabam, não no fim
            if (s.getDouble("seconds") > 50) assertTrue("$id: completo em $completedAt de $frames", completedAt in 1 until frames * 6 / 10)
        }
        println("taxa diferente da do app antigo: até ${"%.2f".format(worstPct)} ponto nas faixas e ${"%.1f".format(worstHz)} Hz no brilho")
    }

    @Test
    fun halfAndDoubleEqualTheOldButtons() {
        val cases = reference.getJSONArray("halfDouble")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            assertEquals(c.getInt("half"), TrackRhythm.halve(c.getInt("bpm")))
            assertEquals(c.getInt("double"), TrackRhythm.double(c.getInt("bpm")))
        }
        assertEquals(9, cases.length())
    }

    @Test
    fun wrongOrMissingDurationStillWorks() {
        val s = signal("batida-120")
        val samples = render(s, 44100, 2)
        val want = s.getJSONObject("web").getInt("bpm")
        // sem duração, duração menor e maior que a música
        for (declared in listOf(0L, 44100L * 3, 44100L * 13)) {
            val c = TrackRhythm.Collector(44100, 2, declared)
            c.add(samples)
            assertEquals("duração escrita $declared", want, c.result().rhythm.bpm)
        }
    }

    @Test
    fun int16InputIsTheSameAsFloat() {
        val shorts = ShortArray(48000 * 6) { ((if (it % 24000 < 2000) 9000 else 300) * (if (it % 90 < 45) 1 else -1)).toShort() }
        val a = TrackRhythm.Collector(48000, 2, 0).apply { add(shorts, shorts.size) }.result()
        val b = TrackRhythm.Collector(48000, 2, 0).apply { add(FloatArray(shorts.size) { shorts[it] / 32768f }) }.result()
        assertEquals(b, a)
        assertTrue(a.timbre != null)
    }

    private fun signal(id: String): JSONObject {
        val all: JSONArray = reference.getJSONArray("signals")
        return (0 until all.length()).map { all.getJSONObject(it) }.first { it.getString("id") == id }
    }

    /** As regras de `analysisReference.test.ts`: soma das camadas em double, guardada em float. */
    private fun render(s: JSONObject, rate: Int, channels: Int): FloatArray {
        val n = Math.round(s.getDouble("seconds") * rate).toInt()
        val layers = s.getJSONArray("layers")
        val out = FloatArray(n * channels)
        for (ch in 0 until channels) {
            val sum = DoubleArray(n)
            for (k in 0 until layers.length()) {
                val l = layers.getJSONObject(k)
                val amp = l.getDouble("amp")
                when (l.getString("type")) {
                    "sine" -> {
                        val hz = l.getDouble("hz")
                        for (i in 0 until n) sum[i] += amp * StrictMath.sin(2 * Math.PI * hz * i / rate)
                    }
                    "noise" -> {
                        var seed = (l.getLong("seed") + ch * 1000L) and 0xFFFFFFFFL
                        for (i in 0 until n) {
                            seed = (seed * 1664525L + 1013904223L) % 4294967296L
                            sum[i] += amp * (seed / 4294967296.0 * 2 - 1)
                        }
                    }
                    "hits" -> {
                        val length = Math.round(l.getDouble("seconds") * rate).toInt()
                        var hit = 0
                        while (true) {
                            val at = (l.getDouble("offset") + hit++ * l.getDouble("every")) * 60 / l.getDouble("bpm")
                            val start = Math.round(at * rate).toInt()
                            if (start >= n || at >= l.getDouble("to")) break
                            if (at < l.getDouble("from")) continue
                            for (j in 0 until minOf(length, n - start)) {
                                val t = j.toDouble() / rate
                                sum[start + j] += amp * StrictMath.sin(2 * Math.PI * l.getDouble("hz") * t) * StrictMath.exp(-t / l.getDouble("decay"))
                            }
                        }
                    }
                }
            }
            for (i in 0 until n) out[i * channels + ch] = sum[i].toFloat()
        }
        return out
    }

    @Test
    fun analysisStartsWhereTheDecodedSongSays() {
        // medido no moto g05: Opus em WebM (312 quadros descartados) e AAC em MP4
        assertEquals(6_187_848L, TrackRhythm.decodedFrames(6_188_208, 960, 312))
        assertEquals(14_192_328L, TrackRhythm.decodedFrames(14_192_688, 960, 312))
        assertEquals(11_739_136L, TrackRhythm.decodedFrames(11_739_155, 1024, 0))
        assertEquals(10_227_712L, TrackRhythm.decodedFrames(10_227_716, 1024, 0))
        assertEquals(0L, TrackRhythm.decodedFrames(0, 960, 312))
    }
}

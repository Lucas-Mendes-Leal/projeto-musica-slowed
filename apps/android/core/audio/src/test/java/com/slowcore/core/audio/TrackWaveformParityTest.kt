package com.slowcore.core.audio

import java.io.File
import kotlin.math.abs
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** N5.1c: as 120 barras contra as do app antigo (`waveformReference.test.ts` gera os casos). */
class TrackWaveformParityTest {
    private val waves = JSONObject(File("../../../../packages/audio-reference/reference/waveform.json").readText()).getJSONArray("waves")

    /** O mesmo gerador do teste em TypeScript. */
    private fun signal(frames: Int, channels: Int, start: Int): ShortArray {
        var seed = start
        fun random(): Int {
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            return seed
        }
        val out = ShortArray(frames * channels)
        var level = 0
        for (f in 0 until frames) {
            if (f % 997 == 0) level = (random() shr 8) % 32768
            for (c in 0 until channels) out[f * channels + c] = ((random() shr 8) % (2 * level + 1) - level).toShort()
        }
        return out
    }

    private fun collect(pcm: ShortArray, channels: Int, expected: Long): IntArray {
        val collector = TrackWaveform.Collector(channels, expected)
        val chunk = 4096 * channels + channels
        for (at in pcm.indices step chunk) {
            val part = pcm.copyOfRange(at, minOf(at + chunk, pcm.size))
            collector.add(part, part.size)
        }
        return collector.result()
    }

    @Test
    fun barsEqualTheOldApp() {
        for (i in 0 until waves.length()) {
            val w = waves.getJSONObject(i)
            val frames = w.getInt("frames")
            val channels = w.getInt("channels")
            val want = w.getJSONArray("peaks").let { a -> IntArray(a.length()) { a.getInt(it) } }
            val pcm = signal(frames, channels, w.getInt("seed"))
            assertArrayEquals("$frames quadros", want, collect(pcm, channels, frames.toLong()))
            // sem saber o tamanho, ou com ele errado no arquivo, a onda continua praticamente a mesma
            for (expected in listOf(0L, frames - 400L, frames + 5000L)) {
                val got = collect(pcm, channels, expected.coerceAtLeast(0))
                if (frames <= 61440) assertArrayEquals("$frames quadros, esperados $expected", want, got)
                // aqui entram todos os quadros, e no app antigo 1 a cada tantos; e uma barra pode pegar a ponta da
                // vizinha, que neste sinal muda de volume de repente. Por isso vale a média (2%)
                val average = want.indices.sumOf { abs(want[it] - got[it]) } / want.size.toDouble()
                assertTrue("$frames quadros, esperados $expected: média $average", average <= 20)
            }
        }
    }

    @Test
    fun silenceAndNothing() {
        assertArrayEquals(IntArray(120), collect(ShortArray(0), 2, 0))
        assertArrayEquals(IntArray(120), collect(ShortArray(200_000), 2, 100_000))
        // o menor valor de 16 bits não vira negativo
        assertEquals(1000, collect(ShortArray(120) { Short.MIN_VALUE }, 1, 120).min())
    }

    @Test
    fun textRoundTrip() {
        val bars = IntArray(120) { it * 1000 / 119 }
        assertArrayEquals(bars, TrackWaveform.decode(TrackWaveform.encode(bars)))
        listOf(null, "", "zz".repeat(120), "!!".repeat(120), "00".repeat(119)).forEach { assertEquals(null, TrackWaveform.decode(it)) }
    }
}

package com.slowcore.core.audio

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N7.5: a escuta do Intérprete, com uma batida de 120 por minuto gerada aqui: fraca até os 16 s e forte depois. */
class SongEarTest {
    private fun song(rate: Int, channels: Int, seconds: Int = 32): ShortArray {
        val noise = Random(3)
        val out = ShortArray(rate * seconds * channels)
        for (i in 0 until rate * seconds) {
            val t = i / rate.toDouble()
            val beat = (t / 0.5).toInt()
            val since = t - beat * 0.5
            val kick = if (beat % 2 == 0) sin(2 * PI * 58 * since) * exp(-since * 14) else 0.0
            val snare = if (beat % 2 == 1) (noise.nextDouble() * 2 - 1) * exp(-since * 26) * 0.7 else 0.0
            val pad = sin(2 * PI * 220 * t) * 0.08
            val v = (kick + snare + pad) * if (t < 16) 0.12 else 0.85
            for (c in 0 until channels) out[i * channels + c] = (v * 32000).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun hear(samples: ShortArray, rate: Int, channels: Int): SongMap? {
        val ear = SongEar(rate, channels)
        // aos pedaços, como o decodificador entrega
        for (from in samples.indices step 4096 * channels) {
            val piece = samples.copyOfRange(from, minOf(samples.size, from + 4096 * channels))
            ear.add(piece, piece.size)
        }
        return ear.result()
    }

    @Test
    fun `acha o pulso, as batidas e onde a musica cresce`() {
        val map = hear(song(44100, 2), 44100, 2)!!
        assertEquals(32.0, map.seconds, 0.05)
        assertEquals(120.0, map.bpm, 1.5)
        val steps = map.beats.toList().zipWithNext { a, b -> b - a }
        assertTrue("batidas a ${steps.average()} s", abs(steps.average() - 0.5) < 0.01)
        // as pancadas caem em cima das batidas de verdade
        assertTrue(map.hits.size > 40)
        val off = map.hits.filter { h -> abs(h.at / 0.5 - Math.round(h.at / 0.5)) * 0.5 >= 0.04 }
        assertEquals(off.joinToString { "${it.at} (${it.strength})" }, 0, off.size)
        assertTrue("o bumbo e a caixa são diferentes", map.hits.map { it.kind }.toSet().size > 1)
        assertTrue("a virada aos 16 s", map.parts.any { abs(it.from - 16) < 1.5 })
        assertTrue(map.force[250] > map.force[80])
    }

    @Test
    fun `o numero de canais e a taxa do arquivo nao mudam o que se ouve`() {
        val a = hear(song(44100, 2), 44100, 2)!!
        val b = hear(song(48000, 1), 48000, 1)!!
        assertEquals(a.bpm, b.bpm, 0.5)
        assertEquals(a.beats.size.toDouble(), b.beats.size.toDouble(), 1.0)
    }

    @Test
    fun `silencio, musica curta e escuta cancelada nao dao nada`() {
        assertNull(hear(ShortArray(44100 * 20), 44100, 1))
        assertNull(hear(song(44100, 1, seconds = 5), 44100, 1))
        val ear = SongEar(44100, 1)
        song(44100, 1).let { ear.add(it, it.size) }
        assertNull(ear.result(isCancelled = { true }))
    }

    @Test
    fun `guarda e le de volta sem mudar nada`() {
        val map = hear(song(44100, 1), 44100, 1)!!
        val bytes = ByteArrayOutputStream().also { DataOutputStream(it).use { out -> SongMapFile.write(map, out) } }.toByteArray()
        val back = SongMapFile.read(DataInputStream(ByteArrayInputStream(bytes)))!!
        assertEquals(map.bpm, back.bpm, 0.0)
        assertArrayEquals(map.beats, back.beats, 0.0)
        assertEquals(map.hits.map { Triple(it.at, it.kind, it.strength) }, back.hits.map { Triple(it.at, it.kind, it.strength) })
        assertEquals(map.parts.map { listOf(it.from, it.to, it.loud, it.rough, it.density, it.bass) }, back.parts.map { listOf(it.from, it.to, it.loud, it.rough, it.density, it.bass) })
        assertArrayEquals(map.force, back.force)
        assertArrayEquals(map.tone, back.tone)
        bytes[3] = 99 // outra versão
        assertNull(SongMapFile.read(DataInputStream(ByteArrayInputStream(bytes))))
    }
}

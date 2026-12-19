package com.slowcore.core.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** N4.10c: tamanho, cabeçalho, volume e nome do arquivo exportado, como no app antigo. */
class WavFormatTest {
    /** O tamanho de todas as gravações que o motor web fez com `renderAudioOffline`. */
    @Test
    fun lengthEqualsTheOldExporter() {
        val table = File(System.getProperty("slowcore.referenceDir") ?: "../../../../packages/audio-reference/reference", "full-settings.tsv")
        val lines = table.readLines().filter { it.isNotBlank() }
        val header = lines.first().split('\t')
        val rows = lines.drop(1).map { header.zip(it.split('\t')).toMap() }
        // o Normal sai do tamanho da música: é o tamanho do sinal
        val input = rows.filter { it["bypass"] == "1" }.associate { (it["signal"] to it["rate"]) to it.getValue("frames").toLong() }
        var checked = 0
        for (r in rows) {
            val frames = input[r["signal"] to r["rate"]] ?: continue
            val settings = EngineSettings(
                speed = r.getValue("speed").toFloat(), detuneCents = r.getValue("cents").toFloat(),
                effectsOn = r["bypass"] != "1", reverbRoom = r.getValue("room"), reverbWet = r.getValue("wet").toDouble(),
            )
            assertEquals(r["key"], r.getValue("frames").toLong(), WavFormat.totalFrames(frames, r.getValue("rate").toInt(), settings))
            checked++
        }
        assertTrue("só $checked gravações", checked > 1000)
    }

    @Test
    fun headerAndSamples() {
        val h = ByteBuffer.wrap(WavFormat.header(48_000, 48_000)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(44, h.capacity())
        assertEquals("RIFF", String(h.array(), 0, 4))
        assertEquals(36 + 192_000, h.getInt(4))
        assertEquals(1, h.getShort(20).toInt())
        assertEquals(2, h.getShort(22).toInt())
        assertEquals(48_000, h.getInt(24))
        assertEquals(192_000, h.getInt(28))
        assertEquals(4, h.getShort(32).toInt())
        assertEquals(16, h.getShort(34).toInt())
        assertEquals("data", String(h.array(), 36, 4))
        assertEquals(192_000, h.getInt(40))
        assertEquals(listOf(-32768, -32768, -16384, 0, 16384, 32767, 32767, 0), listOf(-2f, -1f, -0.5f, 0f, 0.5f, 1f, 2f, Float.NaN).map { WavFormat.toPcm16(it).toInt() })
        assertEquals(0.891251f, 0.5f * WavFormat.gainFor(0.5f), 1e-5f)
        assertEquals(1f, WavFormat.gainFor(0f), 0f)
    }

    @Test
    fun fileNameEqualsTheOldApp() {
        assertEquals("Minha-Musica-slowed-reverb+bass-boost+rain.wav", WavFormat.fileName(" Minha  Musica ", "slowed-reverb", listOf("bass-boost", "rain")))
        assertEquals("a-b-c-normal.wav", WavFormat.fileName("a/b:?c", "normal", emptyList()))
        assertEquals("musica-nightcore.wav", WavFormat.fileName("  ", "nightcore", emptyList()))
        assertTrue(WavFormat.fileName("é".repeat(300), "slowed-reverb", listOf("concert-hall", "vintage-radio")).toByteArray().size < 255)
    }
}

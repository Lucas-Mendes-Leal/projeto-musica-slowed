package com.slowcore.core.audio

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.10c no aparelho. Com `-e signalsDir <pasta>` e o `full-settings.tsv` dentro dela, exporta a música de teste
 * em todos os efeitos para `files/export`; `packages/audio-reference/scripts/compare-export.mjs` confere os
 * arquivos no PC contra os do exportador do app antigo (`renderAudioOffline` no Chrome).
 */
@RunWith(AndroidJUnit4::class)
class TrackExporterDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun normalKeepsTheMusicAndOnlyChangesTheVolume() {
        val rate = 44100
        val pcm = ShortArray(rate * 2 * 2) { (8000 * Math.sin(it / 2 * 0.0626 * (1 + it % 2))).toInt().toShort() }
        val song = wav("exportar-normal.wav", pcm, rate)
        val temp = File(context.cacheDir, "exportar.tmp")
        val r = TrackExporter.render(context, Uri.fromFile(song), EngineSettings(), temp)!!
        assertEquals((pcm.size / 2).toLong(), r.frames)
        val out = File(context.cacheDir, "exportado.wav")
        assertTrue(out.outputStream().use { TrackExporter.writeWav(r, it) })
        val gain = WavFormat.gainFor(r.peak)
        assertArrayEquals(ShortArray(pcm.size) { WavFormat.toPcm16(pcm[it] / 32768f * gain) }, samples(out))
        assertEquals(44L + pcm.size * 2, out.length())
        listOf(song, temp, out).forEach { it.delete() }
    }

    @Test
    fun cancelStopsInTheMiddle() {
        val song = wav("exportar-cancelar.wav", ShortArray(44100 * 2 * 20), 44100)
        val temp = File(context.cacheDir, "exportar2.tmp")
        val out = File(context.cacheDir, "cancelado.wav")
        var progress = 0f
        val r = TrackExporter.render(context, Uri.fromFile(song), EngineSettings(), temp, onProgress = { progress = it }, isCancelled = { progress > 0.2f })
        assertNull(r)
        assertTrue("parou em $progress", progress in 0.2f..0.8f)
        val done = TrackExporter.render(context, Uri.fromFile(song), EngineSettings(), temp)!!
        assertFalse(out.outputStream().use { TrackExporter.writeWav(done, it) { true } })
        listOf(song, temp, out).forEach { it.delete() }
    }

    @Test
    fun exportsForTheComparison() {
        val dir = InstrumentationRegistry.getArguments().getString("signalsDir") ?: return // só quando pedido
        val lines = File(dir, "full-settings.tsv").readLines().filter { it.isNotBlank() }
        val header = lines.first().split('\t')
        val rows = lines.drop(1).map { header.zip(it.split('\t')).toMap() }
            .filter { it["signal"] == "music" && it["wav"] == "1" && (it["ambiences"] == "-" || it["preset"] == "slowed-reverb") }
        val folder = File(context.filesDir, "export").apply { deleteRecursively(); mkdirs() }
        val rain = RainTextures(context.assets, context.cacheDir)
        val temp = File(context.cacheDir, "exportar3.tmp")
        var music = 0.0
        var spent = 0.0
        for (r in rows) {
            fun d(name: String) = r.getValue(name).toDouble()
            val settings = EngineSettings(
                speed = d("speed").toFloat(), detuneCents = d("cents").toFloat(), effectsOn = r["bypass"] != "1",
                highPassHz = d("highPassHz").toFloat(), lowPassHz = d("lowPassHz").toFloat(),
                bassBoostDb = d("bassDb").toFloat(), midGainDb = d("midDb").toFloat(), trebleGainDb = d("trebleDb").toFloat(),
                saturation = d("saturation"), reverbRoom = r.getValue("room"), reverbWet = d("wet"),
                pan8d = r["pan8d"] == "1", pan8dRateHz = d("pan8dRateHz"), wowFlutter = d("wow"), tapeHiss = d("hiss"),
                rainLevel = d("rain"), stormLevel = d("storm"),
            )
            val song = File(dir, "${r["rate"]}/music.wav")
            val t0 = System.nanoTime()
            val done = TrackExporter.render(context, Uri.fromFile(song), settings, temp, rain, r["musicLufs"]?.toDoubleOrNull())!!
            File(folder, r.getValue("key").replace('/', '~') + ".wav").outputStream().use { TrackExporter.writeWav(done, it) }
            spent += (System.nanoTime() - t0) / 1e9
            music += done.seconds
            assertEquals(r["key"], r.getValue("frames").toLong(), done.frames)
        }
        temp.delete()
        println("exportados ${rows.size} arquivos: ${"%.0f".format(music)} s de som em ${"%.0f".format(spent)} s")
        assertTrue("só ${rows.size}", rows.size >= 38)
    }

    private fun samples(wav: File): ShortArray {
        val raw = wav.readBytes()
        return ShortArray((raw.size - 44) / 2).also { ByteBuffer.wrap(raw, 44, raw.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    private fun wav(name: String, pcm: ShortArray, rate: Int): File {
        val b = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.asShortBuffer().put(pcm)
        return File(context.cacheDir, name).apply { writeBytes(WavFormat.header(pcm.size / 2L, rate) + b.array()) }
    }
}

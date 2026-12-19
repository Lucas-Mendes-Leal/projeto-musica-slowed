package com.slowcore.core.audio

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.10a no aparelho: o ritmo e o timbre pelo decodificador do Android. Com `-e signalsDir <pasta>` e o
 * `analysis-web.json` dentro dela, confere os sinais de teste em 48 kHz contra o app antigo.
 */
@RunWith(AndroidJUnit4::class)
class TrackAnalysisDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun rhythmComesBeforeTheEndOfALongSong() {
        val rate = 44100
        val seconds = 120
        val file = beatWav("batida-longa.wav", bpm = 100, seconds = seconds, rate = rate)
        var early: TrackRhythm.Result? = null
        var earlyMs = 0.0
        var calls = 0
        val t0 = System.nanoTime()
        val got = TrackAnalyzer.analyze(context, Uri.fromFile(file), onRhythm = {
            early = it
            calls++
            earlyMs = (System.nanoTime() - t0) / 1e6
        })
        val totalMs = (System.nanoTime() - t0) / 1e6
        file.delete()
        assertNotNull("não analisou", got)
        println("ritmo de uma música de $seconds s: ${got!!.rhythm} em ${"%.0f".format(earlyMs)} ms, tudo em ${"%.0f".format(totalMs)} ms")
        assertEquals("avisos", 1, calls)
        assertEquals("o aviso é o resultado final", early, got.rhythm)
        assertEquals(100.0, got.rhythm.rhythm.bpm!!.toDouble(), 1.0)
        assertTrue("o ritmo só saiu no fim", earlyMs < totalMs * 0.75)
    }

    @Test
    fun referenceSignalsEqualTheOldApp() {
        val dir = InstrumentationRegistry.getArguments().getString("signalsDir") ?: return // só quando pedido
        val files = JSONObject(File(dir, "analysis-web.json").readText()).getJSONArray("files")
        var checked = 0
        for (i in 0 until files.length()) {
            val f = files.getJSONObject(i)
            val rate = f.getInt("rate")
            if (rate != TrackRhythm.ANALYSIS_RATE) continue // o app antigo converte; conferido no PC (TrackRhythmParityTest)
            val id = f.getString("id")
            val got = TrackAnalyzer.analyze(context, Uri.fromFile(File(dir, "$rate/$id.wav")))!!.rhythm
            val web = f.getJSONObject("web")
            assertEquals("$id: BPM", if (web.isNull("bpm")) null else web.getInt("bpm"), got.rhythm.bpm)
            assertEquals("$id: confiança", web.getDouble("confidence"), got.rhythm.confidence, 1e-9)
            val t = web.optJSONObject("timbre")
            val want = t?.let {
                TrackRhythm.Timbre(it.getDouble("subBassPct"), it.getDouble("muddinessPct"), it.getDouble("sibilancePct"), it.getDouble("brightnessHz"))
            }
            assertEquals("$id: timbre", want, got.timbre)
            checked++
        }
        println("sinais de teste com o ritmo e o timbre do app antigo: $checked")
        assertEquals(13, checked)
    }

    private fun beatWav(name: String, bpm: Int, seconds: Int, rate: Int): File {
        val data = rate * seconds * 4
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate)
        b.putInt(rate * 4).putShort(4).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        val beat = rate * 60.0 / bpm
        for (i in 0 until rate * seconds) {
            val t = (i % beat) / rate
            val s = (20000 * sin(2 * PI * 65 * t) * exp(-t / 0.035)).toInt().toShort()
            b.putShort(s).putShort(s)
        }
        return File(context.cacheDir, name).apply { writeBytes(b.array()) }
    }
}

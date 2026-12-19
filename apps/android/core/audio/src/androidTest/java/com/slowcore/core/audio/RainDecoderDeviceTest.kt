package com.slowcore.core.audio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.8b no aparelho: o decodificador de Opus do Android abre a chuva e a tempestade como o Chrome (etapa
 * `stages/texture` da referência, a 48 kHz, a taxa do arquivo, sem conversão): o mesmo tamanho, sem nenhum
 * quadro de atraso e com diferença de no máximo -65 dB (o decodificador do Android faz a conta dele e
 * entrega em 16 bits). Precisa da pasta das texturas do Chrome:
 * `-e textureDir /data/local/tmp/slowcore-n48b/stages/48000/texture`.
 */
@RunWith(AndroidJUnit4::class)
class RainDecoderDeviceTest {
    @Test
    fun rainDecodesLikeChrome() {
        val dir = InstrumentationRegistry.getArguments().getString("textureDir")
        assumeTrue("sem -e textureDir", dir != null)
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val failures = mutableListOf<String>()
        for (kind in RainTextures.Kind.entries) {
            val name = kind.name.lowercase()
            val chrome = readFloatWav(File(dir, "kind$name/music.wav"))
            val ours = RainTextures.decode(assets, kind.assetPath)
            val padded = RainTextures.decodeWithPadding(assets, kind.assetPath)
            val paddingPeak = (ours.pcm.size until padded.pcm.size).maxOfOrNull { abs(padded.pcm[it].toInt()) } ?: 0
            println("$name: ${padded.frames - ours.frames} quadros de enchimento cortados, pico $paddingPeak em 32768")
            assertEquals("$name: canais", 2, ours.channels)
            assertEquals("$name: taxa", 48000, ours.sampleRate)
            // o atraso que dá a menor diferença, num trecho do meio (deve ser 0)
            val from = chrome.size / 4 * 2
            val best = (-700..700).minByOrNull { lag ->
                var sum = 0.0
                for (i in from until from + 8000) {
                    val e = chrome[i] - ours.pcm[i + lag * 2] / 32768.0
                    sum += e * e
                }
                sum
            }!!
            var peak = 0.0
            var worst = 0.0
            var worstAt = 0
            var energy = 0.0
            var error = 0.0
            for (i in 0 until minOf(chrome.size, ours.pcm.size)) {
                val e = chrome[i] - ours.pcm[i] / 32768.0
                peak = maxOf(peak, abs(chrome[i].toDouble()))
                if (abs(e) > worst) {
                    worst = abs(e)
                    worstAt = i / 2
                }
                energy += chrome[i].toDouble() * chrome[i]
                error += e * e
            }
            val report = "$name: Chrome ${chrome.size / 2} quadros, Android ${ours.frames}; atraso $best; pior diferença " +
                "${"%.2f".format(worst * 32768)} passos de 16 bits (quadro $worstAt, ${"%.1f".format(20 * log10(worst / peak))} dB do pico); " +
                "energia da diferença ${"%.1f".format(10 * log10(error / energy))} dB"
            println(report)
            if (ours.frames != chrome.size / 2 || best != 0 || 20 * log10(worst / peak) > -65 || 10 * log10(error / energy) > -65) failures += report
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** WAV float de 32 bits estéreo (o formato das gravações do Chrome). */
    private fun readFloatWav(file: File): FloatArray {
        val buffer = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        var at = 12
        while (true) {
            val id = String(buffer.array(), at, 4, Charsets.US_ASCII)
            val size = buffer.getInt(at + 4)
            if (id == "data") {
                buffer.position(at + 8)
                return FloatArray(size / 4).also { buffer.asFloatBuffer().get(it) }
            }
            at += 8 + size + (size and 1)
        }
    }
}

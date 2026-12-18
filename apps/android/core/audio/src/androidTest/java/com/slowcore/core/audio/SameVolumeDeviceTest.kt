package com.slowcore.core.audio

import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.7b no aparelho: a análise de um arquivo pelo decodificador do Android dá a mesma medida que a conta
 * direta, e numa fila de 2 faixas pelo ExoPlayer cada uma toca com o seu ganho, trocando no quadro exato.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class SameVolumeDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun analyzerMeasuresTheFileLikeTheMeter() {
        for (rate in listOf(44100, 48000)) {
            val file = toneWav("medida-$rate.wav", 997.0, seconds = 5, amplitude = 0.5, rate = rate)
            val t0 = System.nanoTime()
            val got = TrackAnalyzer.analyze(context, Uri.fromFile(file))
            val ms = (System.nanoTime() - t0) / 1e6
            assertNotNull("não mediu o arquivo de $rate Hz", got)
            val pcm = readPcm(file)
            val want = TrackLoudness.Meter(rate, 2).apply { add(pcm, pcm.size) }.result()
            println("medida pelo decodificador ($rate Hz): ${"%.4f".format(got!!.lufs)} LUFS, pico ${"%.4f".format(got.peak)} em ${"%.0f".format(ms)} ms")
            assertEquals("LUFS em $rate Hz", want.lufs, got.lufs, 0.0)
            assertEquals("pico em $rate Hz", want.peak, got.peak, 0.0)
            assertEquals("seno de 997 Hz a −6 dBFS nos 2 canais", -6.02, got.lufs, 0.02)
        }
        // arquivo que não abre: sem medida, sem travar
        val broken = File(context.cacheDir, "quebrado.wav").apply { writeBytes(ByteArray(100) { 7 }) }
        assertEquals(null, TrackAnalyzer.analyze(context, Uri.fromFile(broken)))
    }

    @Test
    fun eachTrackPlaysWithItsGainFromTheFirstFrame() {
        val a = toneWav("faixa-a.wav", 440.0, seconds = 2, amplitude = 0.2)
        val b = toneWav("faixa-b.wav", 440.0, seconds = 2, amplitude = 0.2)
        val input = readPcm(a)
        val engine = EngineProcessor().apply {
            trackGain = { item -> if (item.mediaId == "A") 0.5f else 2.0f }
        }
        val out = capture(listOf("A" to a, "B" to b), engine)
        val frames = input.size / 2
        assertEquals("quadros", frames * 2, out.size / 2)
        // A inteira × 0,5 e B inteira × 2, sem rampa na emenda (os ajustes do motor são os do Normal)
        var diffA = 0
        var diffB = 0
        for (i in 0 until frames * 2) {
            val x = input[i] / 32768f
            if (out[i] != toInt16(x * 0.5f)) diffA++
            if (out[frames * 2 + i] != toInt16(x * 2.0f)) diffB++
        }
        println("fila de 2 faixas pelo ExoPlayer: A × 0,5 com $diffA amostras diferentes, B × 2 com $diffB")
        assertEquals("faixa A com ganho 0,5", 0, diffA)
        assertEquals("faixa B com ganho 2 desde o primeiro quadro", 0, diffB)
    }

    @Test
    fun switchingOffGlidesBackToTheOriginal() {
        val file = toneWav("faixa-longa.wav", 1000.0, seconds = 4, amplitude = 0.2)
        val input = readPcm(file)
        var gain = 2.0f
        val engine = EngineProcessor().apply { trackGain = { gain } }
        val out = capture(listOf("X" to file), engine) { handler ->
            handler.postDelayed({ gain = 1f; engine.refreshTrackGain() }, 2000)
        }
        // o começo com +6 dB e o fim igual ao original; no meio, sem salto
        val startDb = rmsDb(out, 4410, 22050) - rmsDb(input, 4410, 22050)
        val tail = out.size / 2 - 22050
        val endSame = (tail * 2 until out.size).all { out[it] == input[it] }
        var worstStep = 0
        for (i in 1 until out.size / 2) worstStep = maxOf(worstStep, abs(out[2 * i] - out[2 * i - 2]))
        val natural = (1 until 44100).maxOf { abs(input[2 * it] - input[2 * it - 2]) } * 2 // o maior passo do seno com +6 dB
        println("desligar o mesmo volume: começo ${"%.2f".format(startDb)} dB, fim igual ao original: $endSame, maior passo $worstStep (seno com +6 dB: $natural)")
        assertEquals(6.02, startDb, 0.02)
        assertTrue("o fim não voltou ao original", endSame)
        assertTrue("salto ao desligar: $worstStep", worstStep <= natural + 2)
    }

    // ---------- ajudantes ----------

    /** Como o `toInt16` do motor: arredonda para o mais próximo (empate para o par) e trava nos limites. */
    private fun toInt16(x: Float): Short = Math.rint((x * 32768f).toDouble()).coerceIn(-32768.0, 32767.0).toInt().toShort()

    private fun capture(items: List<Pair<String, File>>, engine: EngineProcessor, during: (Handler) -> Unit = {}): ShortArray {
        val bytes = ByteArrayOutputStream()
        val tap = TeeAudioProcessor(
            object : TeeAudioProcessor.AudioBufferSink {
                override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {}

                override fun handleBuffer(buffer: ByteBuffer) {
                    val copy = ByteArray(buffer.remaining())
                    buffer.duplicate().get(copy)
                    bytes.write(copy)
                }
            },
        )
        val thread = HandlerThread("teste-volume").apply { start() }
        val handler = Handler(thread.looper)
        val ended = CountDownLatch(1)
        var error: PlaybackException? = null
        var player: ExoPlayer? = null
        handler.post {
            player = ExoPlayer.Builder(context, SlowCoreAudio.renderersFactory(context, engine, listOf<AudioProcessor>(tap)))
                .setLooper(thread.looper)
                .build()
                .apply {
                    volume = 0f
                    addListener(
                        object : Player.Listener {
                            override fun onPlaybackStateChanged(state: Int) {
                                if (state == Player.STATE_ENDED) ended.countDown()
                            }

                            override fun onPlayerError(e: PlaybackException) {
                                error = e
                                ended.countDown()
                            }
                        },
                    )
                    setMediaItems(items.map { (id, f) -> MediaItem.Builder().setMediaId(id).setUri(Uri.fromFile(f)).build() })
                    prepare()
                    play()
                }
            during(handler)
        }
        val finished = ended.await(30, TimeUnit.SECONDS)
        val done = CountDownLatch(1)
        handler.post {
            player?.release()
            done.countDown()
        }
        done.await(5, TimeUnit.SECONDS)
        thread.quitSafely()
        error?.let { throw AssertionError("erro ao tocar", it) }
        assertTrue("não terminou de tocar a tempo", finished)
        val raw = bytes.toByteArray()
        return ShortArray(raw.size / 2).also { ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    private fun rmsDb(stereo: ShortArray, fromFrame: Int, toFrame: Int): Double {
        var e = 0.0
        for (i in fromFrame until toFrame) e += stereo[2 * i].toDouble() * stereo[2 * i]
        return 10 * kotlin.math.log10(e / (toFrame - fromFrame) + 1e-30)
    }

    private fun readPcm(file: File): ShortArray {
        val raw = file.readBytes()
        return ShortArray((raw.size - 44) / 2).also { ByteBuffer.wrap(raw, 44, raw.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    private fun toneWav(name: String, hz: Double, seconds: Int, amplitude: Double, rate: Int = 44100): File {
        val frames = rate * seconds
        val data = frames * 4
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate)
        b.putInt(rate * 4).putShort(4).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        for (i in 0 until frames) {
            val s = (amplitude * 32767 * sin(2 * PI * hz * i / rate)).roundToInt().toShort()
            b.putShort(s).putShort(s)
        }
        return File(context.cacheDir, name).apply { writeBytes(b.array()) }
    }
}

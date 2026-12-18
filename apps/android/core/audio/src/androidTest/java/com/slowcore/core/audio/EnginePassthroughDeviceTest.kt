package com.slowcore.core.audio

import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.1b · "sem efeito = original" no celular: o arquivo toca de verdade pelo ExoPlayer, com a
 * cadeia do app (motor + saída de 250 ms), e uma escuta logo depois do motor guarda o que ele
 * entregou. Sem efeito, tem que ser igual ao arquivo amostra por amostra (mono vira estéreo).
 * N4.7c1: acima de −1,45 dBFS a trava do volume geral do tocador antigo arredonda o pico (teto −1,1 dBFS);
 * ali a saída tem que ser a conta da trava ([guardSample], feita aqui à parte, igual ao Chrome).
 * O volume fica em zero no AudioTrack, que vem depois da escuta: o teste não faz barulho.
 *
 * Os sinais do pacote audio-reference podem ser conferidos também:
 *   adb push data/audio-reference/signals-pcm16 /data/local/tmp/slowcore-signals
 *   adb shell am instrument -w -e signalsDir /data/local/tmp/slowcore-signals \
 *     com.slowcore.core.audio.test/androidx.test.runner.AndroidJUnitRunner
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class EnginePassthroughDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun everyStereoValueComesOutUnchanged() {
        // todos os 65.536 valores de 16 bits; o lado direito ao contrário
        val samples = ShortArray(65536 * 2)
        for (i in 0 until 65536) {
            samples[2 * i] = (i - 32768).toShort()
            samples[2 * i + 1] = (32767 - i).toShort()
        }
        val file = writeWav(File(context.cacheDir, "todos-os-valores-estereo-44100.wav"), samples, channels = 2, rate = 44100)
        assertPassthrough(file)
    }

    @Test
    fun monoComesOutTheSameOnBothSides() {
        val samples = ShortArray(65536) { (it - 32768).toShort() }
        val file = writeWav(File(context.cacheDir, "todos-os-valores-mono-48000.wav"), samples, channels = 1, rate = 48000)
        assertPassthrough(file)
    }

    @Test
    fun referenceSignalsComeOutUnchanged() {
        val dir = InstrumentationRegistry.getArguments().getString("signalsDir") ?: return // só quando pedido
        val files = File(dir).walkTopDown().filter { it.isFile && it.extension == "wav" }.sortedBy { it.path }.toList()
        assertTrue("nenhum WAV em $dir", files.isNotEmpty())
        for (file in files) assertPassthrough(file)
        println("Sinais de referência conferidos no celular: ${files.size}")
    }

    private fun assertPassthrough(file: File) {
        val wav = readWav16(file)
        val original = if (wav.channels == 2) wav.data else monoToStereo(wav.data)
        val expected = guardBytes(original)
        val result = playThroughEngine(file, durationMs = wav.frames * 1000L / wav.rate)
        assertEquals("${file.name}: o motor não abriu em 16 bits estéreo", 2, result.channels)
        assertEquals("${file.name}: taxa de amostragem", wav.rate, result.rate)
        assertTrue("${file.name}: o motor não processou nada", result.blocks > 0)
        assertEquals("${file.name}: tamanho da saída", expected.size, result.bytes.size)
        val at = expected.indices.firstOrNull { expected[it] != result.bytes[it] }
        if (at != null) fail("${file.name}: o byte $at mudou (quadro ${at / 4})")
        var changed = 0
        for (i in original.indices step 2) if (original[i] != expected[i] || original[i + 1] != expected[i + 1]) changed++
        println("${file.name}: igual (${expected.size / 4} quadros, ${result.blocks} blocos; $changed amostras acima do joelho arredondadas pela trava)")
    }

    /** A trava do volume geral (N4.7c1) em cada amostra de 16 bits, com a conta em float do WaveShaper do Chromium. */
    private fun guardBytes(pcm: ByteArray): ByteArray {
        val src = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        val dst = ByteBuffer.allocate(pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        while (src.remaining() >= 2) dst.putShort(guardSample(src.short))
        return dst.array()
    }

    private val guardCurve: FloatArray by lazy {
        val knee = Math.pow(10.0, -1.45 / 20)
        val ceiling = Math.pow(10.0, -1.1 / 20)
        val middle = (CURVE_SIZE - 1) / 2.0
        FloatArray(CURVE_SIZE) {
            val x = (it - middle) / middle * 4.0
            val a = Math.abs(x)
            val y = if (a <= knee) a else knee + (ceiling - knee) * Math.tanh((a - knee) / (ceiling - knee))
            (if (x < 0) -y else y).toFloat()
        }
    }

    private fun guardSample(s: Short): Short {
        val x = s / 32768f
        val maxIndex = (CURVE_SIZE - 1).toFloat()
        val v = ((x * 0.25f + 1f) * (0.5f * maxIndex)).coerceIn(0f, maxIndex)
        val i1 = v.toInt()
        val i2 = minOf(i1 + 1, CURVE_SIZE - 1)
        val d = (v - i1) * (guardCurve[i2] - guardCurve[i1])
        val y = Math.rint(((d + guardCurve[i1]) * 32768f).toDouble()).coerceIn(-32768.0, 32767.0)
        return y.toInt().toShort()
    }

    private companion object {
        const val CURVE_SIZE = 8193
    }

    private class Capture(val bytes: ByteArray, val channels: Int, val rate: Int, val blocks: Long)

    private fun playThroughEngine(file: File, durationMs: Long): Capture {
        val out = ByteArrayOutputStream()
        var channels = 0
        var rate = 0
        val tap = TeeAudioProcessor(
            object : TeeAudioProcessor.AudioBufferSink {
                override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
                    check(encoding == C.ENCODING_PCM_16BIT) { "saída do motor não é 16 bits" }
                    // o Media3 chama flush no começo e também no fim do fluxo: não apagar o que já veio
                    channels = channelCount
                    rate = sampleRateHz
                }

                override fun handleBuffer(buffer: ByteBuffer) {
                    val copy = ByteArray(buffer.remaining())
                    buffer.duplicate().get(copy)
                    out.write(copy)
                }
            },
        )
        val engine = EngineProcessor()
        val thread = HandlerThread("teste-motor").apply { start() }
        val handler = Handler(thread.looper)
        val ended = CountDownLatch(1)
        var error: PlaybackException? = null
        var player: ExoPlayer? = null
        handler.post {
            player = ExoPlayer.Builder(context, SlowCoreAudio.renderersFactory(context, engine, listOf(tap)))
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
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    play()
                }
        }
        val finished = ended.await(durationMs + 15_000, TimeUnit.MILLISECONDS)
        val blocks = engine.processedBlocks
        val done = CountDownLatch(1)
        handler.post {
            player?.release()
            done.countDown()
        }
        done.await(5, TimeUnit.SECONDS)
        thread.quitSafely()
        error?.let { throw AssertionError("${file.name}: erro ao tocar", it) }
        assertTrue("${file.name}: não terminou de tocar a tempo", finished)
        return Capture(out.toByteArray(), channels, rate, blocks)
    }

    private class Wav16(val data: ByteArray, val channels: Int, val rate: Int) {
        val frames: Int get() = data.size / (2 * channels)
    }

    private fun readWav16(file: File): Wav16 {
        val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        check(String(b.array(), 0, 4) == "RIFF" && String(b.array(), 8, 4) == "WAVE") { "${file.name} não é WAV" }
        var at = 12
        var channels = 0
        var rate = 0
        while (at + 8 <= b.limit()) {
            val id = String(b.array(), at, 4)
            val size = b.getInt(at + 4)
            if (id == "fmt ") {
                check(b.getShort(at + 8).toInt() == 1 && b.getShort(at + 22).toInt() == 16) { "${file.name} não é PCM 16 bits" }
                channels = b.getShort(at + 10).toInt()
                rate = b.getInt(at + 12)
            } else if (id == "data") {
                return Wav16(b.array().copyOfRange(at + 8, at + 8 + size), channels, rate)
            }
            at += 8 + size + (size and 1)
        }
        error("${file.name} sem dados")
    }

    private fun writeWav(file: File, samples: ShortArray, channels: Int, rate: Int): File {
        val data = samples.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(rate)
        b.putInt(rate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        samples.forEach { b.putShort(it) }
        file.writeBytes(b.array())
        return file
    }

    private fun monoToStereo(mono: ByteArray): ByteArray {
        val out = ByteArray(mono.size * 2)
        for (i in 0 until mono.size / 2) {
            out[4 * i] = mono[2 * i]
            out[4 * i + 1] = mono[2 * i + 1]
            out[4 * i + 2] = mono[2 * i]
            out[4 * i + 3] = mono[2 * i + 1]
        }
        return out
    }
}

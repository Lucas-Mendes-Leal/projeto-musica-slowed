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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.10b no aparelho: os ajustes por música ([EngineProcessor.trackSettings]), usados pelo modo Automático.
 * Pelo ExoPlayer de verdade, cada música toca na velocidade dela desde o primeiro quadro, também na passagem
 * suave, e ajustes que chegam com a música tocando deslizam sem pulo.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class TrackSettingsDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun eachTrackPlaysAtItsOwnSpeedFromTheFirstFrame() {
        val a = toneWav("ajuste-a.wav", 440.0, seconds = 2)
        val b = toneWav("ajuste-b.wav", 440.0, seconds = 2)
        val engine = EngineProcessor().apply { trackSettings = { if (it.mediaId == "b") speed(1.25f) else EngineSettings() } }
        val out = play(listOf("a" to a, "b" to b), engine).samples
        val pcm = readPcm(a)
        val la = pcm.size / 2
        assertEquals("a primeira sai intacta", 0, (0 until pcm.size).count { out[it] != pcm[it] })
        val lb = out.size / 2 - la
        val hzB = hz(out, la + 4410, la + 4410 + 44100)
        // os primeiros 50 ms da segunda já estão na velocidade dela
        val hzStart = hz(out, la + 64, la + 64 + 2205)
        println("velocidade por música: segunda com $lb quadros, ${"%.1f".format(hzB)} Hz (começo ${"%.1f".format(hzStart)} Hz)")
        assertEquals("duração da segunda a 1,25x", la / 1.25, lb.toDouble(), 64.0)
        assertEquals(550.0, hzB, 2.0)
        assertEquals(550.0, hzStart, 25.0)
    }

    @Test
    fun theNextTrackEntersTheMixAtItsOwnSpeed() {
        val a = toneWav("ajuste-a2.wav", 440.0, seconds = 4)
        val b = toneWav("ajuste-b2.wav", 440.0, seconds = 5)
        val engine = EngineProcessor().apply {
            trackSettings = { if (it.mediaId == "b") speed(0.8f) else speed(1.25f) }
            crossfadeSeconds = 0.7
            nextHead = TrackHead.decode(context, item("b", b), Uri.fromFile(b), seconds = 5.0)
        }
        val run = play(listOf("a" to a, "b" to b), engine)
        val out = run.samples
        assertEquals("passagens completas", 1, engine.crossfadesJoined)
        val la = 4 * 44100 / 1.25
        val hzA = hz(out, 4410, 4410 + 44100)
        val hzB = hz(out, la.toInt() + 4410, la.toInt() + 4410 + 88200)
        val want = la + 5 * 44100 / 0.8 - 0.7 * 44100
        println("passagem com velocidades diferentes: ${"%.1f".format(hzA)} → ${"%.1f".format(hzB)} Hz, ${out.size / 2} quadros (conta ${want.roundToInt()}), posição 0,8 s depois da troca ${run.positionAfterSwitchMs} ms")
        assertEquals(550.0, hzA, 2.0)
        assertEquals(352.0, hzB, 2.0)
        assertEquals("quadros", want, out.size / 2.0, 200.0)
        // B tocou 0,7 s (0,56 s da música) antes da troca e mais 0,8 s (0,64 s) depois
        assertTrue("posição de B: ${run.positionAfterSwitchMs} ms", run.positionAfterSwitchMs in 900..1500)
    }

    @Test
    fun lateSettingsGlideWithoutAJump() {
        val file = toneWav("ajuste-longo.wav", 440.0, seconds = 8)
        var settings = speed(1f)
        val engine = EngineProcessor().apply { trackSettings = { settings } }
        val run = play(listOf("x" to file), engine) { handler, _ ->
            handler.postDelayed({ settings = speed(0.8f); engine.refreshTrackSettings(2.0) }, 1500)
        }
        val out = run.samples
        val frames = out.size / 2
        val window = 4410
        val tones = (0 until frames / window - 1).map { hz(out, it * window, (it + 1) * window) }
        val biggestStep = tones.zipWithNext { p, q -> abs(q - p) }.dropLast(1).max()
        val sliding = tones.count { it in 358.0..434.0 }
        var jump = 0
        for (i in 1 until frames) jump = maxOf(jump, abs(out[2 * i] - out[2 * i - 2]))
        val natural = (0.4 * 32767 * 2 * PI * 440 / 44100).roundToInt() + 2
        println("ajuste com a música tocando: ${"%.1f".format(tones.first())} → ${"%.1f".format(tones[tones.size - 2])} Hz em $sliding janelas de 0,1 s; maior passo do tom ${"%.1f".format(biggestStep)} Hz, maior salto $jump (seno: $natural)")
        assertEquals(440.0, tones.first(), 2.0)
        assertEquals(352.0, tones[tones.size - 2], 2.0)
        assertTrue("deslizou em $sliding janelas", sliding in 12..26)
        assertTrue("o tom pulou $biggestStep Hz", biggestStep < 14)
        assertTrue("estalo de $jump", jump <= natural)
    }

    // ---------- ajudantes ----------

    private class Run(val samples: ShortArray, val positionAfterSwitchMs: Long)

    private fun speed(x: Float) = EngineSettings(speed = x)

    private fun item(id: String, file: File) = MediaItem.Builder().setMediaId(id).setUri(Uri.fromFile(file)).build()

    /** Frequência do canal esquerdo pelas passagens por zero (com a fração entre duas amostras). */
    private fun hz(stereo: ShortArray, from: Int, to: Int): Double {
        var first = -1.0
        var last = -1.0
        var count = 0
        for (i in from + 1 until minOf(to, stereo.size / 2)) {
            val p = stereo[2 * i - 2].toInt()
            val q = stereo[2 * i].toInt()
            if (p < 0 && q >= 0) {
                last = i - 1 + -p.toDouble() / (q - p)
                if (first < 0) first = last else count++
            }
        }
        return if (count == 0) 0.0 else count * 44100 / (last - first)
    }

    private fun play(items: List<Pair<String, File>>, engine: EngineProcessor, during: (Handler, ExoPlayer) -> Unit = { _, _ -> }): Run {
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
        val thread = HandlerThread("teste-ajustes").apply { start() }
        val handler = Handler(thread.looper)
        val ended = CountDownLatch(1)
        var error: PlaybackException? = null
        var position = -1L
        var player: ExoPlayer? = null
        handler.post {
            player = SlowCoreAudio.playerBuilder(context, engine, listOf<AudioProcessor>(tap)).setLooper(thread.looper).build().apply {
                volume = 0f
                addListener(
                    object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED) ended.countDown()
                        }

                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            if (mediaItem?.mediaId == "b") handler.postDelayed({ position = currentPosition }, 800)
                        }

                        override fun onPlayerError(e: PlaybackException) {
                            error = e
                            ended.countDown()
                        }
                    },
                )
                setMediaItems(items.map { (id, f) -> item(id, f) })
                prepare()
                play()
            }
            during(handler, player!!)
        }
        val finished = ended.await(40, TimeUnit.SECONDS)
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
        return Run(ShortArray(raw.size / 2).also { ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }, position)
    }

    private fun readPcm(file: File): ShortArray {
        val raw = file.readBytes()
        return ShortArray((raw.size - 44) / 2).also { ByteBuffer.wrap(raw, 44, raw.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    private fun toneWav(name: String, hz: Double, seconds: Int): File {
        val rate = 44100
        val n = seconds * rate
        val b = ByteBuffer.allocate(44 + n * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 4).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(n * 4)
        for (i in 0 until n) {
            val s = (0.4 * 32767 * sin(2 * PI * hz * i / rate)).roundToInt().toShort()
            b.putShort(s).putShort(s)
        }
        return File(context.cacheDir, name).also { it.writeBytes(b.array()) }
    }
}

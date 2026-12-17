package com.slowcore.core.audio

import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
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
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.2b · velocidade e tom no celular, tocando de verdade pelo ExoPlayer com a cadeia do app.
 *  - Duração e frequência: o que o motor entrega tem o tamanho e a altura certos (a conta em si
 *    já é comparada com o Chrome no PC, N4.2a).
 *  - Posição: o tempo da música anda no ritmo da velocidade, continua certo depois de trocar a
 *    velocidade no meio (com o som de antes ainda no buffer) e depois de pular.
 * Volume zero: o teste não faz barulho.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class EngineSpeedDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun durationAndFrequencyFollowTheSpeed() {
        val seconds = 4
        val file = toneWav("tom-440-4s.wav", 440.0, seconds)
        val inputFrames = 44100 * seconds
        for ((speed, cents) in listOf(0.85f to 0f, 1.28f to 0f, 1f to -300f)) {
            val rate = EngineSpeed.rateFor(speed, cents)
            val out = captureAtSpeed(file, speed, cents, timeoutMs = (seconds * 1000 / rate).toLong() + 15_000)
            val frames = out.size / 2
            assertEquals("${speed}x $cents cents: quadros", expectedFrames(inputFrames, rate), frames)
            val hz = measureHz(out, 44100.0)
            assertEquals("${speed}x $cents cents: frequência", 440.0 * rate, hz, 0.05)
            println("${speed}x $cents cents: $frames quadros (${"%.3f".format(frames / 44100.0)} s), ${"%.3f".format(hz)} Hz")
        }
    }

    @Test
    fun positionFollowsTheSpeedAfterChangesAndSeeks() {
        val file = toneWav("tom-440-10s.wav", 440.0, 10)
        val engine = EngineProcessor().apply { setSpeed(0.85f, 0f) }
        val thread = HandlerThread("teste-posicao").apply { start() }
        val handler = Handler(thread.looper)
        val ended = CountDownLatch(1)
        val samples = ArrayList<Pair<Long, Long>>() // (ms desde que começou a tocar, posição em ms)
        var error: PlaybackException? = null
        var player: ExoPlayer? = null
        var startedAt = 0L
        var seekAt = 0L
        val sampler = object : Runnable {
            override fun run() {
                val p = player ?: return
                if (p.isPlaying) {
                    if (startedAt == 0L) {
                        startedAt = SystemClock.elapsedRealtime()
                        handler.postDelayed({ engine.setSpeed(1.28f, 0f) }, 3000)
                        handler.postDelayed({ seekAt = SystemClock.elapsedRealtime() - startedAt; p.seekTo(2000) }, 5200)
                    }
                    samples.add((SystemClock.elapsedRealtime() - startedAt) to p.currentPosition)
                }
                if (p.playbackState != Player.STATE_ENDED) handler.postDelayed(this, 50)
            }
        }
        handler.post {
            player = ExoPlayer.Builder(context, SlowCoreAudio.renderersFactory(context, engine))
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
            handler.post(sampler)
        }
        val finished = ended.await(30, TimeUnit.SECONDS)
        val endedAt = SystemClock.elapsedRealtime() - startedAt
        release(handler, thread) { player?.release() }
        error?.let { throw AssertionError("erro ao tocar", it) }
        assertTrue("não terminou de tocar a tempo", finished)

        fun window(from: Long, to: Long) = samples.filter { it.first in from..to }
        // a posição do ExoPlayer anda em degraus de ~0,2 s: janelas longas para medir o ritmo
        val a = slope(window(700, 2900))
        val b = slope(window(3600, 5150))
        val after = window(seekAt + 300, seekAt + 3500)
        val c = slope(after)
        println("ritmo 0,85x: ${"%.3f".format(a)} · depois de trocar para 1,28x: ${"%.3f".format(b)} · depois de pular: ${"%.3f".format(c)}")
        assertEquals("ritmo em 0,85x", 0.85, a, 0.03)
        assertEquals("ritmo depois de trocar para 1,28x", 1.28, b, 0.05)
        assertEquals("ritmo depois de pular", 1.28, c, 0.04)
        // depois de pular, a posição parte de 2 s (o som leva um instante para voltar) e nunca fica
        // à frente do ritmo de 1,28x
        val afterSeek = samples.filter { it.first > seekAt + 60 }
        assertTrue("posição depois de pular para 2 s: ${afterSeek.first().second} ms", afterSeek.first().second in 1900..2300)
        for ((t, pos) in afterSeek.filter { it.first < seekAt + 3000 }) {
            assertTrue("posição à frente do ritmo: $pos ms em ${t - seekAt} ms", pos <= 2000 + (t - seekAt) * 1.28 + 250)
        }
        // durante a troca de velocidade a posição só anda para a frente, sem saltos (o ExoPlayer
        // atualiza em degraus de ~0,2 s)
        val change = window(2500, 4500)
        for (i in 1 until change.size) {
            val step = change[i].second - change[i - 1].second
            assertTrue("posição voltou ou saltou na troca: $step ms", step in 0..320)
        }
        // fim: 8 s de música restantes em 1,28x depois do pulo
        val expectedEnd = seekAt + 8000 / 1.28
        assertEquals("hora em que a música acabou (ms)", expectedEnd, endedAt.toDouble(), 600.0)
    }

    // ---------- ajudantes ----------

    private fun captureAtSpeed(file: File, speed: Float, cents: Float, timeoutMs: Long): ShortArray {
        val bytes = ByteArrayOutputStream()
        val tap = TeeAudioProcessor(
            object : TeeAudioProcessor.AudioBufferSink {
                override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
                    check(encoding == C.ENCODING_PCM_16BIT && channelCount == 2) { "saída do motor não é estéreo 16 bits" }
                }

                override fun handleBuffer(buffer: ByteBuffer) {
                    val copy = ByteArray(buffer.remaining())
                    buffer.duplicate().get(copy)
                    bytes.write(copy)
                }
            },
        )
        val engine = EngineProcessor().apply { setSpeed(speed, cents) }
        val thread = HandlerThread("teste-velocidade").apply { start() }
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
        val finished = ended.await(timeoutMs, TimeUnit.MILLISECONDS)
        release(handler, thread) { player?.release() }
        error?.let { throw AssertionError("erro ao tocar", it) }
        assertTrue("não terminou de tocar a tempo", finished)
        val raw = bytes.toByteArray()
        val out = ShortArray(raw.size / 2)
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        return out
    }

    private fun release(handler: Handler, thread: HandlerThread, block: () -> Unit) {
        val done = CountDownLatch(1)
        handler.post {
            block()
            done.countDown()
        }
        done.await(5, TimeUnit.SECONDS)
        thread.quitSafely()
    }

    /** Mesma contagem do Chromium: soma a taxa a cada quadro até passar do fim. */
    private fun expectedFrames(inputFrames: Int, rate: Double): Int {
        var n = 0
        var pos = 0.0
        while (pos < inputFrames) {
            n++
            pos += rate
        }
        return n
    }

    /** Inclinação (posição ÷ tempo) pelos mínimos quadrados. */
    private fun slope(points: List<Pair<Long, Long>>): Double {
        check(points.size >= 5) { "poucas medidas (${points.size})" }
        val mx = points.map { it.first.toDouble() }.average()
        val my = points.map { it.second.toDouble() }.average()
        var num = 0.0
        var den = 0.0
        for ((x, y) in points) {
            num += (x - mx) * (y - my)
            den += (x - mx) * (x - mx)
        }
        return num / den
    }

    /** Frequência pelas subidas por zero (com interpolação), no canal esquerdo, sem as pontas. */
    private fun measureHz(stereo: ShortArray, sampleRate: Double): Double {
        val frames = stereo.size / 2
        var first = -1.0
        var last = -1.0
        var crossings = 0
        for (i in frames / 10 until frames - frames / 10 - 1) {
            val a = stereo[2 * i].toDouble()
            val b = stereo[2 * (i + 1)].toDouble()
            if (a < 0 && b >= 0) {
                val t = i + (-a) / (b - a)
                if (first < 0) first = t else crossings++
                last = t
            }
        }
        return if (crossings > 0) crossings * sampleRate / (last - first) else 0.0
    }

    private fun toneWav(name: String, hz: Double, seconds: Int): File {
        val frames = 44100 * seconds
        val data = frames * 4
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(44100)
        b.putInt(44100 * 4).putShort(4).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        for (i in 0 until frames) {
            val s = (0.5 * 32767 * sin(2 * PI * hz * i / 44100)).roundToInt().toShort()
            b.putShort(s).putShort((-s).toShort())
        }
        return File(context.cacheDir, name).apply { writeBytes(b.array()) }
    }

}

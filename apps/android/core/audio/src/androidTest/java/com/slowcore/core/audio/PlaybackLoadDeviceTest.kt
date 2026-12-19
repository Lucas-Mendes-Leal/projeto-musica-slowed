package com.slowcore.core.audio

import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.9 · o tocador acordando menos vezes não pode deixar faltar som, nem no limite da velocidade
 * (1,5x com +7 semitons). Mostra também quanto de um núcleo a linha que toca gasta. Volume zero.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackLoadDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun neverRunsOutOfSound() {
        val file = toneWav(30)
        for ((speed, cents) in listOf(0.5f to 0f, 0.85f to 0f, 1.28f to 0f, 1.5f to 700f)) {
            val (underruns, cpu) = play(file, speed, cents)
            println("${speed}x $cents cents: $underruns falhas, ${"%.1f".format(cpu)} % de um núcleo")
            assertEquals("falhas de som em ${speed}x $cents cents", 0, underruns)
        }
    }

    /** O motivo da mudança: com o jeito padrão do Media3 (acordar a cada 10 ms) a mesma música gasta mais. */
    @Test
    fun wakingLessOftenUsesLessProcessor() {
        val file = toneWav(30)
        val (_, every10ms) = play(file, 0.85f, 0f, dynamic = false)
        val (_, dynamic) = play(file, 0.85f, 0f)
        println("a cada 10 ms: ${"%.1f".format(every10ms)} % · só quando precisa: ${"%.1f".format(dynamic)} %")
        assertTrue("gastou mais: $dynamic % contra $every10ms %", dynamic < every10ms)
    }

    /** Toca [PLAY_MS] e devolve as falhas e o uso de processador da linha do tocador, em %. */
    @OptIn(ExperimentalApi::class)
    private fun play(file: File, speed: Float, cents: Float, dynamic: Boolean = true): Pair<Int, Double> {
        val engine = EngineProcessor().apply {
            // o Slowed + Reverb do catálogo, com a velocidade pedida
            setSettings(
                EngineSettings(
                    speed, cents, effectsOn = true, lowPassHz = 14_000f, bassBoostDb = 2.5f, trebleGainDb = -0.5f,
                    reverbRoom = "hall", reverbWet = 0.36,
                ),
            )
        }
        val thread = HandlerThread("teste-carga").apply { start() }
        val handler = Handler(thread.looper)
        val playing = CountDownLatch(1)
        val underruns = AtomicInteger()
        var error: PlaybackException? = null
        var player: ExoPlayer? = null
        handler.post {
            player = SlowCoreAudio.playerBuilder(context, engine)
                .experimentalSetDynamicSchedulingEnabled(dynamic)
                .setLooper(thread.looper)
                .build().apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                addAnalyticsListener(
                    object : AnalyticsListener {
                        override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, size: Int, sizeMs: Long, sinceMs: Long) {
                            underruns.incrementAndGet()
                        }

                        override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
                            if (isPlaying) playing.countDown()
                        }

                        override fun onPlayerError(eventTime: AnalyticsListener.EventTime, e: PlaybackException) {
                            error = e
                            playing.countDown()
                        }
                    },
                )
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
                play()
            }
        }
        val started = playing.await(10, TimeUnit.SECONDS)
        val cpu0 = playbackThreadTicks()
        val t0 = SystemClock.elapsedRealtime()
        Thread.sleep(PLAY_MS) // o tempo tocando é a própria medida
        val ticks = playbackThreadTicks() - cpu0
        val ms = SystemClock.elapsedRealtime() - t0
        val done = CountDownLatch(1)
        handler.post {
            player?.release()
            done.countDown()
        }
        done.await(5, TimeUnit.SECONDS)
        thread.quitSafely()
        error?.let { throw AssertionError("erro ao tocar", it) }
        assertTrue("não começou a tocar", started)
        assertTrue("não achei a linha do tocador", cpu0 > 0)
        return underruns.get() to ticks * 100_000.0 / Os.sysconf(OsConstants._SC_CLK_TCK) / ms
    }

    private fun playbackThreadTicks(): Long = File("/proc/self/task").listFiles().orEmpty().sumOf { task ->
        runCatching {
            val stat = File(task, "stat").readText()
            if (!stat.substringAfter('(').startsWith("ExoPlayer:Playb")) return@runCatching 0L
            val fields = stat.substringAfterLast(") ").split(' ')
            fields[11].toLong() + fields[12].toLong()
        }.getOrDefault(0L)
    }

    private fun toneWav(seconds: Int): File {
        val rate = 44_100
        val frames = rate * seconds
        val b = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + frames * 4).put("WAVEfmt ".toByteArray()).putInt(16)
        b.putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
        b.put("data".toByteArray()).putInt(frames * 4)
        for (i in 0 until frames) {
            val v = (sin(2 * PI * 440.0 * i / rate) * 12_000).roundToInt().toShort()
            b.putShort(v).putShort(v)
        }
        return File(context.cacheDir, "carga-$seconds.wav").apply { writeBytes(b.array()) }
    }

    private companion object {
        const val PLAY_MS = 12_000L
    }
}

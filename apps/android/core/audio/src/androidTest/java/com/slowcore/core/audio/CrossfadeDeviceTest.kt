package com.slowcore.core.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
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
 * N4.7c2 · passagem suave pelo ExoPlayer de verdade, numa fila de 2 faixas: a saída do motor é guardada por
 * uma escuta e comparada com a conta feita aqui (A, depois A descendo e B subindo, depois B), amostra por
 * amostra. Com a segunda faixa em AAC, o Media3 tira o atraso do codificador e o processador tem que achar
 * esse desvio sozinho para emendar sem salto. O volume do AudioTrack fica em zero (sem barulho).
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class CrossfadeDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun twoWavTracksMixLikeTheOldPlayer() {
        val a = toneWav("passagem-a.wav", 440.0, seconds = 4, amplitude = 0.4)
        val b = toneWav("passagem-b.wav", 660.0, seconds = 4, amplitude = 0.35)
        val pa = readPcm(a)
        val pb = readPcm(b)
        val engine = EngineProcessor()
        val run = play(engine, a, b, fadeSeconds = 1.0)
        val out = run.samples
        val la = pa.size / 2
        val lb = pb.size / 2
        val ramp = 44100
        val start = la - ramp
        assertEquals("passagens começadas", 1, engine.crossfadesStarted)
        assertEquals("passagens completas", 1, engine.crossfadesJoined)
        assertEquals("quadros (A + B − passagem)", la + lb - ramp, out.size / 2)
        var diffs = 0
        var first = -1
        for (o in 0 until out.size / 2) {
            for (c in 0 until 2) {
                val va = if (o < la) pa[2 * o + c] / 32768f else 0f
                val vb = if (o >= start) pb[2 * (o - start) + c] / 32768f else 0f
                val want = when {
                    o < start -> guardSample(va)
                    else -> {
                        val x = minOf(1.0, (o - start) / ramp.toDouble())
                        val up = x.toFloat()
                        val down = (1.0 - x).toFloat()
                        guardSample(if (o < la) va * down + vb * up else vb * up)
                    }
                }
                if (out[2 * o + c] != want) {
                    diffs++
                    if (first < 0) first = o
                }
            }
        }
        println("passagem WAV: ${out.size / 2} quadros, $diffs amostras diferentes da conta (primeira no quadro $first); posição 0,8 s depois da troca ${run.positionAfterSwitchMs} ms")
        assertEquals("amostras diferentes da conta (primeira no quadro $first)", 0, diffs)
        // B já tinha tocado 1 s quando A acabou: 0,8 s depois a posição é perto de 1,8 s (e não 0,8 s)
        assertTrue("posição de B 0,8 s depois da troca: ${run.positionAfterSwitchMs} ms", run.positionAfterSwitchMs in 1500..2200)
    }

    @Test
    fun skippingDuringTheMixPlaysTheNextNormally() {
        val a = toneWav("passagem-a3.wav", 440.0, seconds = 4, amplitude = 0.4)
        val b = toneWav("passagem-b3.wav", 660.0, seconds = 4, amplitude = 0.35)
        val pb = readPcm(b)
        val engine = EngineProcessor()
        // no meio da mistura, a pessoa pula para a próxima: ela toca do começo, sem a mistura
        val run = play(engine, a, b, fadeSeconds = 1.0) { it.seekToNextMediaItem() }
        val out = run.samples
        assertEquals("passagens começadas", 1, engine.crossfadesStarted)
        assertEquals("passagens completas", 0, engine.crossfadesJoined)
        val tail = 2 * 44100
        var diffs = 0
        for (k in 0 until tail * 2) {
            if (out[out.size - tail * 2 + k] != guardSample(pb[pb.size - tail * 2 + k] / 32768f)) diffs++
        }
        println("pulo na mistura: ${out.size / 2} quadros, $diffs amostras diferentes nos 2 s finais de B")
        assertEquals("os 2 s finais de B", 0, diffs)
    }

    @Test
    fun aacNextTrackJoinsWithoutAJump() {
        val a = toneWav("passagem-a2.wav", 440.0, seconds = 4, amplitude = 0.4)
        val bWav = toneWav("passagem-b2.wav", 523.25, seconds = 5, amplitude = 0.3, wobble = true)
        val b = encodeAac(bWav, File(context.cacheDir, "passagem-b2.m4a"))
        val pa = readPcm(a)
        val decoded = decodeAll(b) // o que o decodificador direto entrega (com o atraso do codificador)
        val engine = EngineProcessor()
        val run = play(engine, a, b, fadeSeconds = 1.0)
        val out = run.samples
        val la = pa.size / 2
        val start = la - 44100
        assertEquals("passagens completas", 1, engine.crossfadesJoined)
        // depois que A acaba, a saída é o começo decodificado continuando, sem salto: B[o − start] pela trava
        var diffs = 0
        var first = -1
        val end = minOf(out.size / 2, start + decoded.size / 2) - 2048
        for (o in la until end) {
            for (c in 0 until 2) {
                val want = guardSample(decoded[2 * (o - start) + c] / 32768f)
                if (out[2 * o + c] != want) {
                    diffs++
                    if (first < 0) first = o
                }
            }
        }
        println("passagem com AAC: ${out.size / 2} quadros, conferidos ${end - la} depois do fim de A, $diffs diferentes (primeiro $first); posição 0,8 s depois da troca ${run.positionAfterSwitchMs} ms")
        assertTrue("conferiu pouco", end - la > 44100 * 2)
        assertEquals("B depois da emenda (primeira diferença no quadro $first)", 0, diffs)
        assertTrue("posição de B 0,8 s depois da troca: ${run.positionAfterSwitchMs} ms", run.positionAfterSwitchMs in 1500..2200)
    }

    @Test
    fun repeatTurnedOnDuringTheMixPlaysTheSameSongAgain() {
        val a = toneWav("passagem-a4.wav", 440.0, seconds = 4, amplitude = 0.4)
        val b = toneWav("passagem-b4.wav", 660.0, seconds = 4, amplitude = 0.35)
        val pb = readPcm(b)
        val engine = EngineProcessor()
        // no meio da mistura liga "repetir a música": A toca de novo (sem a mistura); depois desliga e A passa para B
        val run = play(engine, a, b, fadeSeconds = 1.0) { player ->
            if (engine.crossfadesStarted == 1) {
                player.repeatMode = Player.REPEAT_MODE_ONE
                Handler(player.applicationLooper).postDelayed({ player.repeatMode = Player.REPEAT_MODE_OFF }, 2500)
            }
        }
        val out = run.samples
        assertEquals("passagens completas", 1, engine.crossfadesJoined)
        val tail = 2 * 44100
        var diffs = 0
        for (k in 0 until tail * 2) {
            if (out[out.size - tail * 2 + k] != guardSample(pb[pb.size - tail * 2 + k] / 32768f)) diffs++
        }
        println("repetir na mistura: ${out.size / 2} quadros, ${engine.crossfadesStarted} passagens começadas, $diffs amostras diferentes nos 2 s finais de B")
        assertTrue("A tocou de novo", out.size / 2 > 44100 * 9)
        assertEquals("os 2 s finais de B", 0, diffs)
    }

    // ---------- ajudantes ----------

    private class Run(val samples: ShortArray, val positionAfterSwitchMs: Long)

    private fun play(
        engine: EngineProcessor,
        a: File,
        b: File,
        fadeSeconds: Double,
        /** Chamado (na linha do player) assim que a passagem começa. */
        onFadeStarted: ((ExoPlayer) -> Unit)? = null,
    ): Run {
        val itemA = MediaItem.Builder().setMediaId("a").setUri(Uri.fromFile(a)).build()
        val itemB = MediaItem.Builder().setMediaId("b").setUri(Uri.fromFile(b)).build()
        val head = TrackHead.decode(context, itemB, Uri.fromFile(b), seconds = 2 * fadeSeconds + 2)
        assertNotNull("o começo da próxima não ficou pronto", head)
        engine.crossfadeSeconds = fadeSeconds
        engine.nextHead = head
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
        val thread = HandlerThread("teste-passagem").apply { start() }
        val handler = Handler(thread.looper)
        val ended = CountDownLatch(1)
        var error: PlaybackException? = null
        var player: ExoPlayer? = null
        var positionAfterSwitch = -1L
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

                            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                                if (mediaItem?.mediaId == "b") {
                                    // a posição um pouco depois da troca (logo no começo o Media3 ainda não acertou o relógio)
                                    handler.postDelayed({ positionAfterSwitch = currentPosition }, 800)
                                }
                            }

                            override fun onPlayerError(e: PlaybackException) {
                                error = e
                                ended.countDown()
                            }
                        },
                    )
                    setMediaItems(listOf(itemA, itemB))
                    prepare()
                    play()
                }
            if (onFadeStarted != null) {
                val poll = object : Runnable {
                    override fun run() {
                        if (engine.crossfadesStarted > 0) onFadeStarted(player!!) else handler.postDelayed(this, 10)
                    }
                }
                handler.post(poll)
            }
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
        val samples = ShortArray(raw.size / 2).also { ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
        return Run(samples, positionAfterSwitch)
    }

    private val guardCurve: FloatArray by lazy {
        val knee = Math.pow(10.0, -1.45 / 20)
        val ceiling = Math.pow(10.0, -1.1 / 20)
        val middle = (CURVE_SIZE - 1) / 2.0
        FloatArray(CURVE_SIZE) {
            val x = (it - middle) / middle * 4.0
            val m = abs(x)
            val y = if (m <= knee) m else knee + (ceiling - knee) * Math.tanh((m - knee) / (ceiling - knee))
            (if (x < 0) -y else y).toFloat()
        }
    }

    /** A trava do volume geral e a conversão para 16 bits, com a mesma conta em float do motor. */
    private fun guardSample(x: Float): Short {
        val maxIndex = (CURVE_SIZE - 1).toFloat()
        val v = ((x * 0.25f + 1f) * (0.5f * maxIndex)).coerceIn(0f, maxIndex)
        val i1 = v.toInt()
        val i2 = minOf(i1 + 1, CURVE_SIZE - 1)
        val d = (v - i1) * (guardCurve[i2] - guardCurve[i1])
        return Math.rint(((d + guardCurve[i1]) * 32768f).toDouble()).coerceIn(-32768.0, 32767.0).toInt().toShort()
    }

    private fun toneWav(name: String, hz: Double, seconds: Int, amplitude: Double, wobble: Boolean = false): File {
        val rate = 44100
        val n = seconds * rate
        val b = ByteBuffer.allocate(44 + n * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 4).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(n * 4)
        for (i in 0 until n) {
            // com `wobble`, o volume ondula (para a emenda não cair num trecho que se repete igual)
            val env = if (wobble) 0.6 + 0.4 * sin(2 * PI * 1.7 * i / rate) else 1.0
            val l = (amplitude * env * 32767 * sin(2 * PI * hz * i / rate)).roundToInt().toShort()
            val r = (amplitude * env * 32767 * sin(2 * PI * hz * 1.5 * i / rate)).roundToInt().toShort()
            b.putShort(l).putShort(r)
        }
        return File(context.cacheDir, name).also { it.writeBytes(b.array()) }
    }

    private fun readPcm(file: File): ShortArray {
        val raw = file.readBytes()
        return ShortArray((raw.size - 44) / 2).also { ByteBuffer.wrap(raw, 44, raw.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    private fun decodeAll(file: File): ShortArray {
        val out = ArrayList<Short>()
        val extractor = MediaExtractor()
        extractor.setDataSource(file.path)
        try {
            AudioDecoder.decode(extractor, { samples, count, _, _ -> for (k in 0 until count) out.add(samples[k]) })
        } finally {
            extractor.release()
        }
        return out.toShortArray()
    }

    /** WAV 16 bits estéreo → AAC em MP4, com o codificador do aparelho. */
    private fun encodeAac(wav: File, dest: File): File {
        val pcm = ByteBuffer.wrap(wav.readBytes(), 44, wav.length().toInt() - 44).slice().order(ByteOrder.LITTLE_ENDIAN)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(dest.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        val info = MediaCodec.BufferInfo()
        var fed = 0
        var inputDone = false
        val total = pcm.remaining()
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(5_000)
                if (i >= 0) {
                    val buf = codec.getInputBuffer(i)!!
                    val n = minOf(buf.capacity(), total - fed, 4096)
                    if (n <= 0) {
                        codec.queueInputBuffer(i, 0, 0, fed / 4 * 1_000_000L / 44100, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        val chunk = pcm.duplicate()
                        chunk.position(fed)
                        chunk.limit(fed + n)
                        buf.clear()
                        buf.put(chunk)
                        codec.queueInputBuffer(i, 0, n, fed / 4 * 1_000_000L / 44100, 0)
                        fed += n
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 5_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (o >= 0) {
                val buf = codec.getOutputBuffer(o)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && track >= 0) {
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    muxer.writeSampleData(track, buf, info)
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.stop()
        codec.release()
        muxer.stop()
        muxer.release()
        return dest
    }

    private companion object {
        const val CURVE_SIZE = 8193
    }
}

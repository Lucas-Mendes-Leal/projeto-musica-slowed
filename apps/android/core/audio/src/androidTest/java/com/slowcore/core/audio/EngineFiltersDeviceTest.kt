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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * N4.3b · os filtros no celular, tocando de verdade pelo ExoPlayer com a cadeia do app.
 *  - Ganho por faixa: tons puros saem com o ganho do preset (a conta em si é comparada com o Chrome
 *    no PC, N4.3a; os valores esperados em 1 kHz vêm do mesmo teste do PC).
 *  - Troca ao vivo: Normal → Rádio antigo → Nightcore → Normal no meio de um tom, sem estalo.
 *  - N4.4 · saturação: harmônicos ímpares (3 kHz num tom de 1 kHz) e quase nenhum par; ligar, mudar
 *    e desligar com o tom tocando sem estalo.
 * Volume zero: o teste não faz barulho.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class EngineFiltersDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val radio = EngineSettings(effectsOn = true, highPassHz = 380f, lowPassHz = 3000f, bassBoostDb = -5.5f, midGainDb = 4f, trebleGainDb = -4.5f)
    private val nightcore = EngineSettings(effectsOn = true, highPassHz = 20f, lowPassHz = 16000f, bassBoostDb = 1f, midGainDb = 0.5f, trebleGainDb = 1.5f)

    @Test
    fun bandGainsFollowThePreset() {
        data class Case(val name: String, val settings: EngineSettings, val hz: Double, val min: Double, val max: Double)
        val cases = listOf(
            Case("Normal em 1 kHz", EngineSettings(), 1000.0, -0.01, 0.01),
            Case("Rádio em 1 kHz", radio, 1000.0, 5.10, 5.30),
            Case("Rádio em 100 Hz", radio, 100.0, -60.0, -15.0),
            Case("Rádio em 10 kHz", radio, 10000.0, -60.0, -20.0),
            Case("Nightcore em 1 kHz", nightcore, 1000.0, 0.41, 0.61),
            Case("Nightcore em 19 kHz (anti-chiado)", nightcore, 19000.0, -30.0, -3.0),
        )
        for (c in cases) {
            // −14 dBFS: com os ganhos do Rádio ainda fica abaixo do limiar do limitador (−4 dBFS)
            val file = toneWav("tom-${c.hz.toInt()}-medio.wav", c.hz, seconds = 2, amplitude = 0.2)
            val input = readTone(file)
            val out = capture(file, c.settings, timeoutMs = 15_000) { _, _ -> }
            assertEquals("${c.name}: quadros", input.size, out.size)
            val gain = rmsDb(out, out.size / 4, out.size / 2) - rmsDb(input, input.size / 4, input.size / 2)
            println("${c.name}: ${"%.2f".format(gain)} dB")
            assertTrue("${c.name}: ${"%.2f".format(gain)} dB (esperado ${c.min} a ${c.max})", gain in c.min..c.max)
        }
    }

    @Test
    fun liveChangesHaveNoClicks() {
        val file = toneWav("tom-1000-6s-medio.wav", 1000.0, seconds = 6, amplitude = 0.2)
        val input = readTone(file)
        val out = capture(file, EngineSettings(), timeoutMs = 20_000) { engine, handler ->
            handler.postDelayed({ engine.setSettings(radio) }, 1500)
            handler.postDelayed({ engine.setSettings(nightcore) }, 3000)
            handler.postDelayed({ engine.setSettings(EngineSettings()) }, 4500)
        }
        assertEquals("quadros", input.size, out.size)
        val natural = worstCurvature(input, 1000, 40_000)
        val worst = worstCurvature(out, 1000, out.size / 2 - 1000)
        println("curvatura máx. ${"%.4f".format(worst)} (seno puro ${"%.4f".format(natural)})")
        assertTrue("estalo: curvatura ${"%.4f".format(worst)} (seno ${"%.4f".format(natural)})", worst <= natural * 1.5)
        // as trocas aconteceram mesmo: em algum trecho o volume subiu ~5 dB (Rádio em 1 kHz)
        val loudest = (0 until 12).maxOf { i -> rmsDb(out, i * 22050, (i + 1) * 22050) } - rmsDb(input, 0, 22050)
        assertTrue("o Rádio antigo não chegou a tocar (${"%.2f".format(loudest)} dB)", loudest > 4.5)
        // e o fim voltou ao original, igual à entrada
        val tail = out.size / 2 - 22050
        assertTrue("o fim não voltou ao original", (tail * 2 until out.size).all { out[it] == input[it] })
    }

    @Test
    fun saturationAddsOddHarmonicsAndChangesWithoutClicks() {
        val flat = EngineSettings(effectsOn = true)
        val file = toneWav("tom-1000-2s.wav", 1000.0, seconds = 2)
        for (amount in listOf(0.1, 0.45, 1.0)) {
            val out = capture(file, flat.copy(saturation = amount), timeoutMs = 15_000) { _, _ -> }
            val from = out.size / 2 / 4
            val to = out.size / 2 - 1000
            val h1 = harmonic(out, 1000.0, from, to)
            val h2 = 20 * log10(harmonic(out, 2000.0, from, to) / h1 + 1e-12)
            val h3 = 20 * log10(harmonic(out, 3000.0, from, to) / h1)
            println("saturação $amount: 3º harmônico ${"%.1f".format(h3)} dB, 2º ${"%.1f".format(h2)} dB")
            assertTrue("saturação $amount: 3º harmônico ${"%.1f".format(h3)} dB", h3 in -45.0..-5.0)
            assertTrue("saturação $amount: 2º harmônico ${"%.1f".format(h2)} dB", h2 < -70)
        }
        val long = toneWav("tom-1000-6s.wav", 1000.0, seconds = 6)
        val out = capture(long, flat, timeoutMs = 20_000) { engine, handler ->
            handler.postDelayed({ engine.setSettings(flat.copy(saturation = 0.45)) }, 1500)
            handler.postDelayed({ engine.setSettings(flat.copy(saturation = 1.0)) }, 3000)
            handler.postDelayed({ engine.setSettings(flat) }, 4500)
        }
        // parado, o som saturado tem "cantos" naturais: a troca não pode passar do maior deles (+10 %)
        val steady = listOf(0.3 to 1.0, 2.2 to 2.8, 3.7 to 4.3, 5.3 to 5.8).maxOf { (a, b) ->
            worstCurvature(out, (a * 44100).toInt(), (b * 44100).toInt())
        }
        val worst = worstCurvature(out, 1000, out.size / 2 - 1000)
        println("saturação ao vivo: curvatura máx. ${"%.4f".format(worst)}, parado ${"%.4f".format(steady)}")
        assertTrue("estalo na saturação: ${"%.4f".format(worst)} (parado ${"%.4f".format(steady)})", worst <= steady * 1.1)
        val h3 = (0 until 12).maxOf { i ->
            val a = i * 22050
            20 * log10(harmonic(out, 3000.0, a, a + 22050) / harmonic(out, 1000.0, a, a + 22050))
        }
        assertTrue("a saturação não chegou a tocar (3º harmônico ${"%.1f".format(h3)} dB)", h3 > -20)
    }

    @Test
    fun reverbTailMatchesTheRoomThroughThePlayer() {
        // um estalo em 0,1 s e silêncio: o que sai depois dele é a cauda do salão (RT60 do Chrome: 3,10 s)
        val file = impulseWav("estalo-5s.wav", seconds = 5)
        val hall = EngineSettings(effectsOn = true, reverbRoom = "hall", reverbWet = 1.0)
        val out = capture(file, hall, timeoutMs = 20_000) { _, _ -> }
        val rt = rt60(out, 4410 + 1)
        println("reverb salão pelo ExoPlayer: RT60 ${"%.2f".format(rt)} s (Chrome 3,10 s)")
        assertTrue("RT60 do salão ${"%.2f".format(rt)} s", rt in 2.8..3.4)
    }

    @Test
    fun pan8dMovesTheSoundSideToSide() {
        // o mesmo tom nos dois lados; com o 8D a 0,4 Hz, um lado fica 18,5 dB acima do outro no auge
        val file = toneWav("tom-1000-6s.wav", 1000.0, seconds = 6)
        val out = capture(file, EngineSettings(effectsOn = true, pan8d = true, pan8dRateHz = 0.4), timeoutMs = 20_000) { _, _ -> }
        val windows = out.size / 2 / 441
        val balance = DoubleArray(windows) { w ->
            var l = 0.0
            var r = 0.0
            for (i in w * 441 until (w + 1) * 441) {
                l += out[2 * i].toDouble() * out[2 * i]
                r += out[2 * i + 1].toDouble() * out[2 * i + 1]
            }
            10 * log10((r + 1) / (l + 1))
        }
        val most = balance.max()
        val least = balance.min()
        var crossings = 0
        for (k in 1 until windows) if ((balance[k - 1] > 0) != (balance[k] > 0)) crossings++
        println("8D pelo ExoPlayer: lados ${"%.2f".format(most)} e ${"%.2f".format(least)} dB, $crossings cruzamentos em 6 s")
        assertTrue("8D: lado direito ${"%.2f".format(most)} dB", most in 17.5..19.5)
        assertTrue("8D: lado esquerdo ${"%.2f".format(least)} dB", least in -19.5..-17.5)
        assertTrue("8D: $crossings cruzamentos (0,4 Hz em 6 s ≈ 4)", crossings in 4..5)
    }

    @Test
    fun tapeWowFlutterBendsThePitchThroughThePlayer() {
        // tom de 1 kHz com wow/flutter 1: a afinação ondula até ±1,89 % (conta) e a média fica em 1 kHz
        val file = toneWav("tom-1000-6s.wav", 1000.0, seconds = 6)
        val out = capture(file, EngineSettings(effectsOn = true, wowFlutter = 1.0), timeoutMs = 20_000) { _, _ -> }
        val ups = ArrayList<Double>()
        for (i in 2205 until out.size / 2 - 1) {
            val a = out[2 * i].toDouble()
            val b = out[2 * i + 2].toDouble()
            if (a < 0 && b >= 0) ups.add(i + a / (a - b))
        }
        var most = -1.0
        var least = 1.0
        for (k in 1 until ups.size) {
            val dev = 44100.0 / (ups[k] - ups[k - 1]) / 1000 - 1
            most = maxOf(most, dev)
            least = minOf(least, dev)
        }
        println("fita pelo ExoPlayer: afinação de ${"%.2f".format(least * 100)} % a ${"%.2f".format(most * 100)} %")
        assertTrue("fita: subiu ${"%.2f".format(most * 100)} %", most in 0.0159..0.0200)
        assertTrue("fita: desceu ${"%.2f".format(least * 100)} %", least in -0.0200..-0.0159)
    }

    @Test
    fun rainLoopsDecodeAtTheirLoudness() {
        // os loops CC0 do motor web, decodificados pelo Android: duração, canais e volume (BS.1770) do arquivo
        for ((kind, seconds) in listOf(RainTextures.Kind.RAIN to 43.0, RainTextures.Kind.STORM to 38.0)) {
            val started = System.nanoTime()
            val d = RainTextures.decode(context.assets, kind.assetPath)
            val ms = (System.nanoTime() - started) / 1_000_000
            val left = DoubleArray(d.frames) { d.pcm[it * d.channels] / 32768.0 }
            val right = DoubleArray(d.frames) { d.pcm[it * d.channels + d.channels - 1] / 32768.0 }
            val lufs = kWeightedLufs(listOf(left, right), d.sampleRate)
            val peak = d.pcm.maxOf { abs(it.toInt()) } / 32768.0
            println(
                "chuva ${kind.name.lowercase()}: ${d.channels} canais, ${d.sampleRate} Hz, ${"%.2f".format(d.frames / d.sampleRate.toDouble())} s, " +
                    "${"%.1f".format(lufs)} LUFS (arquivo: ${kind.lufs}), pico ${"%.2f".format(peak)}, decodificada em $ms ms",
            )
            assertEquals(2, d.channels)
            assertEquals(48000, d.sampleRate)
            assertEquals(seconds, d.frames / 48000.0, 0.05)
            assertEquals(kind.lufs, lufs, 0.7)
            assertTrue("pico ${"%.2f".format(peak)}", peak <= 0.72)
        }
    }

    @Test
    fun rainFollowsTheMusicThroughThePlayer() {
        // tom de 1 kHz com chuva 0,5 e depois 1: tirando o tom, sobra a chuva, 14 LU abaixo da música no 0,5 e
        // 6 dB acima disso no 1 (como o motor web)
        // a primeira vez decodifica e guarda; uma segunda (como o app aberto de novo) lê o que ficou guardado
        val cache = File(context.cacheDir, "teste-chuva").apply { deleteRecursively() }
        val first = System.nanoTime()
        val warm = RainTextures(context.assets, cache)
        while (warm.textureFor(RainTextures.Kind.RAIN, 48000) == 0L) Thread.sleep(20)
        val firstMs = (System.nanoTime() - first) / 1_000_000
        val second = System.nanoTime()
        val rain = RainTextures(context.assets, cache)
        val deadline = System.currentTimeMillis() + 20_000
        while (rain.textureFor(RainTextures.Kind.RAIN, 44100) == 0L) {
            assertTrue("o loop de chuva não ficou pronto", System.currentTimeMillis() < deadline)
            Thread.sleep(50)
        }
        // tom baixo (−20 dBFS de pico): com chuva 1 o ganho fica abaixo do teto (1) do motor web
        val secondMs = (System.nanoTime() - second) / 1_000_000
        println("chuva pronta: a primeira vez em $firstMs ms, com o cache em $secondMs ms")
        assertTrue("com o cache a chuva devia ficar pronta bem mais rápido ($secondMs ms)", secondMs < firstMs / 2)
        cache.deleteRecursively()
        val file = toneWav("tom-1000-6s-baixo.wav", 1000.0, seconds = 6, amplitude = 0.1)
        val outs = listOf(0.0, 0.5, 1.0).map { level ->
            capture(file, EngineSettings(effectsOn = true, rainLevel = level), timeoutMs = 20_000, rain = rain) { _, _ -> }
        }
        val from = (4.5 * 44100).toInt()
        val to = (5.8 * 44100).toInt()
        fun window(out: ShortArray) = List(2) { c -> DoubleArray(to - from) { out[2 * (from + it) + c] / 32768.0 } }
        val music = kWeightedLufs(window(outs[0]), 44100)
        val rainHalf = kWeightedLufs(window(outs[1]).map { removeTone(it, 1000.0, 44100) }, 44100)
        val rainFull = kWeightedLufs(window(outs[2]).map { removeTone(it, 1000.0, 44100) }, 44100)
        // antes da primeira medida (200 ms = 8820 quadros) o som é o mesmo sem chuva
        var early = 0
        for (i in 0 until 8820 * 2) early = maxOf(early, abs(outs[1][i] - outs[0][i]))
        var later = 0
        for (i in 9000 * 2 until 12000 * 2) later = maxOf(later, abs(outs[1][i] - outs[0][i]))
        println(
            "chuva pelo ExoPlayer: música ${"%.1f".format(music)} LUFS, chuva 0,5 a ${"%.1f".format(rainHalf - music)} LU, " +
                "chuva 1 +${"%.2f".format(rainFull - rainHalf)} dB; diferença antes da primeira medida $early, logo depois $later",
        )
        assertEquals("chuva 0,5 em relação à música", -14.0, rainHalf - music, 1.5)
        assertEquals("chuva 1 contra 0,5", 6.02, rainFull - rainHalf, 0.3)
        assertEquals("chuva antes da primeira medida", 0, early)
        assertTrue("a chuva não entrou depois da primeira medida", later > 0)
    }

    @Test
    fun limiterHoldsLoudSoundLikeChrome() {
        // N4.7a: tom a −0,9 dBFS com médios +6 dB (+5 dBFS se nada segurasse): o limitador do Chrome deixa as
        // amostras em até −1,5 dBFS; no Normal o limitador não pega o tom (só os efeitos), mas a trava do volume
        // geral do tocador (N4.7c1) arredonda o que passa de −1,45 dBFS, até o teto de −1,1 dBFS
        val file = toneWav("tom-1000-4s-forte.wav", 1000.0, seconds = 4, amplitude = 0.9)
        val input = readTone(file)
        val loud = capture(file, EngineSettings(effectsOn = true, midGainDb = 6f), timeoutMs = 15_000) { _, _ -> }
        assertEquals("quadros", input.size, loud.size)
        val peak = loud.maxOf { abs(it.toInt()) } / 32768.0
        val peakDb = 20 * log10(peak)
        val level = rmsDb(loud, loud.size / 4, loud.size / 2) - rmsDb(input, input.size / 4, input.size / 2)
        println("limitador pelo ExoPlayer: pico ${"%.2f".format(peakDb)} dBFS, volume ${"%.2f".format(level)} dB em relação à entrada")
        assertTrue("pico ${"%.2f".format(peakDb)} dBFS acima do teto (−1,5)", peakDb <= -1.49)
        assertTrue("o limitador abafou demais (${"%.2f".format(level)} dB)", level > -4.0)
        val normal = capture(file, EngineSettings(), timeoutMs = 15_000) { _, _ -> }
        assertEquals("quadros no Normal", input.size, normal.size)
        val knee = Math.pow(10.0, -1.45 / 20) * 32768
        val ceiling = Math.pow(10.0, -1.1 / 20) * 32768
        var rounded = 0
        for (i in input.indices) {
            val a = abs(input[i].toInt())
            val b = abs(normal[i].toInt())
            if (a <= knee) {
                assertEquals("no Normal o som abaixo do joelho mudou (amostra $i)", input[i], normal[i])
            } else {
                rounded++
                assertTrue("no Normal a amostra $i passou do teto ou cresceu", b <= ceiling + 0.5 && b <= a)
                assertTrue("no Normal a amostra $i foi achatada demais (o limitador pegou o som original?)", b >= knee - 0.5)
            }
        }
        assertTrue("a trava do volume geral não arredondou o pico do Normal", rounded > 0)
        println("Normal com o tom a −0,9 dBFS: $rounded amostras arredondadas pela trava do volume geral, o resto igual")
    }

    @Test
    fun truePeakStaysBelowTheLimitThroughThePlayer() {
        // N4.8c: batidas secas de ruído no máximo do arquivo, com 8D e médios e agudos +6 dB. Só com a trava das
        // amostras, como no motor web, a onda entre elas chega a +0,8 dBTP (medido no PC); com a extra, até −1 dBTP
        val random = kotlin.random.Random(3)
        val file = stereoWav("batidas-4s.wav", 44100 * 4) { i -> if (i % 11025 >= 3000) 0 else if (random.nextBoolean()) 32767 else -32767 }
        val settings = EngineSettings(effectsOn = true, midGainDb = 6f, trebleGainDb = 6f, pan8d = true)
        val out = capture(file, settings, timeoutMs = 15_000) { _, _ -> }
        assertEquals("quadros", 44100 * 4 * 2, out.size)
        val peak = truePeakDb(out)
        println("pico verdadeiro pelo ExoPlayer, batidas com 8D e agudos: ${"%.2f".format(peak)} dBTP")
        assertTrue("pico verdadeiro ${"%.2f".format(peak)} dBTP acima de −1", peak <= -1.0)
        assertTrue("o som saiu baixo demais para testar a trava (${"%.2f".format(peak)} dBTP)", peak > -1.5)
    }

    @Test
    fun reverbCostOnThisPhone() {
        val rate = 44100
        val handle = NativeEngine.create(rate.toFloat(), 2, 8192)
        val decoded = RainTextures.decode(context.assets, RainTextures.Kind.RAIN.assetPath)
        val tr = System.nanoTime()
        val texture = NativeEngine.createRainTexture(decoded.pcm, decoded.channels, decoded.sampleRate, rate, -20.0)
        val textureMs = (System.nanoTime() - tr) / 1e6
        NativeEngine.setRainTexture(handle, 0, texture)
        try {
            val t0 = System.nanoTime()
            NativeEngine.setEffects(handle, true, 20f, 18000f, 2f, 0f, 0.5f, 0.2, 3, 0.52, true, 0.14, 0.5, 0.45, 0.5, 0.0) // catedral, 8D, fita e chuva
            val buildMs = (System.nanoTime() - t0) / 1e6
            NativeEngine.reset(handle)
            val block = 1024
            val input = ByteBuffer.allocateDirect(block * 4).order(ByteOrder.nativeOrder())
            val output = ByteBuffer.allocateDirect(block * 4 * 2 + 256).order(ByteOrder.nativeOrder())
            var seed = 7
            val blocks = rate * 60 / block
            val ms = DoubleArray(blocks)
            for (b in 0 until blocks) {
                input.clear()
                repeat(block * 2) {
                    seed = seed * 1664525 + 1013904223
                    input.putShort(((seed ushr 16) - 32768).toShort().let { v -> (v / 4).toShort() })
                }
                val s = System.nanoTime()
                NativeEngine.process(handle, input, block * 4, output, output.capacity())
                ms[b] = (System.nanoTime() - s) / 1e6
            }
            val sorted = ms.sorted()
            val avg = ms.average()
            val budget = block * 1000.0 / rate
            println(
                "custo no aparelho (motor inteiro com catedral, 8D, fita e chuva, blocos de $block = ${"%.1f".format(budget)} ms): " +
                    "média ${"%.2f".format(avg)} ms, 99% até ${"%.2f".format(sorted[blocks * 99 / 100])} ms, " +
                    "pior ${"%.2f".format(sorted.last())} ms (${"%.1f".format(avg / budget * 100)}% do tempo); " +
                    "preparar a catedral: ${"%.1f".format(buildMs)} ms; converter a chuva para $rate Hz: ${"%.0f".format(textureMs)} ms",
            )
            assertTrue("reverb pesado demais: ${"%.2f".format(avg)} ms por bloco", avg < budget * 0.3)
        } finally {
            NativeEngine.release(handle)
            NativeEngine.releaseRainTexture(texture)
        }
    }

    // ---------- ajudantes ----------

    private fun capture(
        file: File,
        settings: EngineSettings,
        timeoutMs: Long,
        rain: RainTextures? = null,
        during: (EngineProcessor, Handler) -> Unit,
    ): ShortArray {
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
        val engine = EngineProcessor(rain).apply { setSettings(settings) }
        val thread = HandlerThread("teste-filtros").apply { start() }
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
            during(engine, handler)
        }
        val finished = ended.await(timeoutMs, TimeUnit.MILLISECONDS)
        val done = CountDownLatch(1)
        handler.post {
            player?.release()
            done.countDown()
        }
        done.await(5, TimeUnit.SECONDS)
        thread.quitSafely()
        error?.let { throw AssertionError("erro ao tocar", it) }
        assertTrue("não terminou de tocar a tempo", finished)
        return toShorts(bytes.toByteArray())
    }

    /** Tira um tom puro (ajuste de seno e cosseno em janelas de 0,1 s); sobra o resto do som. */
    private fun removeTone(x: DoubleArray, hz: Double, rate: Int): DoubleArray {
        val out = x.copyOf()
        val win = rate / 10
        var start = 0
        while (start < x.size) {
            val end = minOf(x.size, start + win)
            var ss = 0.0
            var cc = 0.0
            var sc = 0.0
            var xs = 0.0
            var xc = 0.0
            for (i in start until end) {
                val sn = sin(2 * PI * hz * i / rate)
                val cs = kotlin.math.cos(2 * PI * hz * i / rate)
                ss += sn * sn
                cc += cs * cs
                sc += sn * cs
                xs += x[i] * sn
                xc += x[i] * cs
            }
            val det = ss * cc - sc * sc
            val a = (xs * cc - xc * sc) / det
            val b = (xc * ss - xs * sc) / det
            for (i in start until end) out[i] = x[i] - a * sin(2 * PI * hz * i / rate) - b * kotlin.math.cos(2 * PI * hz * i / rate)
            start = end
        }
        return out
    }

    /** Volume BS.1770 (ponderação K, sem portas: os sinais aqui não têm silêncio), como `measureLoudnessAndPeak`. */
    private fun kWeightedLufs(channels: List<DoubleArray>, rate: Int): Double {
        // coeficientes do BS.1770 para 48 kHz (o motor web usa os mesmos em 44,1 kHz; erro < 0,5 dB)
        val b1 = doubleArrayOf(1.53512485958697, -2.69169618940638, 1.19839281085285)
        val a1 = doubleArrayOf(-1.69065929318241, 0.73248077421585)
        val a2 = doubleArrayOf(-1.99004745483398, 0.99007225036621)
        var total = 0.0
        for (data in channels) {
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0; var u1 = 0.0; var u2 = 0.0; var z1 = 0.0; var z2 = 0.0
            var sum = 0.0
            for (x in data) {
                val y = b1[0] * x + b1[1] * x1 + b1[2] * x2 - a1[0] * y1 - a1[1] * y2
                x2 = x1; x1 = x; y2 = y1; y1 = y
                val z = y - 2 * u1 + u2 - a2[0] * z1 - a2[1] * z2
                u2 = u1; u1 = y; z2 = z1; z1 = z
                sum += z * z
            }
            total += sum / data.size
        }
        return -0.691 + 10 * log10(total)
    }

    private fun toShorts(raw: ByteArray): ShortArray {
        val out = ShortArray(raw.size / 2)
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        return out
    }

    /** Amplitude de uma frequência (correlação com seno e cosseno) no canal esquerdo. */
    private fun harmonic(stereo: ShortArray, hz: Double, from: Int, to: Int): Double {
        var s = 0.0
        var c = 0.0
        for (i in from until to) {
            val ph = 2 * PI * hz * i / 44100
            s += stereo[2 * i] * sin(ph)
            c += stereo[2 * i] * kotlin.math.cos(ph)
        }
        return 2 * kotlin.math.sqrt(s * s + c * c) / (to - from)
    }

    private fun rmsDb(stereo: ShortArray, fromFrame: Int, toFrame: Int): Double {
        var e = 0.0
        for (i in fromFrame until toFrame) e += stereo[2 * i].toDouble() * stereo[2 * i]
        return 10 * log10(e / (toFrame - fromFrame) + 1e-30)
    }

    /** Segunda diferença ÷ pico local: fixa num seno, dispara num estalo (como no teste do PC). */
    private fun worstCurvature(stereo: ShortArray, from: Int, to: Int): Double {
        val frames = stereo.size / 2
        val left = IntArray(frames) { stereo[2 * it].toInt() }
        var worst = 0.0
        for (i in max(from, 1) until minOf(to, frames - 1)) {
            var peak = 1
            for (k in max(0, i - 220) until minOf(frames, i + 220)) peak = max(peak, abs(left[k]))
            val d2 = abs(left[i + 1] - 2 * left[i] + left[i - 1]).toDouble()
            worst = max(worst, d2 / peak)
        }
        return worst
    }

    /** Tempo de queda: integral de Schroeder e reta entre −5 e −25 dB (T20 × 3), canal esquerdo. */
    private fun rt60(stereo: ShortArray, from: Int): Double {
        val frames = stereo.size / 2 - from
        val edc = DoubleArray(frames)
        var acc = 0.0
        for (i in frames - 1 downTo 0) {
            val v = stereo[2 * (from + i)].toDouble()
            acc += v * v
            edc[i] = acc
        }
        var t5 = -1.0
        var t25 = -1.0
        for (i in 0 until frames) {
            val db = 10 * log10(edc[i] / edc[0] + 1e-300)
            if (t5 < 0 && db <= -5) t5 = i / 44100.0
            if (t25 < 0 && db <= -25) {
                t25 = i / 44100.0
                break
            }
        }
        return (t25 - t5) * 3
    }

    /** Pico entre as amostras (4x, 48 pontos por fase, como o BS.1770), o maior dos dois lados. */
    private fun truePeakDb(stereo: ShortArray): Double {
        val taps = Array(4) { p ->
            DoubleArray(48) { k ->
                val t = (k - 23) - p / 4.0
                if (t == 0.0) 1.0 else sin(PI * t) / (PI * t) * (0.5 + 0.5 * kotlin.math.cos(PI * t / 24))
            }
        }
        var peak = 0.0
        for (c in 0..1) {
            for (n in 23 until stereo.size / 2 - 24) {
                for (h in taps) {
                    var y = 0.0
                    for (k in 0 until 48) y += h[k] * stereo[2 * (n + k - 23) + c]
                    peak = max(peak, abs(y))
                }
            }
        }
        return 20 * log10(peak / 32768)
    }

    private fun impulseWav(name: String, seconds: Int): File = stereoWav(name, 44100 * seconds) { i -> if (i == 4410) 29000 else 0 }

    private fun readTone(file: File): ShortArray = toShorts(file.readBytes().copyOfRange(44, file.length().toInt()))

    private fun toneWav(name: String, hz: Double, seconds: Int, amplitude: Double = 0.4): File =
        stereoWav(name, 44100 * seconds) { i -> (amplitude * 32767 * sin(2 * PI * hz * i / 44100)).roundToInt() }

    /** WAV estéreo de 16 bits a 44,1 kHz, com o mesmo som dos dois lados. */
    private fun stereoWav(name: String, frames: Int, sample: (Int) -> Int): File {
        val data = frames * 4
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(44100)
        b.putInt(44100 * 4).putShort(4).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        for (i in 0 until frames) {
            val s = sample(i).toShort()
            b.putShort(s).putShort(s)
        }
        return File(context.cacheDir, name).apply { writeBytes(b.array()) }
    }
}

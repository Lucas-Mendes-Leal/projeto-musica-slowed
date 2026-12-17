package com.slowcore.bench

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Bancada da N0.3. Comandada pelo adb:
 *  am start -n com.slowcore.bench/.MainActivity --es cmd dsp
 *  am start -n com.slowcore.bench/.MainActivity --es cmd play --es file teste.wav --es chain native --es rateMode live --ef rate 0.8 --ei buffer 500
 *  am start -n com.slowcore.bench/.MainActivity --es cmd rate --ef rate 1.25
 *  am start -n com.slowcore.bench/.MainActivity --es cmd stop
 * Resultados no logcat com a etiqueta SlowBench.
 */
@UnstableApi
class MainActivity : Activity() {
    private lateinit var text: TextView
    private var controller: MediaController? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply { setPadding(32, 64, 32, 32); textSize = 13f }
        setContentView(ScrollView(this).apply { addView(text) })
        show("SlowCore Bancada (N0.3). Use os comandos do adb.")
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun show(line: String) { Log.i("SlowBench", line); main.post { text.append(line + "\n") } }

    private fun handle(intent: Intent?) {
        when (intent?.getStringExtra("cmd")) {
            "dsp" -> Thread({ runDsp(intent.getStringExtra("only")) }, "bench-dsp").apply { priority = Thread.MAX_PRIORITY }.start()
            "play" -> play(intent)
            "rate" -> setRate(intent.getFloatExtra("rate", 1f))
            "stop" -> stopAll()
        }
    }

    // ---------- Parte A: custo da cadeia por bloco ----------
    private fun source(fs: Int, seconds: Int): FloatArray {
        val n = fs * seconds
        val out = FloatArray(n * 2)
        var r = 12345
        for (i in 0 until n) {
            val t = i.toDouble() / fs
            var v = 0.18 * sin(2 * PI * 110 * t) + 0.12 * sin(2 * PI * 220.5 * t) + 0.08 * sin(2 * PI * 330 * t) + 0.06 * sin(2 * PI * 1760 * t)
            r = r xor (r shl 13); r = r xor (r ushr 17); r = r xor (r shl 5)
            val beat = ((t * 2) % 1.0) < 0.05
            if (beat) v += (r.toUInt().toDouble() / 4294967296.0 * 2 - 1) * 0.5
            out[2 * i] = v.toFloat(); out[2 * i + 1] = (v * 0.9).toFloat()
        }
        return out
    }

    private data class Result(val name: String, val signalMean: Double, val signalP99: Double, val max: Double, val tailMean: Double, val peak: Double)

    private fun summarize(name: String, times: DoubleArray, blocks: Int, tailFrom: Int, peak: Double): Result {
        val warm = 20 // ignora os primeiros blocos (aquecimento)
        val sig = times.copyOfRange(warm, tailFrom).sorted()
        val tail = times.copyOfRange(tailFrom, blocks)
        val r = Result(name, sig.average(), sig[(sig.size * 0.99).toInt()], times.copyOfRange(warm, blocks).max(), tail.average(), peak)
        val budget = 1024 * 1000.0 / 48000
        show(String.format(java.util.Locale.US,
            "dsp {\"caso\":\"%s\",\"mediaMs\":%.3f,\"p99Ms\":%.3f,\"maxMs\":%.3f,\"caudaMs\":%.3f,\"usoTempoReal\":%.1f,\"pico\":%.3f}",
            name, r.signalMean, r.signalP99, r.max, r.tailMean, 100 * r.signalMean / budget, peak))
        return r
    }

    private fun runDsp(only: String?) {
        val fs = 48000; val block = 1024
        val src = source(fs, 10)
        val blocks = (30.0 * fs / block).toInt()       // 30 s de saída
        val tailFrom = (22.0 * fs / block).toInt()      // depois de 22 s só sobra cauda do reverb/silêncio
        show("dsp inicio: blocos=$blocks orcamentoMs=${"%.2f".format(block * 1000.0 / fs)}")
        val hot = FloatArray(src.size) { src[it] * 4f } // +12 dB para testar o limitador
        fun cpp(name: String, partition: Int = 512, naive: Boolean = false, reverb: Boolean = true, textures: Boolean = true, ftz: Boolean = true, ir: Float = 3f, input: FloatArray = src) {
            if (only != null && !name.startsWith(only)) return
            val t = NativeChain.benchBlocks(input, fs.toFloat(), 0.8f, ir, partition, naive, reverb, textures, ftz, block, blocks)
            summarize(name, t, blocks, tailFrom, t[blocks])
        }
        fun kt(name: String, partition: Int = 512, textures: Boolean = true) {
            if (only != null && !name.startsWith(only)) return
            val chain = KotlinChain(fs.toFloat(), 0.8f, 3f, partition, true, textures)
            val out = FloatArray(2 * block); val pos = DoubleArray(1); val times = DoubleArray(blocks)
            for (b in 0 until blocks) {
                val t0 = System.nanoTime()
                chain.process(src, src.size / 2, pos, out, block)
                times[b] = (System.nanoTime() - t0) / 1e6
            }
            summarize(name, times, blocks, tailFrom, chain.peak.toDouble())
        }
        cpp("cpp_semReverb", reverb = false)
        cpp("cpp_semNada", reverb = false, textures = false)
        cpp("cpp_ss_p256", partition = 256)
        cpp("cpp_ss_p512", partition = 512)
        cpp("cpp_ss_p1024", partition = 1024)
        cpp("cpp_ss_p2048", partition = 2048)
        cpp("cpp_ss_p512_ir1s", partition = 512, ir = 1f)
        cpp("cpp_ss_p512_ir4s", partition = 512, ir = 4f)
        cpp("cpp_ss_p512_semFTZ", partition = 512, ftz = false)
        cpp("cpp_ingenua_p512", partition = 512, naive = true)
        kt("kotlin_ingenua_p512_1a")
        kt("kotlin_ingenua_p512_2a")
        // Números minúsculos (denormais): sem texturas a cauda fica em silêncio de verdade
        cpp("den_cpp_semFTZ", textures = false, ftz = false)
        cpp("den_cpp_comFTZ", textures = false, ftz = true)
        kt("den_kotlin", textures = false)
        cpp("lim_cpp_+12dB", input = hot)
        show("dsp fim")
    }

    // ---------- Parte B: reprodução real pelo Media3 ----------
    private fun play(intent: Intent) {
        BenchConfig.chain = intent.getStringExtra("chain") ?: "native"
        BenchConfig.rateMode = intent.getStringExtra("rateMode") ?: "live"
        BenchConfig.rate = intent.getFloatExtra("rate", 0.8f)
        BenchConfig.bufferMs = intent.getIntExtra("buffer", 500)
        BenchConfig.offload = intent.getBooleanExtra("offload", false)
        BenchConfig.ftz = intent.getBooleanExtra("ftz", true)
        BenchConfig.reverb = intent.getBooleanExtra("reverb", true)
        BenchConfig.textures = intent.getBooleanExtra("textures", true)
        BenchConfig.partition = intent.getIntExtra("partition", 512)
        val file = File(getExternalFilesDir(null), intent.getStringExtra("file") ?: "teste.wav")
        stopAll()
        main.postDelayed({
            val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
            val future = MediaController.Builder(this, token).buildAsync()
            future.addListener({
                val c = future.get(); controller = c
                c.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                if (BenchConfig.chain == "sonic" || (BenchConfig.chain == "native" && BenchConfig.rateMode == "params")) {
                    c.setPlaybackParameters(PlaybackParameters(BenchConfig.rate, BenchConfig.rate))
                }
                c.prepare(); c.play()
                show("play ${file.name} chain=${BenchConfig.chain} rateMode=${BenchConfig.rateMode} rate=${BenchConfig.rate} buffer=${BenchConfig.bufferMs}")
            }, MoreExecutors.directExecutor())
        }, 800)
    }

    private fun setRate(rate: Float) {
        val c = controller ?: return
        if (BenchConfig.chain == "native" && BenchConfig.rateMode == "live") BenchConfig.processor?.setRate(rate)
        else c.setPlaybackParameters(PlaybackParameters(rate, rate))
        show("rate $rate")
    }

    private fun stopAll() {
        controller?.run { stop(); release() }
        controller = null
        stopService(Intent(this, PlaybackService::class.java))
    }
}

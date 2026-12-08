package com.slowcore.studio.experiments

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.session.MediaSessionManager
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Experimento da pesquisa 2 ("relógio acelerado"). Não é teste de regressão.
 * Com as permissões do shell (as mesmas que o Shizuku/ADB dá), registra uma rota de áudio
 * LOOP_BACK só para o app alvo: o som dele deixa de ir para o alto-falante e passa a ir para
 * um "alto-falante virtual" lido por nós. Lemos esse áudio no ritmo pedido (pace) e medimos
 * se o app passa a entregar áudio mais rápido que o tempo real. O áudio é só contado e descartado
 * (nada é gravado nem tocado).
 * Argumentos: -e pkg <pacote> -e seconds <s> -e pace <ritmo, 0 = o mais rápido possível>
 * Rodar com: am instrument -w --no-hidden-api-checks ...
 */
@RunWith(AndroidJUnit4::class)
class LoopbackClockProbe {
    @Test
    fun probe() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val pkg = args.getString("pkg") ?: return
        val seconds = args.getString("seconds")?.toDoubleOrNull() ?: 10.0
        val pace = args.getString("pace")?.toDoubleOrNull() ?: 0.0
        val ctx: Context = instrumentation.targetContext
        val ui = instrumentation.uiAutomation
        ui.adoptShellPermissionIdentity()
        var policy: Any? = null
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        try {
            val uid = args.getString("uid")?.toIntOrNull() ?: ctx.packageManager.getPackageUid(pkg, 0)
            val sampleRate = 48000
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            val ruleBuilderCls = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
            val ruleBuilder = ruleBuilderCls.getConstructor().newInstance()
            ruleBuilderCls.getMethod("addMixRule", Int::class.javaPrimitiveType, Any::class.java)
                .invoke(ruleBuilder, RULE_MATCH_UID, uid)
            val rule = ruleBuilderCls.getMethod("build").invoke(ruleBuilder)

            val mixBuilderCls = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
            val mixBuilder = mixBuilderCls.getConstructor(rule.javaClass).newInstance(rule)
            mixBuilderCls.getMethod("setFormat", AudioFormat::class.java).invoke(mixBuilder, format)
            mixBuilderCls.getMethod("setRouteFlags", Int::class.javaPrimitiveType).invoke(mixBuilder, ROUTE_FLAG_LOOP_BACK)
            val mix = mixBuilderCls.getMethod("build").invoke(mixBuilder)
            val mixCls = mix.javaClass

            val policyBuilderCls = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
            val policyBuilder = policyBuilderCls.getConstructor(Context::class.java).newInstance(ctx)
            policyBuilderCls.getMethod("addMix", mixCls).invoke(policyBuilder, mix)
            policy = policyBuilderCls.getMethod("build").invoke(policyBuilder)
            val policyCls = policy!!.javaClass

            val res = AudioManager::class.java.getMethod("registerAudioPolicy", policyCls).invoke(am, policy) as Int
            Log.i(TAG, "registerAudioPolicy=$res (0 = ok) uid=$uid")
            if (res != 0) return
            val record = policyCls.getMethod("createAudioRecordSink", mixCls).invoke(policy, mix) as AudioRecord
            record.startRecording()

            val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val controller = msm.getActiveSessions(null).firstOrNull { it.packageName == pkg }
            val posBefore = controller?.playbackState?.position

            val buf = ByteArray(4096)
            var frames = 0L
            var silentFrames = 0L
            val start = SystemClock.elapsedRealtimeNanos()
            var nextLog = 1.0
            while (true) {
                val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
                if (elapsed >= seconds) break
                val n = record.read(buf, 0, buf.size)
                if (n <= 0) { Thread.sleep(2); continue }
                val f = n / 4
                frames += f
                var peak = 0
                var i = 0
                while (i + 1 < n) { val s = (buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8); val a = kotlin.math.abs(s.toShort().toInt()); if (a > peak) peak = a; i += 2 }
                if (peak < 8) silentFrames += f
                if (pace > 0) {
                    val due = frames / (sampleRate * pace)
                    val now = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
                    if (due > now) Thread.sleep(((due - now) * 1000).toLong())
                }
                if (elapsed >= nextLog) {
                    Log.i(TAG, String.format("t=%.1fs audio=%.1fs ritmo=%.2fx silencio=%.0f%%", elapsed, frames / sampleRate.toDouble(), frames / sampleRate.toDouble() / elapsed, 100.0 * silentFrames / frames))
                    nextLog += 1.0
                }
            }
            val total = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
            record.stop(); record.release()
            Thread.sleep(1200)
            val posAfter = controller?.playbackState?.position
            Log.i(TAG, String.format("FIM %s: relogio=%.1fs audio_entregue=%.1fs ritmo_medio=%.2fx silencio=%.0f%% pos_app %s -> %s ms",
                pkg, total, frames / sampleRate.toDouble(), frames / sampleRate.toDouble() / total, 100.0 * silentFrames / maxOf(frames, 1), posBefore, posAfter))
        } catch (t: Throwable) {
            Log.e(TAG, "falhou: ${t.javaClass.name}: ${t.cause ?: t.message}")
        } finally {
            policy?.let { runCatching { AudioManager::class.java.getMethod("unregisterAudioPolicy", it.javaClass).invoke(am, it) } }
            ui.dropShellPermissionIdentity()
        }
    }

    private companion object {
        const val TAG = "ClockProbe"
        const val RULE_MATCH_UID = 0x1 shl 2
        const val ROUTE_FLAG_LOOP_BACK = 0x1 shl 1
    }
}

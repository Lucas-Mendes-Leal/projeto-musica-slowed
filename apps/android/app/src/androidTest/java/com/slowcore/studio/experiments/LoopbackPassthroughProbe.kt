package com.slowcore.studio.experiments

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.slowcore.studio.audiofx.PresetCatalog
import com.slowcore.studio.dsp.StudioDsp
import com.slowcore.studio.lab.LabSteps
import com.slowcore.studio.lab.PassthroughPump
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Spike 5C.2, caminho "Opções avançadas" (Shizuku/ADB). Não é teste de regressão.
 * Com as permissões do shell, registra a rota LOOP_BACK só para o app alvo: o som dele sai do
 * alto-falante e vem só para nós, sem pedido de captura e sem truque de mute. Tocamos a cópia
 * de volta sem efeito e medimos atraso, engasgos e silêncio. Nada é gravado em arquivo.
 * Argumentos: -e uid <uid do app> -e seconds <s> [-e outms <buffer da saída em ms>]
 *   5C.3: [-e steps "normal:5,nightcore:8,-3:6"] (roteiro de tom) [-e gaindb <dB>]
 * Rodar com: am instrument -w --no-hidden-api-checks -e class ...LoopbackPassthroughProbe ...
 */
@RunWith(AndroidJUnit4::class)
class LoopbackPassthroughProbe {
    @Test
    fun probe() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val uid = args.getString("uid")?.toIntOrNull() ?: return
        val seconds = args.getString("seconds")?.toDoubleOrNull() ?: 12.0
        val ctx: Context = instrumentation.targetContext
        val ui = instrumentation.uiAutomation
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        ui.adoptShellPermissionIdentity()
        var policy: Any? = null
        var track: AudioTrack? = null
        var dsp: StudioDsp? = null
        try {
            val steps = LabSteps.parse(args.getString("steps"), PresetCatalog.load(ctx))
            val gainDb = args.getString("gaindb")?.toFloatOrNull() ?: 0f
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
            val route = LoopbackRoute.register(ctx, am, uid, format)
            if (route == null) {
                Log.e(TAG, "rota recusada")
                return
            }
            policy = route.policy
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(format)
                .setBufferSizeInBytes(
                    AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT) * 2,
                )
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            // -e outms <ms>: encolhe o buffer da saída para medir quanto do atraso vem dela
            args.getString("outms")?.toIntOrNull()?.let { ms ->
                track.bufferSizeInFrames = SAMPLE_RATE * ms / 1000
            }
            Log.i(TAG, "INICIO rota LOOP_BACK uid=$uid segundos=$seconds ganho=$gainDb dB passos=${steps.size}")
            val pump = PassthroughPump(route.record, track, SAMPLE_RATE, 2) { Log.i(TAG, it) }
            if (steps.isNotEmpty() || gainDb != 0f) {
                val engine = StudioDsp(SAMPLE_RATE, 2, SAMPLE_RATE / 10).also { it.setGainDb(gainDb) }
                dsp = engine
                pump.processor = { buffer, length -> engine.process(buffer, length) }
            }
            fun apply(second: Int) {
                val step = LabSteps.stepAt(steps, second) ?: return
                dsp?.setPitchSemitones(step.semitones)
                Log.i(TAG, "TOM ${step.label} ${"%+.2f".format(step.semitones)} semitons por ${step.seconds}s")
            }
            apply(0)
            val total = if (steps.isEmpty()) seconds else LabSteps.totalSeconds(steps).toDouble()
            val summary = pump.run(total) { second, _ ->
                val next = LabSteps.stepAt(steps, second + 1)
                if (next != null && next !== LabSteps.stepAt(steps, second)) apply(second + 1)
            }
            route.record.release()
            Log.i(
                TAG,
                "RESUMO rota tempo=${"%.1f".format(summary.seconds)}s copia=${"%.1f".format(summary.avgRmsDb)} dBFS " +
                    "silencio=${"%.1f".format(summary.silentPercent)}% engasgos=${summary.underruns} " +
                    "atraso_mediano=${summary.medianLatencyMs?.let { "%.0f ms".format(it) } ?: "-"} " +
                    "carga_media=${summary.avgDspLoadPercent?.let { "%.1f%%".format(it) } ?: "-"}",
            )
        } catch (t: Throwable) {
            Log.e(TAG, "falhou: ${t.javaClass.name}: ${t.cause ?: t.message}")
        } finally {
            track?.release()
            dsp?.close()
            policy?.let { runCatching { AudioManager::class.java.getMethod("unregisterAudioPolicy", it.javaClass).invoke(am, it) } }
            ui.dropShellPermissionIdentity()
        }
    }

    private companion object {
        const val TAG = "LoopbackLab"
        const val SAMPLE_RATE = 48_000
    }
}

/** AudioPolicy com rota LOOP_BACK para um UID (APIs de sistema, por reflexão). */
internal object LoopbackRoute {
    class Registered(val policy: Any, val record: AudioRecord)

    private const val RULE_MATCH_UID = 0x1 shl 2
    private const val ROUTE_FLAG_LOOP_BACK = 0x1 shl 1

    fun register(ctx: Context, am: AudioManager, uid: Int, format: AudioFormat): Registered? {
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

        val policyBuilderCls = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
        val policyBuilder = policyBuilderCls.getConstructor(Context::class.java).newInstance(ctx)
        policyBuilderCls.getMethod("addMix", mix.javaClass).invoke(policyBuilder, mix)
        val policy = policyBuilderCls.getMethod("build").invoke(policyBuilder)

        val res = AudioManager::class.java.getMethod("registerAudioPolicy", policy.javaClass).invoke(am, policy) as Int
        if (res != 0) return null
        val record = policy.javaClass.getMethod("createAudioRecordSink", mix.javaClass).invoke(policy, mix) as AudioRecord
        return Registered(policy, record)
    }
}

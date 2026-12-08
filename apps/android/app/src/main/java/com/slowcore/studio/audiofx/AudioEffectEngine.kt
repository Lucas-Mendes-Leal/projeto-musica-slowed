package com.slowcore.studio.audiofx

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.roundToInt

/**
 * Aplica Reverb, EQ (graves/médios/agudos/cortes) e Limiter numa sessão de áudio
 * de outro app usando só as APIs oficiais do Android (sem root, sem tocar em DRM).
 *
 * - API 28+: DynamicsProcessing (EQ de 10 bandas + limiter anti-estouro).
 * - API 26–27: Equalizer com ganhos normalizados (nunca acima de 0 dB) e, se o
 *   Equalizer falhar, BassBoost.
 * - Reverb: EnvironmentalReverb e, se o aparelho não suportar, PresetReverb.
 *
 * Cada efeito é criado num try/catch próprio: um efeito indisponível no aparelho
 * não derruba os outros. Sempre chame [release] ao desligar.
 */
class AudioEffectEngine(private val sdkInt: Int = Build.VERSION.SDK_INT) {

    enum class ReverbKind { NONE, ENVIRONMENTAL, PRESET }

    data class Status(
        val sessionId: Int?,
        val active: Boolean,
        val dynamicsProcessing: Boolean,
        val equalizer: Boolean,
        val bassBoost: Boolean,
        val reverb: ReverbKind,
        val errors: List<String>,
    ) {
        val anyEffect: Boolean
            get() = dynamicsProcessing || equalizer || bassBoost || reverb != ReverbKind.NONE
    }

    private var sessionId: Int? = null
    private var dynamics: DynamicsProcessing? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var environmentalReverb: EnvironmentalReverb? = null
    private var presetReverb: PresetReverb? = null
    private val errors = mutableListOf<String>()

    /** Liga (ou atualiza) os efeitos na sessão. Plano inativo = libera tudo. */
    fun apply(targetSessionId: Int, plan: NativeEffectPlan): Status {
        if (!plan.active) {
            release()
            return status(plan)
        }
        if (sessionId != targetSessionId) {
            release()
            sessionId = targetSessionId
        }
        applyEq(targetSessionId, plan)
        applyReverb(targetSessionId, plan)
        return status(plan)
    }

    fun release() {
        listOf<AudioEffect?>(dynamics, equalizer, bassBoost, environmentalReverb, presetReverb)
            .forEach { effect ->
                runCatching {
                    effect?.enabled = false
                    effect?.release()
                }
            }
        dynamics = null
        equalizer = null
        bassBoost = null
        environmentalReverb = null
        presetReverb = null
        sessionId = null
        errors.clear()
    }

    private fun applyEq(session: Int, plan: NativeEffectPlan) {
        // sdkInt permite forçar o caminho antigo em testes no aparelho
        if (sdkInt >= Build.VERSION_CODES.P &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            applyDynamicsProcessing(session, plan)
        ) {
            return
        }
        if (applyEqualizer(session, plan)) return
        applyBassBoost(session, plan)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun applyDynamicsProcessing(session: Int, plan: NativeEffectPlan): Boolean {
        val cutoffs = AudioEffectPresetMapper.bandCutoffsHz()
        return try {
            val existing = dynamics
            if (existing == null) {
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    CHANNELS,
                    true, cutoffs.size, // pre-EQ
                    false, 0, // MBC
                    false, 0, // post-EQ
                    true, // limiter
                ).build()
                val eq = DynamicsProcessing.Eq(true, true, cutoffs.size)
                cutoffs.forEachIndexed { i, cutoff ->
                    eq.setBand(i, DynamicsProcessing.EqBand(true, cutoff, plan.bandGainsDb[i]))
                }
                config.setPreEqAllChannelsTo(eq)
                config.setLimiterAllChannelsTo(limiter(plan))
                config.setInputGainAllChannelsTo(plan.inputGainDb)
                dynamics = DynamicsProcessing(PRIORITY, session, config).also { it.enabled = true }
            } else {
                cutoffs.forEachIndexed { i, cutoff ->
                    existing.setPreEqBandAllChannelsTo(
                        i,
                        DynamicsProcessing.EqBand(true, cutoff, plan.bandGainsDb[i]),
                    )
                }
                existing.setLimiterAllChannelsTo(limiter(plan))
                existing.setInputGainAllChannelsTo(plan.inputGainDb)
                existing.enabled = true
            }
            true
        } catch (error: RuntimeException) {
            recordError("DynamicsProcessing", error)
            runCatching { dynamics?.release() }
            dynamics = null
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun limiter(plan: NativeEffectPlan) = DynamicsProcessing.Limiter(
        true, // inUse
        true, // enabled
        0, // linkGroup
        1f, // attack (ms)
        60f, // release (ms)
        10f, // ratio
        plan.limiterThresholdDb,
        0f, // postGain
    )

    private fun applyEqualizer(session: Int, plan: NativeEffectPlan): Boolean {
        return try {
            val eq = equalizer ?: Equalizer(PRIORITY, session).also { equalizer = it }
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            for (band in 0 until eq.numberOfBands) {
                val hz = eq.getCenterFreq(band.toShort()) / 1000f
                val gainDb = AudioEffectPresetMapper.interpolateGainDb(hz, plan.fallbackBandGainsDb)
                val mb = (gainDb * 100f).roundToInt().coerceIn(minMb, maxMb)
                eq.setBandLevel(band.toShort(), mb.toShort())
            }
            eq.enabled = true
            true
        } catch (error: RuntimeException) {
            recordError("Equalizer", error)
            runCatching { equalizer?.release() }
            equalizer = null
            false
        }
    }

    private fun applyBassBoost(session: Int, plan: NativeEffectPlan) {
        try {
            val boost = bassBoost ?: BassBoost(PRIORITY, session).also { bassBoost = it }
            if (boost.strengthSupported) {
                boost.setStrength(plan.bassBoostStrength.toShort())
            }
            boost.enabled = plan.bassBoostStrength > 0
        } catch (error: RuntimeException) {
            recordError("BassBoost", error)
            runCatching { bassBoost?.release() }
            bassBoost = null
        }
    }

    private fun applyReverb(session: Int, plan: NativeEffectPlan) {
        val reverb = plan.reverb
        if (reverb == null) {
            runCatching { environmentalReverb?.enabled = false }
            runCatching { presetReverb?.enabled = false }
            return
        }
        if (presetReverb == null && applyEnvironmentalReverb(session, reverb)) return
        applyPresetReverb(session, reverb)
    }

    private fun applyEnvironmentalReverb(session: Int, plan: ReverbPlan): Boolean {
        return try {
            val r = environmentalReverb ?: EnvironmentalReverb(PRIORITY, session)
                .also { environmentalReverb = it }
            r.roomLevel = plan.roomLevelMb.toShort()
            r.roomHFLevel = plan.roomHfLevelMb.toShort()
            r.decayTime = plan.decayTimeMs
            r.decayHFRatio = plan.decayHfRatioPermille.toShort()
            r.reflectionsLevel = plan.reflectionsLevelMb.toShort()
            r.reverbLevel = plan.reverbLevelMb.toShort()
            r.reverbDelay = plan.reverbDelayMs
            r.diffusion = plan.diffusionPermille.toShort()
            r.density = plan.densityPermille.toShort()
            r.enabled = true
            true
        } catch (error: RuntimeException) {
            recordError("EnvironmentalReverb", error)
            runCatching { environmentalReverb?.release() }
            environmentalReverb = null
            false
        }
    }

    private fun applyPresetReverb(session: Int, plan: ReverbPlan) {
        try {
            val r = presetReverb ?: PresetReverb(PRIORITY, session).also { presetReverb = it }
            r.preset = plan.presetFallback
            r.enabled = true
        } catch (error: RuntimeException) {
            recordError("PresetReverb", error)
            runCatching { presetReverb?.release() }
            presetReverb = null
        }
    }

    private fun recordError(effect: String, error: RuntimeException) {
        val message = "$effect indisponível: ${error.javaClass.simpleName}"
        if (message !in errors) errors.add(message)
        Log.w(TAG, message, error)
    }

    private fun status(plan: NativeEffectPlan) = Status(
        sessionId = sessionId,
        active = plan.active,
        dynamicsProcessing = dynamics != null,
        equalizer = equalizer != null,
        bassBoost = bassBoost != null,
        reverb = when {
            environmentalReverb?.let { runCatching { it.enabled }.getOrDefault(false) } == true ->
                ReverbKind.ENVIRONMENTAL
            presetReverb?.let { runCatching { it.enabled }.getOrDefault(false) } == true ->
                ReverbKind.PRESET
            else -> ReverbKind.NONE
        },
        errors = errors.toList(),
    )

    private companion object {
        const val TAG = "SlowCoreAudioFx"
        const val PRIORITY = 0
        const val CHANNELS = 2
    }
}

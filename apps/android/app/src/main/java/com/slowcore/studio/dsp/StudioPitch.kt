package com.slowcore.studio.dsp

import com.slowcore.studio.audiofx.NativePresetSettings
import kotlin.math.abs
import kotlin.math.ln

/**
 * Tom da Camada B a partir do catálogo oficial (packages/audio-presets).
 *
 * Sobre outros apps o tempo não muda (não existe áudio "do futuro"), então o preset vira só
 * a parte do tom: um disco a `speed`× sobe ou desce `12·log2(speed)` semitons quando
 * `preservePitch` é falso, mais o `pitchSemitones` próprio do preset. Ex.: Nightcore 1,28× →
 * +4,27 ("Nightcore leve"); Slowed 0,85× → -2,81.
 */
object StudioPitch {
    const val MIN_SEMITONES = -12f
    const val MAX_SEMITONES = 12f

    fun semitonesForSpeed(speed: Double): Double {
        require(speed > 0.0 && speed.isFinite()) { "velocidade inválida: $speed" }
        return 12.0 * ln(speed) / ln(2.0)
    }

    fun semitonesFor(preset: NativePresetSettings): Float {
        if (!preset.enabled) return 0f
        val fromSpeed = if (preset.preservePitch || abs(preset.speed - 1f) < 0.005f) 0.0 else semitonesForSpeed(preset.speed.toDouble())
        return (fromSpeed + preset.pitchSemitones).toFloat().coerceIn(MIN_SEMITONES, MAX_SEMITONES)
    }
}

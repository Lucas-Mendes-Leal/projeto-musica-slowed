package com.slowcore.core.presets

/**
 * Formas dos dados de `packages/audio-presets` (fonte única). Os valores vêm do
 * `GeneratedPresetData`, gerado a cada build; números em Double, como no TypeScript.
 */
data class AudioSettings(
    val presetId: String,
    val enabled: Boolean,
    val speed: Double,
    val preservePitch: Boolean,
    val pitchSemitones: Double,
    val reverbRoom: String,
    val reverbWet: Double,
    val bassBoostDb: Double,
    val midGainDb: Double,
    val trebleGainDb: Double,
    val highPassHz: Double,
    val lowPassHz: Double,
    val saturation: Double,
    val pan8dEnabled: Boolean,
    val pan8dRateHz: Double,
    /** Fase 6/7: ambientes misturados ao preset de velocidade (null = sem mistura). */
    val ambienceId: String? = null,
    val secondAmbienceId: String? = null,
    /** Etapa 6.4: texturas (0 = desligada). */
    val wowFlutter: Double = 0.0,
    val tapeHiss: Double = 0.0,
    val rainLevel: Double = 0.0,
    val stormLevel: Double = 0.0,
)

/** Faixa de ritmo do modo Automático (Auto-BPM) de um preset de velocidade. */
data class AutoBpmRange(
    val direction: String,
    val referenceSlowBpm: Double,
    val referenceFastBpm: Double,
    val minBpm: Double,
    val idealBpm: Double,
    val maxBpm: Double,
    val minSpeed: Double,
    val maxSpeed: Double,
)

data class PresetDefinition(
    val id: String,
    val label: String,
    val shortLabel: String,
    val description: String,
    val family: String,
    val settings: AudioSettings,
    val autoBpm: AutoBpmRange?,
)

/** Limite de um ajuste; `default` é null onde o TypeScript não define (ex.: BPM). */
data class NumericLimit(val min: Double, val max: Double, val default: Double?)

/** Tetos extras de uma mistura de ambientes (além de [PresetCatalog.limits]). */
data class CombinationLimits(val maxReverbWet: Double, val maxBassBoostDb: Double, val maxSaturation: Double)

/** Par de ambientes de grupos diferentes que mesmo assim não combina, com o motivo. */
data class BlockedAmbiencePair(val a: String, val b: String, val reason: String)

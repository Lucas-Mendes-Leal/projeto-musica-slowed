package com.slowcore.core.presets

import kotlin.math.max
import kotlin.math.min

/**
 * N5.3b: `clampAudioSettings` de `packages/audio-presets/src/autoBpm.ts`: cada ajuste dentro do limite do
 * catálogo e com as casas do pacote. Um teste confere contra `schema/audio-clamp-cases.json`.
 */
object AudioClamp {
    const val CUSTOM = "custom"

    fun clamp(s: AudioSettings): AudioSettings {
        val presetId = if (s.presetId == CUSTOM || PresetCatalog.byId(s.presetId) != null) s.presetId else "normal"
        val room = if (s.reverbRoom in PresetCatalog.reverbRoomTypes) s.reverbRoom else "none"
        // os ambientes misturados só valem junto de uma velocidade ou de um personalizado
        val ambiences = s.ambienceId?.takeIf { (AmbienceMix.isSpeed(presetId) || presetId == CUSTOM) && AmbienceMix.isAmbience(it) }
            ?.let { AmbienceMix.resolve(it, s.secondAmbienceId) }.orEmpty()
        return s.copy(
            presetId = presetId,
            speed = number("speed", s.speed, 2),
            pitchSemitones = number("pitchSemitones", s.pitchSemitones, 1),
            reverbRoom = room,
            reverbWet = if (room == "none") 0.0 else number("reverbWet", s.reverbWet, 2),
            bassBoostDb = number("bassBoostDb", s.bassBoostDb, 1),
            midGainDb = number("midGainDb", s.midGainDb, 1),
            trebleGainDb = number("trebleGainDb", s.trebleGainDb, 1),
            highPassHz = number("highPassHz", s.highPassHz, 0),
            lowPassHz = number("lowPassHz", s.lowPassHz, 0),
            saturation = number("saturation", s.saturation, 2),
            pan8dRateHz = number("pan8dRateHz", s.pan8dRateHz, 2),
            ambienceId = ambiences.getOrNull(0),
            secondAmbienceId = ambiences.getOrNull(1),
            wowFlutter = number("wowFlutter", s.wowFlutter, 2),
            tapeHiss = number("tapeHiss", s.tapeHiss, 2),
            rainLevel = number("rainLevel", s.rainLevel, 2),
            stormLevel = number("stormLevel", s.stormLevel, 2),
        )
    }

    /** Um valor dentro do limite [name] do catálogo; o que não é número vira o padrão dele. */
    private fun number(name: String, value: Double, decimals: Int): Double {
        val limit = PresetCatalog.limit(name)
        val valid = if (value.isFinite()) value else limit.default ?: limit.min
        return AmbienceMix.roundTo(min(limit.max, max(limit.min, valid)), decimals)
    }
}

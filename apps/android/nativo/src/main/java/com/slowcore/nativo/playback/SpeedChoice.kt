package com.slowcore.nativo.playback

import com.slowcore.core.audio.EngineSettings
import com.slowcore.core.audio.EngineSpeed
import com.slowcore.core.presets.PresetCatalog
import java.util.Locale

/**
 * O preset de velocidade escolhido, do catálogo (fonte única em `packages/audio-presets`), como o
 * motor web faz: o "Normal" fica em 1x sem efeitos (som original); os outros usam a velocidade, o tom
 * (semitons × 100 cents) e, desde a N4.3b a N4.5c, os 5 filtros, a saturação e o reverb do preset.
 * Os demais efeitos (8D, fita, chuva...) entram nas próximas etapas.
 */
object SpeedChoice {
    const val NORMAL = "normal"

    data class Option(val id: String, val label: String, val engine: EngineSettings) {
        val speed: Float get() = engine.speed
        val detuneCents: Float get() = engine.detuneCents
        val rate: Double get() = EngineSpeed.rateFor(speed, detuneCents)
        val rateLabel: String get() = rateLabel(rate)
    }

    val options: List<Option> by lazy {
        (listOf(NORMAL) + PresetCatalog.speedPresetIds).distinct().mapNotNull { id -> PresetCatalog.byId(id) }.map { p ->
            val s = p.settings
            if (p.id == NORMAL || !s.enabled) {
                Option(p.id, p.label, EngineSettings()) // Normal: sem efeitos, como o "bypass" do motor web
            } else {
                Option(
                    p.id,
                    p.label,
                    EngineSettings(
                        speed = s.speed.toFloat(),
                        detuneCents = (s.pitchSemitones * 100).toFloat(),
                        effectsOn = true,
                        highPassHz = s.highPassHz.toFloat(),
                        lowPassHz = s.lowPassHz.toFloat(),
                        bassBoostDb = s.bassBoostDb.toFloat(),
                        midGainDb = s.midGainDb.toFloat(),
                        trebleGainDb = s.trebleGainDb.toFloat(),
                        saturation = s.saturation,
                        reverbRoom = s.reverbRoom,
                        reverbWet = s.reverbWet,
                        pan8d = s.pan8dEnabled,
                        pan8dRateHz = s.pan8dRateHz,
                        wowFlutter = s.wowFlutter,
                        tapeHiss = s.tapeHiss,
                        rainLevel = s.rainLevel,
                        stormLevel = s.stormLevel,
                    ),
                )
            }
        }
    }

    /** Id desconhecido (ou de um preset que não é de velocidade) vira Normal. */
    fun byId(id: String?): Option = options.firstOrNull { it.id == id } ?: options.first { it.id == NORMAL }

    /** "0,85x", "1x", "1,28x". */
    fun rateLabel(rate: Double): String {
        val rounded = Math.round(rate * 100) / 100.0
        val text = if (rounded % 1.0 == 0.0) rounded.toInt().toString() else String.format(Locale.ROOT, "%.2f", rounded).trimEnd('0')
        return text.replace('.', ',') + "x"
    }
}

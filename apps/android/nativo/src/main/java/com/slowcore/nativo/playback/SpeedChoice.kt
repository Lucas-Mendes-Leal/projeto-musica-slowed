package com.slowcore.nativo.playback

import com.slowcore.core.audio.EngineSpeed
import com.slowcore.core.presets.PresetCatalog
import java.util.Locale

/**
 * N4.2b: a velocidade escolhida pelo preset de velocidade do catálogo (fonte única em
 * `packages/audio-presets`), como o motor web faz: o "Normal" fica em 1x sem mudar o tom; os outros
 * usam a velocidade e o tom (semitons × 100 cents) do preset. Por enquanto só a velocidade; os
 * efeitos de cada preset entram nas próximas etapas (N4.3 em diante).
 */
object SpeedChoice {
    const val NORMAL = "normal"

    data class Option(val id: String, val label: String, val speed: Float, val detuneCents: Float) {
        val rate: Double get() = EngineSpeed.rateFor(speed, detuneCents)
        val rateLabel: String get() = rateLabel(rate)
    }

    val options: List<Option> by lazy {
        (listOf(NORMAL) + PresetCatalog.speedPresetIds).distinct().mapNotNull { id -> PresetCatalog.byId(id) }.map { p ->
            if (p.id == NORMAL) {
                Option(p.id, p.label, 1f, 0f)
            } else {
                Option(p.id, p.label, p.settings.speed.toFloat(), (p.settings.pitchSemitones * 100).toFloat())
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

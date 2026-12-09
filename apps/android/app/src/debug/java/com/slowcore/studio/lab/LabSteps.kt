package com.slowcore.studio.lab

import com.slowcore.studio.audiofx.NativePresetSettings
import com.slowcore.studio.dsp.StudioPitch

/**
 * Roteiro de tom do laboratório: "normal:5,nightcore:8,-3:6" = 5 s sem efeito, 8 s com o tom
 * do preset Nightcore e 6 s a -3 semitons. Preset ou número de semitons, seguido dos segundos.
 */
data class LabStep(val label: String, val semitones: Float, val seconds: Int)

object LabSteps {
    fun parse(spec: String?, presets: List<NativePresetSettings>): List<LabStep> {
        if (spec.isNullOrBlank()) return emptyList()
        return spec.split(',').map { part ->
            val pieces = part.trim().split(':')
            require(pieces.size == 2) { "passo inválido: '$part' (use nome:segundos)" }
            val name = pieces[0].trim()
            val seconds = pieces[1].trim().toIntOrNull()?.takeIf { it in 1..120 }
                ?: throw IllegalArgumentException("segundos inválidos em '$part'")
            val number = name.toFloatOrNull()
            val semitones = number?.coerceIn(StudioPitch.MIN_SEMITONES, StudioPitch.MAX_SEMITONES)
                ?: presets.firstOrNull { it.id == name }?.let(StudioPitch::semitonesFor)
                ?: throw IllegalArgumentException("preset desconhecido: '$name'")
            LabStep(name, semitones, seconds)
        }
    }

    fun totalSeconds(steps: List<LabStep>): Int = steps.sumOf { it.seconds }

    /** Passo ativo no segundo [second] (o último continua valendo depois do fim). */
    fun stepAt(steps: List<LabStep>, second: Int): LabStep? {
        var end = 0
        for (step in steps) {
            end += step.seconds
            if (second < end) return step
        }
        return steps.lastOrNull()
    }
}

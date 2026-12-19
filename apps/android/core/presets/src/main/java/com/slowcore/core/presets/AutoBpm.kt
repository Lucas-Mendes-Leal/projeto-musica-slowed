package com.slowcore.core.presets

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.max
import kotlin.math.min

/**
 * N4.10b: o modo Automático, igual a `computeAutoSettings` e `adaptAutoRecommendationToSpectral` de
 * `packages/audio-presets/src/autoBpm.ts`: a velocidade sai do ritmo da música, e o eco, os graves e os
 * filtros se ajustam ao ritmo e ao timbre. As faixas de cada preset vêm do catálogo; um teste confere os
 * ajustes e as explicações contra os casos que o pacote exporta (`schema/auto-bpm-cases.json`).
 */
object AutoBpm {
    /** Quanto da energia é subgrave, embolado e sibilância (%), e o brilho (Hz). */
    data class SpectralProfile(val subBassPct: Double, val muddinessPct: Double, val sibilancePct: Double, val brightnessHz: Double)

    data class Recommendation(
        val detectedBpm: Int?,
        /** O ritmo da música já com o efeito. */
        val targetBpm: Int,
        val recommendedSpeed: Double,
        /** O ritmo passou da faixa do preset: a velocidade ficou no limite seguro. */
        val clamped: Boolean,
        val explanation: String,
        val settings: AudioSettings,
    )

    fun isValidBpm(bpm: Int): Boolean = PresetCatalog.limit("bpm").let { bpm >= it.min && bpm <= it.max }

    fun compute(presetId: String, detectedBpm: Int?, spectral: SpectralProfile? = null): Recommendation {
        val preset = PresetCatalog.byId(presetId) ?: throw IllegalArgumentException("Preset fora do catálogo: $presetId")
        val rec = fromRhythm(preset, detectedBpm?.takeIf(::isValidBpm))
        return if (spectral == null) rec else adaptToTimbre(rec, spectral)
    }

    private fun fromRhythm(preset: PresetDefinition, bpm: Int?): Recommendation {
        val base = clamp(preset.settings)
        val auto = preset.autoBpm ?: return Recommendation(
            detectedBpm = bpm,
            targetBpm = if (bpm != null) jsRound(bpm * base.speed) else 0,
            recommendedSpeed = base.speed,
            clamped = false,
            explanation = PresetCatalog.staticPresetExplanations.getValue(preset.id),
            settings = base,
        )
        if (bpm == null) {
            return Recommendation(
                detectedBpm = null,
                targetBpm = jsRound(auto.idealBpm),
                recommendedSpeed = base.speed,
                clamped = false,
                explanation = "Não foi possível detectar o ritmo (BPM) com segurança; aplicamos o padrão equilibrado de " +
                    "${preset.label} (${fixed(base.speed, 2)}x).",
                settings = base,
            )
        }

        val span = auto.referenceFastBpm - auto.referenceSlowBpm
        val rawT = if (span > 0) (bpm - auto.referenceSlowBpm) / span else 0.5
        val t = min(1.0, max(0.0, rawT))
        val speed = AmbienceMix.roundTo(auto.maxSpeed - t * (auto.maxSpeed - auto.minSpeed), 2)
        val targetBpm = jsRound(bpm * speed)

        var reverbWet = base.reverbWet
        var lowPassHz = base.lowPassHz
        var note = ""
        val room = PresetCatalog.reverbRoomLabels[base.reverbRoom]
        if (auto.direction == "slow") {
            if (base.reverbRoom == "none") {
                note = " Timbre limpo e grave sem eco."
            } else if (bpm <= auto.referenceSlowBpm) {
                reverbWet = max(0.1, AmbienceMix.roundTo(base.reverbWet - 0.04, 2))
                note = " Eco $room moderado (${jsRound(reverbWet * 100)}%) para não embolar a batida."
            } else {
                note = " Eco $room (${jsRound(reverbWet * 100)}%) com proteção contra estouro ligada."
            }
        } else if (speed > 1.15) {
            val progress = min(1.0, max(0.0, (speed - 1.15) / (1.35 - 1.15)))
            lowPassHz = min(base.lowPassHz, jsRound(17000 - progress * 2000).toDouble())
            note = " Filtro anti-chiado ajustado em ${fixed(lowPassHz / 1000, 1)} kHz para evitar agudos estridentes."
        }

        val settings = clamp(base.copy(speed = speed, reverbWet = reverbWet, lowPassHz = lowPassHz))
        val pace = when {
            bpm <= auto.referenceSlowBpm -> "Música já lenta"
            bpm >= auto.referenceFastBpm -> "Música agitada"
            else -> "Ritmo médio"
        }
        return Recommendation(
            detectedBpm = bpm,
            targetBpm = targetBpm,
            recommendedSpeed = settings.speed,
            clamped = rawT <= 0 || rawT >= 1,
            explanation = "$pace ($bpm BPM): ${preset.label} calibrado para ${fixed(settings.speed, 2)}x (~$targetBpm BPM).$note",
            settings = settings,
        )
    }

    private fun adaptToTimbre(rec: Recommendation, spectral: SpectralProfile): Recommendation {
        val base = rec.settings
        if (!base.enabled) return rec
        val r = AmbienceMix::roundTo
        var bass = base.bassBoostDb
        var mid = base.midGainDb
        var treble = base.trebleGainDb
        var highPass = base.highPassHz
        var lowPass = base.lowPassHz
        var wet = base.reverbWet
        val hasEcho = base.reverbRoom != "none"
        val notes = StringBuilder()

        if (spectral.subBassPct > 45 && (base.speed <= 0.96 || base.bassBoostDb > 0)) {
            val excess = min(1.0, (spectral.subBassPct - 45) / 30)
            if (base.presetId == "bass-boost") {
                bass = r(max(1.5, bass * (1 - 0.55 * excess)), 1)
            } else {
                val extraTrim = if (spectral.subBassPct >= 58) 1 * excess else 0.0
                if (bass > 0) {
                    bass = r(bass * (1 - 0.85 * excess) - extraTrim, 1)
                } else if (base.speed < 0.95) {
                    bass = r(bass - 1.2 * excess, 1)
                }
            }
            highPass = max(highPass, jsRound(24 + 14 * excess).toDouble())
            if (hasEcho && wet > 0.1) wet = max(0.08, r(wet - 0.04 * excess, 2))
            notes.append(" Subgrave intenso contido para evitar saturação.")
        }

        if (spectral.muddinessPct > 22) {
            val excess = min(1.0, (spectral.muddinessPct - 22) / 14)
            if (hasEcho && wet > 0.08) wet = max(0.08, r(wet - (0.04 + 0.06 * excess), 2))
            mid = r(mid - (0.8 + 0.8 * excess), 1)
            if (bass > 0.5) bass = r(bass - 0.8 * excess, 1)
            notes.append(" Eco e médios-graves suavizados para manter clareza.")
        } else if (base.speed <= 0.86 && spectral.muddinessPct > 13 && hasEcho) {
            mid = r(mid - 0.5, 1)
            wet = min(wet, 0.3)
        }

        if (base.speed >= 1.12 && (spectral.brightnessHz > 2400 || spectral.sibilancePct >= 0.65)) {
            val bright = max(0.0, (spectral.brightnessHz - 2400) / 1600)
            val sibilance = max(0.0, (spectral.sibilancePct - 0.6) / 2.4)
            val factor = min(1.0, max(0.25, max(bright, sibilance)))
            lowPass = min(lowPass, max(11500.0, jsRound(15500 - 2500 * factor).toDouble()))
            if (treble > 0) treble = r(max(-1.0, treble - 2 * factor), 1)
            notes.append(" Filtro suave ativo para conter sibilância.")
        }

        return rec.copy(
            explanation = rec.explanation + notes,
            settings = clamp(
                base.copy(bassBoostDb = bass, midGainDb = mid, trebleGainDb = treble, highPassHz = highPass, lowPassHz = lowPass, reverbWet = wet),
            ),
        )
    }

    /** `clampAudioSettings` para os campos que o Automático muda (os outros já vêm certos do catálogo). */
    private fun clamp(s: AudioSettings): AudioSettings {
        fun c(name: String, value: Double, decimals: Int): Double {
            val l = PresetCatalog.limit(name)
            return AmbienceMix.roundTo(min(l.max, max(l.min, value)), decimals)
        }
        return s.copy(
            speed = c("speed", s.speed, 2),
            reverbWet = if (s.reverbRoom == "none") 0.0 else c("reverbWet", s.reverbWet, 2),
            bassBoostDb = c("bassBoostDb", s.bassBoostDb, 1),
            midGainDb = c("midGainDb", s.midGainDb, 1),
            trebleGainDb = c("trebleGainDb", s.trebleGainDb, 1),
            highPassHz = c("highPassHz", s.highPassHz, 0),
            lowPassHz = c("lowPassHz", s.lowPassHz, 0),
        )
    }

    private fun jsRound(x: Double): Int = Math.round(x).toInt()

    /** `toFixed` do JavaScript: arredonda o valor exato do número. */
    private fun fixed(x: Double, decimals: Int): String = BigDecimal(x).setScale(decimals, RoundingMode.HALF_UP).toPlainString()
}

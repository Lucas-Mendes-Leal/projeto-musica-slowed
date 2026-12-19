package com.slowcore.nativo.playback

import com.slowcore.core.audio.EngineSettings
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.AutoBpm
import com.slowcore.core.presets.PresetCatalog

/**
 * N4.6d: o efeito do tocador, o preset de velocidade com até 2 ambientes, como na fileira
 * "Misturar com ambiente" do app antigo: os ambientes só se misturam com um preset de velocidade
 * (o Normal toca o som original e tira os ambientes), trocar de velocidade mantém os ambientes e
 * as regras de cada toque (grupos, pares que não combinam, máximo de 2) são as do catálogo.
 *
 * N4.10b: com [auto], o preset se ajusta ao ritmo e ao timbre de cada música ([engineFor]); os ambientes
 * entram por cima, como no app antigo. No Normal o Automático não muda nada.
 */
data class EffectChoice(
    val speedId: String = SpeedChoice.NORMAL,
    val ambiences: List<String> = emptyList(),
    val auto: Boolean = false,
) {
    val speed: SpeedChoice.Option get() = SpeedChoice.byId(speedId)

    val canMix: Boolean get() = speedId != SpeedChoice.NORMAL

    val autoActive: Boolean get() = auto && canMix

    /** O que o Automático escolhe para uma música; null com ele desligado ou no Normal. */
    fun recommendation(bpm: Int?, timbre: AutoBpm.SpectralProfile?): AutoBpm.Recommendation? =
        if (autoActive) AutoBpm.compute(speedId, bpm, timbre) else null

    /** Os ajustes do motor para uma música com este ritmo e timbre. */
    fun engineFor(bpm: Int?, timbre: AutoBpm.SpectralProfile?): EngineSettings {
        val settings = recommendation(bpm, timbre)?.settings ?: return engine
        return SpeedChoice.engineFor(
            if (ambiences.isEmpty()) settings else AmbienceMix.mixInto(settings, ambiences[0], ambiences.getOrNull(1)),
        )
    }

    /** O que vai para o motor sem o Automático: o preset sozinho ou a mistura do catálogo. */
    val engine: EngineSettings
        get() = if (!canMix || ambiences.isEmpty()) {
            speed.engine
        } else {
            SpeedChoice.engineFor(AmbienceMix.combine(speedId, ambiences[0], ambiences.getOrNull(1)))
        }

    /** Trocar a velocidade mantém os ambientes; o Normal tira. */
    fun withSpeed(id: String): EffectChoice {
        val next = SpeedChoice.byId(id).id
        return if (next == SpeedChoice.NORMAL) EffectChoice(next, auto = auto) else copy(speedId = next)
    }

    /** Tocar no chip de um ambiente; `null` = não muda (Normal, chip apagado ou id estranho). */
    fun toggle(ambienceId: String): EffectChoice? {
        if (!canMix || !AmbienceMix.isAmbience(ambienceId)) return null
        val next = AmbienceMix.toggle(ambiences, ambienceId)
        return if (next.ok) copy(ambiences = next.ids) else null
    }

    /** Estado do chip, com o motivo de estar apagado. */
    fun chip(ambienceId: String): AmbienceMix.ChipStatus =
        if (!canMix) {
            AmbienceMix.ChipStatus(active = false, disabled = true, reason = NEEDS_SPEED_REASON)
        } else {
            AmbienceMix.chipStatus(ambiences, ambienceId)
        }

    /** O nome do efeito, com os ambientes misturados. */
    val title: String
        get() = when {
            ambiences.isEmpty() -> PresetCatalog.byId(speedId)?.shortLabel ?: speed.label
            else -> AmbienceMix.label(speedId, ambiences[0], ambiences.getOrNull(1))
        }

    val label: String get() = label(null)

    /** "Velocidade 0,85x", "0,85x + Chuva" ou, no Automático com a velocidade [rate] da música, "Auto 0,82x + Chuva". */
    fun label(rate: Double?): String =
        if (ambiences.isEmpty() && !autoActive) {
            "Velocidade " + speed.rateLabel
        } else {
            val first = if (autoActive) "Auto " + SpeedChoice.rateLabel(rate ?: speed.rate) else speed.rateLabel
            (listOf(first) + ambiences.map { PresetCatalog.byId(it)?.shortLabel ?: it }).joinToString(" + ")
        }

    companion object {
        const val NEEDS_SPEED_REASON = "Escolha uma velocidade (Slowed, Nightcore...) para misturar um ambiente."

        /** Ambientes na ordem da tela: grupo por grupo, como no catálogo. */
        val ambienceIds: List<String> by lazy { PresetCatalog.ambienceGroupOrder.flatMap { PresetCatalog.ambienceGroups[it].orEmpty() } }

        /** Monta a partir do que foi guardado ou recebido; o que não vale é descartado. */
        fun of(speedId: String?, ambiences: List<String>?, auto: Boolean = false): EffectChoice {
            val speed = SpeedChoice.byId(speedId).id
            if (speed == SpeedChoice.NORMAL) return EffectChoice(speed, auto = auto)
            val valid = ambiences.orEmpty().filter { AmbienceMix.isAmbience(it) }.distinct()
            val kept = if (valid.isEmpty()) emptyList() else AmbienceMix.resolve(valid[0], valid.getOrNull(1))
            return EffectChoice(speed, kept, auto)
        }
    }
}

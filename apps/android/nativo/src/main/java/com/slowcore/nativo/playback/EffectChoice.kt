package com.slowcore.nativo.playback

import com.slowcore.core.audio.EngineSettings
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.AutoBpm
import com.slowcore.core.presets.PresetCatalog

/**
 * N4.6d: o efeito do tocador, o preset de velocidade com até 2 ambientes. Trocar de velocidade mantém os
 * ambientes, o Normal tira tudo, e as regras de cada toque (grupos, pares que não combinam, máximo de 2)
 * são as do catálogo.
 *
 * N5.3a: os ambientes também valem sem velocidade, sozinhos ou em par: aí [speedId] é o Normal. É a regra que a
 * Bolha e as playlists do app antigo já tinham.
 *
 * N4.10b: com [auto], o preset se ajusta ao ritmo e ao timbre de cada música ([engineFor]); os ambientes
 * entram por cima, como no app antigo. Um ambiente sozinho segue só o timbre (o Lo-Fi, também o ritmo); o som
 * original não muda.
 */
data class EffectChoice(
    val speedId: String = SpeedChoice.NORMAL,
    val ambiences: List<String> = emptyList(),
    val auto: Boolean = false,
) {
    val speed: SpeedChoice.Option get() = SpeedChoice.byId(speedId)

    val hasSpeed: Boolean get() = speedId != SpeedChoice.NORMAL

    /** Sem velocidade e sem ambiente: a música como ela é. */
    val isOriginal: Boolean get() = !hasSpeed && ambiences.isEmpty()

    /** O preset que o Automático ajusta; dois ambientes sem velocidade são uma mistura fixa do catálogo. */
    private val autoPreset: String?
        get() = when {
            !auto -> null
            hasSpeed -> speedId
            else -> ambiences.singleOrNull()
        }

    val autoActive: Boolean get() = autoPreset != null

    /** A velocidade sai do ritmo da música: só aqui corrigir o BPM muda o som. */
    val followsRhythm: Boolean get() = autoPreset?.let { PresetCatalog.byId(it)?.autoBpm } != null

    /** O que o Automático escolhe para uma música; null com ele desligado ou sem preset para ajustar. */
    fun recommendation(bpm: Int?, timbre: AutoBpm.SpectralProfile?): AutoBpm.Recommendation? =
        autoPreset?.let { AutoBpm.compute(it, bpm, timbre) }

    /** Os ajustes do motor para uma música com este ritmo e timbre. */
    fun engineFor(bpm: Int?, timbre: AutoBpm.SpectralProfile?): EngineSettings {
        val settings = recommendation(bpm, timbre)?.settings ?: return engine
        return SpeedChoice.engineFor(
            if (!hasSpeed || ambiences.isEmpty()) settings else AmbienceMix.mixInto(settings, ambiences[0], ambiences.getOrNull(1)),
        )
    }

    /** O que vai para o motor sem o Automático: o preset sozinho ou a mistura do catálogo. */
    val engine: EngineSettings
        get() = when {
            ambiences.isEmpty() -> speed.engine
            hasSpeed -> SpeedChoice.engineFor(AmbienceMix.combine(speedId, ambiences[0], ambiences.getOrNull(1)))
            else -> SpeedChoice.engineFor(AmbienceMix.combineAlone(ambiences[0], ambiences.getOrNull(1)))
        }

    /** Os presets do efeito, na ordem do nome: a velocidade (se houver) e os ambientes. */
    val presetIds: List<String> get() = if (hasSpeed || ambiences.isEmpty()) listOf(speedId) + ambiences else ambiences

    /** Trocar a velocidade mantém os ambientes; o Normal volta ao som original. */
    fun withSpeed(id: String): EffectChoice {
        val next = SpeedChoice.byId(id).id
        return if (next == SpeedChoice.NORMAL) EffectChoice(next, auto = auto) else copy(speedId = next)
    }

    fun withoutAmbiences(): EffectChoice = copy(ambiences = emptyList())

    /** O cartão de um ambiente: só ele, sem velocidade, como no app antigo. */
    fun only(ambienceId: String): EffectChoice = EffectChoice(ambiences = listOf(ambienceId), auto = auto)

    /** Tocar no chip de um ambiente; `null` = não muda (chip apagado ou id estranho). */
    fun toggle(ambienceId: String): EffectChoice? {
        if (!AmbienceMix.isAmbience(ambienceId)) return null
        val next = AmbienceMix.toggle(ambiences, ambienceId)
        return if (next.ok) copy(ambiences = next.ids) else null
    }

    /** Estado do chip, com o motivo de estar apagado. */
    fun chip(ambienceId: String): AmbienceMix.ChipStatus = AmbienceMix.chipStatus(ambiences, ambienceId)

    /** O nome do efeito, com os ambientes misturados. */
    val title: String
        get() = when {
            ambiences.isEmpty() -> PresetCatalog.byId(speedId)?.shortLabel ?: speed.label
            hasSpeed -> AmbienceMix.label(speedId, ambiences[0], ambiences.getOrNull(1))
            else -> AmbienceMix.labelAlone(ambiences[0], ambiences.getOrNull(1))
        }

    val label: String get() = label(null)

    /** "Velocidade 0,85x", "0,85x + Chuva", "Chuva" ou, no Automático com a velocidade [rate] da música, "Auto 0,82x + Chuva". */
    fun label(rate: Double?): String = when {
        !hasSpeed && ambiences.isNotEmpty() -> title
        ambiences.isEmpty() && !followsRhythm -> "Velocidade " + speed.rateLabel
        else -> {
            val first = if (followsRhythm) "Auto " + SpeedChoice.rateLabel(rate ?: speed.rate) else speed.rateLabel
            (listOf(first) + ambiences.map { PresetCatalog.byId(it)?.shortLabel ?: it }).joinToString(" + ")
        }
    }

    companion object {
        /** Ambientes na ordem da tela: grupo por grupo, como no catálogo. */
        val ambienceIds: List<String> by lazy { PresetCatalog.ambienceGroupOrder.flatMap { PresetCatalog.ambienceGroups[it].orEmpty() } }

        /**
         * Monta a partir do que foi guardado ou recebido; o que não vale é descartado. [speedId] pode ser um
         * ambiente (o app antigo guarda assim um ambiente sozinho).
         */
        fun of(speedId: String?, ambiences: List<String>?, auto: Boolean = false): EffectChoice {
            if (speedId != null && AmbienceMix.isAmbience(speedId)) return EffectChoice(ambiences = listOf(speedId), auto = auto)
            val speed = SpeedChoice.byId(speedId).id
            val valid = ambiences.orEmpty().filter { AmbienceMix.isAmbience(it) }.distinct()
            val kept = if (valid.isEmpty()) emptyList() else AmbienceMix.resolve(valid[0], valid.getOrNull(1))
            return EffectChoice(speed, kept, auto)
        }
    }
}

package com.slowcore.nativo.playback

import com.slowcore.core.audio.EngineSettings
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.AudioClamp
import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.AutoBpm
import com.slowcore.core.presets.CustomPreset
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
 *
 * N5.3b: com [custom] (o "Personalizado" do ajuste fino), os ajustes valem como estão, para todas as músicas. A
 * velocidade e os ambientes de onde ele saiu ficam guardados: religar o Automático volta a eles.
 *
 * N5.3c: com [saved] (um preset salvo), valem os ajustes dele, com os [ambiences] misturados por cima.
 */
data class EffectChoice(
    val speedId: String = SpeedChoice.NORMAL,
    val ambiences: List<String> = emptyList(),
    val auto: Boolean = false,
    val custom: AudioSettings? = null,
    val saved: CustomPreset? = null,
) {
    val speed: SpeedChoice.Option get() = SpeedChoice.byId(speedId)

    /** O ajuste fino que ainda não foi salvo. */
    val isCustom: Boolean get() = custom != null

    /** Só presets do catálogo, sem ajuste fino e sem um salvo. */
    val fromCatalog: Boolean get() = !isCustom && saved == null

    /** N5.3c: dá para misturar ambientes: o ajuste fino não, e dos salvos só os de Slowed e Acelerados. */
    val canMix: Boolean get() = !isCustom && saved?.canMix != false

    val hasSpeed: Boolean get() = speedId != SpeedChoice.NORMAL

    /** Sem velocidade e sem ambiente: a música como ela é. */
    val isOriginal: Boolean get() = fromCatalog && !hasSpeed && ambiences.isEmpty()

    /** O preset que o Automático ajusta; dois ambientes sem velocidade são uma mistura fixa do catálogo. */
    private val autoPreset: String?
        get() = when {
            !auto || !fromCatalog -> null
            hasSpeed -> speedId
            else -> ambiences.singleOrNull()
        }

    val autoActive: Boolean get() = autoPreset != null

    /** A velocidade sai do ritmo da música: só aqui corrigir o BPM muda o som. */
    val followsRhythm: Boolean get() = autoPreset?.let { PresetCatalog.byId(it)?.autoBpm } != null

    /** O que o Automático escolhe para uma música; null com ele desligado ou sem preset para ajustar. */
    fun recommendation(bpm: Int?, timbre: AutoBpm.SpectralProfile?): AutoBpm.Recommendation? =
        autoPreset?.let { AutoBpm.compute(it, bpm, timbre) }

    /** Os ajustes de uma música com este ritmo e timbre: é o que os controles do ajuste fino mostram. */
    fun settingsFor(bpm: Int?, timbre: AutoBpm.SpectralProfile?): AudioSettings {
        val auto = recommendation(bpm, timbre)?.settings ?: return settings
        return if (!hasSpeed || ambiences.isEmpty()) auto else AmbienceMix.mixInto(auto, ambiences[0], ambiences.getOrNull(1))
    }

    fun engineFor(bpm: Int?, timbre: AutoBpm.SpectralProfile?): EngineSettings = SpeedChoice.engineFor(settingsFor(bpm, timbre))

    /** Sem o Automático: o ajuste fino, o salvo, o preset sozinho ou a mistura do catálogo. */
    private val settings: AudioSettings
        get() = custom ?: saved?.settingsWith(ambiences) ?: when {
            hasSpeed -> AmbienceMix.combine(speedId, ambiences.getOrNull(0), ambiences.getOrNull(1))
            ambiences.isNotEmpty() -> AmbienceMix.combineAlone(ambiences[0], ambiences.getOrNull(1))
            else -> NORMAL_SETTINGS
        }

    val engine: EngineSettings get() = SpeedChoice.engineFor(settings)

    /** Os presets do efeito, na ordem do nome: a velocidade (se houver) e os ambientes. */
    val presetIds: List<String> get() = when {
        isCustom -> listOf(AudioClamp.CUSTOM)
        saved != null -> listOf(AudioClamp.CUSTOM) + ambiences
        hasSpeed || ambiences.isEmpty() -> listOf(speedId) + ambiences
        else -> ambiences
    }

    /** N5.5a: como o efeito fica guardado no histórico, igual ao app antigo. */
    val historyId: String get() = when {
        isCustom -> "custom:manual"
        saved != null -> (listOf("custom:" + saved.id) + ambiences).joinToString("+")
        else -> presetIds.joinToString("+")
    }

    /** Trocar a velocidade mantém os ambientes; o Normal volta ao som original. */
    fun withSpeed(id: String): EffectChoice {
        val next = SpeedChoice.byId(id).id
        return if (next == SpeedChoice.NORMAL) EffectChoice(next, auto = auto) else copy(speedId = next, custom = null, saved = null)
    }

    /** "Nenhum": o preset, ou o salvo, sem a mistura. */
    fun withoutAmbiences(): EffectChoice = copy(ambiences = emptyList(), custom = null)

    /** Ligar o Automático deixa o ajuste fino, ou o salvo, e volta ao preset de onde ele saiu. */
    fun withAuto(on: Boolean): EffectChoice = if (on) copy(auto = true, custom = null, saved = null) else copy(auto = false)

    /** N5.3b: mexer em um controle, como no app antigo: vira "Personalizado" e o Automático desliga. */
    fun withCustom(settings: AudioSettings): EffectChoice = copy(
        auto = false,
        custom = AudioClamp.clamp(CustomPreset.pure(settings)),
        saved = null,
    )

    /**
     * N5.3c: aplicar um preset salvo, puro e com o Automático desligado, como no app antigo. Com [keepAmbiences] (o
     * efeito da playlist), os ambientes ficam se ele puder misturar.
     */
    fun withSaved(preset: CustomPreset, keepAmbiences: Boolean = false): EffectChoice =
        copy(auto = false, custom = null, saved = preset, ambiences = if (keepAmbiences && preset.canMix) ambiences else emptyList())

    /** O salvo foi excluído: o som continua igual, como ajuste fino. */
    fun detached(): EffectChoice = if (saved == null) this else withCustom(settings)

    /** O cartão de um ambiente: só ele, sem velocidade, como no app antigo. */
    fun only(ambienceId: String): EffectChoice = EffectChoice(ambiences = listOf(ambienceId), auto = auto)

    /** Tocar no chip de um ambiente; `null` = não muda (chip apagado, id estranho ou um efeito que não mistura). */
    fun toggle(ambienceId: String): EffectChoice? {
        if (!canMix || !AmbienceMix.isAmbience(ambienceId)) return null
        val next = AmbienceMix.toggle(ambiences, ambienceId)
        return if (next.ok) copy(ambiences = next.ids) else null
    }

    /** Estado do chip, com o motivo de estar apagado. */
    fun chip(ambienceId: String): AmbienceMix.ChipStatus = AmbienceMix.chipStatus(ambiences, ambienceId)

    /** O nome do efeito, com os ambientes misturados. */
    val title: String
        get() = when {
            isCustom -> CUSTOM_TITLE
            saved != null -> (listOf(saved.name) + ambiences.map { PresetCatalog.byId(it)?.shortLabel ?: it }).joinToString(" + ")
            ambiences.isEmpty() -> PresetCatalog.byId(speedId)?.shortLabel ?: speed.label
            hasSpeed -> AmbienceMix.label(speedId, ambiences[0], ambiences.getOrNull(1))
            else -> AmbienceMix.labelAlone(ambiences[0], ambiences.getOrNull(1))
        }

    val label: String get() = label(null)

    /** "Velocidade 0,85x", "0,85x + Chuva", "Chuva" ou, no Automático com a velocidade [rate] da música, "Auto 0,82x + Chuva". */
    fun label(rate: Double?): String = when {
        !fromCatalog -> "$title ${SpeedChoice.rateLabel(engine.rate)}"
        !hasSpeed && ambiences.isNotEmpty() -> title
        ambiences.isEmpty() && !followsRhythm -> "Velocidade " + speed.rateLabel
        else -> {
            val first = if (followsRhythm) "Auto " + SpeedChoice.rateLabel(rate ?: speed.rate) else speed.rateLabel
            (listOf(first) + ambiences.map { PresetCatalog.byId(it)?.shortLabel ?: it }).joinToString(" + ")
        }
    }

    companion object {
        const val CUSTOM_TITLE = "Personalizado"

        private val NORMAL_SETTINGS: AudioSettings by lazy { PresetCatalog.byId(SpeedChoice.NORMAL)!!.settings }

        /** Ambientes na ordem da tela: grupo por grupo, como no catálogo. */
        val ambienceIds: List<String> by lazy { PresetCatalog.ambienceGroupOrder.flatMap { PresetCatalog.ambienceGroups[it].orEmpty() } }

        /**
         * Monta a partir do que foi guardado ou recebido; o que não vale é descartado. [speedId] pode ser um
         * ambiente (o app antigo guarda assim um ambiente sozinho).
         */
        fun of(
            speedId: String?,
            ambiences: List<String>?,
            auto: Boolean = false,
            custom: AudioSettings? = null,
            saved: CustomPreset? = null,
        ): EffectChoice {
            if (custom != null) return of(speedId, ambiences).withCustom(custom)
            if (saved != null) return of(speedId, ambiences).withSaved(saved, keepAmbiences = true)
            if (speedId != null && AmbienceMix.isAmbience(speedId)) return EffectChoice(ambiences = listOf(speedId), auto = auto)
            val speed = SpeedChoice.byId(speedId).id
            val valid = ambiences.orEmpty().filter { AmbienceMix.isAmbience(it) }.distinct()
            val kept = if (valid.isEmpty()) emptyList() else AmbienceMix.resolve(valid[0], valid.getOrNull(1))
            return EffectChoice(speed, kept, auto)
        }
    }
}

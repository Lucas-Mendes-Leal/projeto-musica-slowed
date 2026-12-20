package com.slowcore.core.presets

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * N4.6d: a mistura de um preset de velocidade com 1 ou 2 ambientes (Fases 6 e 7), igual a
 * `combinePresets`, `toggleAmbienceSelection` e `getAmbienceChipStatus` de `packages/audio-presets`.
 * Grupos, pares bloqueados, nomes e tetos vêm do catálogo gerado; um teste confere as 91 misturas
 * de 1 ambiente e as 306 de 2 contra os JSON do pacote, campo por campo.
 */
object AmbienceMix {
    /** Resultado de juntar dois ambientes: [reason] é o motivo mostrado quando não combina. */
    data class Combination(val ok: Boolean, val reason: String? = null)

    /** Resultado de tocar num chip: [ids] = ambientes escolhidos depois do toque, na ordem fixa. */
    data class Toggle(val ok: Boolean, val ids: List<String>, val reason: String? = null)

    /** Estado de um chip: [reason] explica por que está apagado. */
    data class ChipStatus(val active: Boolean, val disabled: Boolean, val reason: String? = null)

    const val MAX_AMBIENCES_REASON = "Máximo de 2 ambientes: desmarque um para trocar."

    private val groupById: Map<String, String> by lazy {
        PresetCatalog.ambienceGroups.flatMap { (group, ids) -> ids.map { it to group } }.toMap()
    }

    fun isAmbience(id: String): Boolean = id in groupById

    fun isSpeed(id: String): Boolean = id in PresetCatalog.speedPresetIds

    fun groupOf(id: String): String = groupById[id] ?: throw IllegalArgumentException("Ambiente sem grupo: $id")

    private fun preset(id: String): PresetDefinition =
        PresetCatalog.byId(id) ?: throw IllegalArgumentException("Preset fora do catálogo: $id")

    private fun shortLabel(id: String): String = preset(id).shortLabel

    /** Pode juntar estes dois ambientes? Se não, devolve o motivo para mostrar na tela. */
    fun canCombine(a: String, b: String): Combination {
        if (a == b) return Combination(false, "É o mesmo ambiente.")
        val groupA = groupOf(a)
        if (groupA == groupOf(b)) {
            val name = PresetCatalog.ambienceGroupLabels[groupA] ?: groupA
            return Combination(false, "${shortLabel(a)} e ${shortLabel(b)} são do mesmo grupo ($name): escolha um só.")
        }
        val blocked = PresetCatalog.blockedAmbiencePairs.firstOrNull { (it.a == a && it.b == b) || (it.a == b && it.b == a) }
        if (blocked != null) return Combination(false, "Não combina: ${blocked.reason}.")
        return Combination(true)
    }

    /** Os dois na ordem fixa dos grupos (a ordem dos toques não muda o resultado). */
    fun order(a: String, b: String): List<String> {
        val rank = { id: String -> PresetCatalog.ambienceGroupOrder.indexOf(groupOf(id)) }
        return if (rank(a) <= rank(b)) listOf(a, b) else listOf(b, a)
    }

    /**
     * Tocar num chip com até 2 já escolhidos: ativo desmarca; mesmo grupo troca (Chuva → Tempestade);
     * outro grupo soma se houver vaga e o par combinar; senão recusa com o motivo.
     */
    fun toggle(selected: List<String>, tap: String): Toggle {
        if (tap in selected) return Toggle(true, selected.filter { it != tap })
        val group = groupOf(tap)
        val sameGroup = selected.firstOrNull { groupOf(it) == group }
        val others = selected.filter { it != sameGroup }
        if (sameGroup == null && others.size >= 2) return Toggle(false, selected, MAX_AMBIENCES_REASON)
        for (other in others) {
            val check = canCombine(other, tap)
            if (!check.ok) return Toggle(false, selected, check.reason)
        }
        val ids = others + tap
        return Toggle(true, if (ids.size == 2) order(ids[0], ids[1]) else ids)
    }

    /** Estado do chip [ambienceId] com [selected] escolhidos. */
    fun chipStatus(selected: List<String>, ambienceId: String): ChipStatus {
        if (ambienceId in selected) return ChipStatus(active = true, disabled = false)
        val next = toggle(selected, ambienceId)
        return if (next.ok) ChipStatus(active = false, disabled = false) else ChipStatus(active = false, disabled = true, reason = next.reason)
    }

    /** 1 ambiente, ou os 2 na ordem fixa; segundo inválido ou que não combina é ignorado. */
    fun resolve(ambienceId: String, secondAmbienceId: String?): List<String> {
        if (secondAmbienceId == null || !isAmbience(secondAmbienceId) || !canCombine(ambienceId, secondAmbienceId).ok) {
            return listOf(ambienceId)
        }
        return order(ambienceId, secondAmbienceId)
    }

    /**
     * Preset de velocidade com 0, 1 ou 2 ambientes. Sem ambiente: o preset como é; com Normal: o
     * primeiro ambiente sozinho (como no pacote; o tocador só mistura com um preset de velocidade).
     */
    fun combine(speedId: String, ambienceId: String? = null, secondAmbienceId: String? = null): AudioSettings {
        if (ambienceId == null) return preset(speedId).settings
        if (speedId == "normal") return preset(ambienceId).settings
        return mixInto(preset(speedId).settings, ambienceId, secondAmbienceId)
    }

    /**
     * `mixAmbienceIntoSettings`: a mesma mistura sobre ajustes já prontos de um preset de velocidade (o
     * modo Automático, [AutoBpm]). Se a base não for de um preset de velocidade, volta sem mudança.
     */
    fun mixInto(base: AudioSettings, ambienceId: String, secondAmbienceId: String? = null): AudioSettings =
        if (isSpeed(base.presetId)) mixOnBase(base, resolve(ambienceId, secondAmbienceId)) else base

    /** `mixAmbienceIntoCustomSettings` (N5.3c): a mesma mistura sobre um personalizado salvo; continua "custom". */
    fun mixIntoCustom(base: AudioSettings, ambienceId: String, secondAmbienceId: String? = null): AudioSettings =
        mixOnBase(CustomPreset.pure(base), resolve(ambienceId, secondAmbienceId))

    /** `combineAmbiencesForBubble`: 1 ou 2 ambientes sem velocidade; um só é o ambiente como ele é. */
    fun combineAlone(ambienceId: String, secondAmbienceId: String? = null): AudioSettings {
        val ids = resolve(ambienceId, secondAmbienceId)
        return if (ids.size == 1) preset(ambienceId).settings else mixOnBase(preset("normal").settings, ids)
    }

    /** "Chuva", "Bass Boosted + Chuva". */
    fun labelAlone(ambienceId: String, secondAmbienceId: String? = null): String =
        resolve(ambienceId, secondAmbienceId).joinToString(" + ") { shortLabel(it) }

    /** "Slowed + Reverb + Chuva", "Nightcore + Lo-Fi Vinil + Chuva". */
    fun label(speedId: String, ambienceId: String? = null, secondAmbienceId: String? = null): String {
        if (ambienceId == null) return shortLabel(speedId)
        if (speedId == "normal") return shortLabel(ambienceId)
        return (listOf(speedId) + resolve(ambienceId, secondAmbienceId)).joinToString(" + ") { shortLabel(it) }
    }

    private fun mixOnBase(speed: AudioSettings, ids: List<String>): AudioSettings {
        val ambiences = ids.map { preset(it).settings }
        val lead = ambiences.first()
        val limits = PresetCatalog.combinationLimits

        // Um só eco: o mais forte (empate fica com o ambiente que vem depois)
        fun wetOf(s: AudioSettings) = if (s.reverbRoom == "none") 0.0 else s.reverbWet
        var reverbSource = speed
        for (ambience in ambiences) {
            if (wetOf(ambience) >= wetOf(reverbSource)) reverbSource = ambience
        }
        val reverbRoom = reverbSource.reverbRoom
        val reverbWet = if (reverbRoom == "none") 0.0 else min(limits.maxReverbWet, max(wetOf(speed), ambiences.maxOf { wetOf(it) }))

        val bassCuts = ambiences.map { it.bassBoostDb }.filter { it < 0 }
        val bassBoostDb = if (bassCuts.isNotEmpty()) {
            bassCuts.min()
        } else {
            min(limits.maxBassBoostDb, max(speed.bassBoostDb, ambiences.maxOf { it.bassBoostDb }))
        }

        // 8D: de um ambiente que liga; senão o da base ou o do primeiro
        val panSource = ambiences.firstOrNull { it.pan8dEnabled } ?: if (speed.pan8dEnabled) speed else lead
        val textures = listOf(speed) + ambiences

        return AudioSettings(
            presetId = speed.presetId,
            enabled = true,
            speed = speed.speed,
            preservePitch = speed.preservePitch,
            pitchSemitones = speed.pitchSemitones,
            reverbRoom = reverbRoom,
            reverbWet = roundTo(reverbWet, 2),
            bassBoostDb = roundTo(bassBoostDb, 1),
            midGainDb = lead.midGainDb,
            trebleGainDb = lead.trebleGainDb,
            highPassHz = max(speed.highPassHz, ambiences.maxOf { it.highPassHz }),
            lowPassHz = min(speed.lowPassHz, ambiences.minOf { it.lowPassHz }),
            saturation = min(limits.maxSaturation, max(speed.saturation, ambiences.maxOf { it.saturation })),
            pan8dEnabled = panSource.pan8dEnabled,
            pan8dRateHz = panSource.pan8dRateHz,
            ambienceId = ids[0],
            secondAmbienceId = ids.getOrNull(1),
            // fita e chuva vêm dos ambientes (o maior de cada)
            wowFlutter = max(0.0, textures.maxOf { it.wowFlutter }),
            tapeHiss = max(0.0, textures.maxOf { it.tapeHiss }),
            rainLevel = max(0.0, textures.maxOf { it.rainLevel }),
            stormLevel = max(0.0, textures.maxOf { it.stormLevel }),
        )
    }

    /** Como `Math.round` do JavaScript (meio arredonda para cima). */
    internal fun roundTo(value: Double, decimals: Int): Double {
        var factor = 1.0
        repeat(decimals) { factor *= 10 }
        return floor(value * factor + 0.5) / factor + 0.0 // sem "menos zero"
    }
}

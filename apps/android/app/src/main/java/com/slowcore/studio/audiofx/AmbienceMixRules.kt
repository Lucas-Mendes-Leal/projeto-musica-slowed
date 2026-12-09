package com.slowcore.studio.audiofx

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Resultado de juntar dois ambientes: [reason] é o motivo mostrado quando não combina. */
data class AmbienceCombination(val ok: Boolean, val reason: String? = null)

/**
 * Fase 8 (Bolha com até 2 ambientes): espelho em Kotlin das regras da Fase 7 que moram em
 * packages/audio-presets (fonte única). Grupos, pares bloqueados e a mistura de 2 ambientes
 * sobre **Normal** (sem velocidade) são conferidos por teste JUnit contra
 * packages/audio-presets/schema/bubble-ambience-mixes.json, gerado pelo pacote.
 * Funções puras, sem classes do Android.
 */
object AmbienceMixRules {
    /** Ordem fixa dos grupos: é a ordem da mistura, e o primeiro define médios e agudos. */
    val GROUP_ORDER: List<String> = listOf("timbre", "place", "bass", "tape", "rain")

    val GROUP_LABELS: Map<String, String> = mapOf(
        "timbre" to "Timbre",
        "place" to "Lugar",
        "bass" to "Grave",
        "tape" to "Fita",
        "rain" to "Chuva",
    )

    val GROUPS: Map<String, String> = mapOf(
        "lofi" to "timbre",
        "muffled" to "timbre",
        "underwater" to "timbre",
        "vintage-radio" to "timbre",
        "empty-mall" to "place",
        "concert-hall" to "place",
        "8d-audio" to "place",
        "bass-boost" to "bass",
        "phonk-drive" to "bass",
        "cassette" to "tape",
        "rain" to "rain",
        "storm" to "rain",
    )

    /** Pares que não combinam mesmo sendo de grupos diferentes, com o motivo. */
    val BLOCKED_PAIRS: List<Triple<String, String, String>> = listOf(
        Triple("vintage-radio", "bass-boost", "o Rádio Antigo corta os graves que o Bass Boosted aumenta"),
        Triple("vintage-radio", "phonk-drive", "o Rádio Antigo corta os graves e os dois juntos distorcem demais"),
        Triple("underwater", "rain", "debaixo d’água a chuva ficaria nítida por cima da música abafada"),
        Triple("underwater", "storm", "debaixo d’água a tempestade ficaria nítida por cima da música abafada"),
    )

    // Mesmos tetos de COMBINATION_LIMITS no pacote
    const val MAX_REVERB_WET = 0.6f
    const val MAX_BASS_BOOST_DB = 7f
    const val MAX_SATURATION = 0.45f

    fun isAmbience(id: String): Boolean = id in GROUPS

    fun groupOf(id: String): String =
        GROUPS[id] ?: throw IllegalArgumentException("Não é um ambiente: $id")

    /**
     * Pode juntar estes dois ambientes? [shortLabel] devolve o nome curto de cada um (do
     * catálogo), usado no motivo de "mesmo grupo".
     */
    fun canCombine(a: String, b: String, shortLabel: (String) -> String): AmbienceCombination {
        if (!isAmbience(a) || !isAmbience(b)) return AmbienceCombination(false, "Não é um ambiente.")
        if (a == b) return AmbienceCombination(false, "É o mesmo ambiente.")
        val groupA = groupOf(a)
        if (groupA == groupOf(b)) {
            return AmbienceCombination(
                false,
                "${shortLabel(a)} e ${shortLabel(b)} são do mesmo grupo (${GROUP_LABELS[groupA]}): escolha um só.",
            )
        }
        val blocked = BLOCKED_PAIRS.firstOrNull { (x, y, _) -> (x == a && y == b) || (x == b && y == a) }
        if (blocked != null) return AmbienceCombination(false, "Não combina: ${blocked.third}.")
        return AmbienceCombination(true)
    }

    /** Os dois na ordem fixa dos grupos (a ordem dos toques não muda o resultado). */
    fun order(a: String, b: String): Pair<String, String> =
        if (GROUP_ORDER.indexOf(groupOf(a)) <= GROUP_ORDER.indexOf(groupOf(b))) a to b else b to a

    /** 1 ambiente, ou os 2 na ordem fixa; par que não combina fica só com o primeiro. */
    fun resolve(a: String, b: String?, shortLabel: (String) -> String): List<String> {
        if (b == null || !canCombine(a, b, shortLabel).ok) return listOf(a)
        val (first, second) = order(a, b)
        return listOf(first, second)
    }

    /**
     * Mistura da Bolha: 1 ambiente = ele mesmo; 2 = as regras da Fase 7 sobre [normal]
     * (velocidade 1,0×). [catalog] é o catálogo oficial (assets/audio-presets.json).
     */
    fun mixForBubble(
        ambienceId: String,
        secondAmbienceId: String?,
        catalog: List<NativePresetSettings>,
    ): NativePresetSettings {
        val byId = catalog.associateBy { it.id }
        val label: (String) -> String = { id -> byId[id]?.shortLabel ?: id }
        val ids = resolve(ambienceId, secondAmbienceId, label)
        val ambiences = ids.map { byId[it] ?: throw IllegalArgumentException("Ambiente fora do catálogo: $it") }
        if (ambiences.size == 1) return ambiences.first()
        val base = byId["normal"] ?: throw IllegalArgumentException("Catálogo sem o preset normal")
        val lead = ambiences.first()

        // Um só eco: o mais forte (empate fica com o ambiente que vem depois)
        fun wetOf(s: NativePresetSettings) = if (s.reverbRoom == "none") 0f else s.reverbWet
        var reverbSource = base
        for (ambience in ambiences) {
            if (wetOf(ambience) >= wetOf(reverbSource)) reverbSource = ambience
        }
        val reverbRoom = reverbSource.reverbRoom
        val reverbWet = if (reverbRoom == "none") {
            0f
        } else {
            min(MAX_REVERB_WET, max(wetOf(base), ambiences.maxOf { wetOf(it) }))
        }

        val bassCuts = ambiences.map { it.bassBoostDb }.filter { it < 0f }
        val bassBoostDb = if (bassCuts.isNotEmpty()) {
            bassCuts.min()
        } else {
            min(MAX_BASS_BOOST_DB, max(base.bassBoostDb, ambiences.maxOf { it.bassBoostDb }))
        }
        val panSource = ambiences.firstOrNull { it.pan8dEnabled } ?: if (base.pan8dEnabled) base else lead

        return NativePresetSettings(
            id = ids.joinToString("+"),
            label = ids.joinToString(" + ") { label(it) },
            shortLabel = ids.joinToString(" + ") { label(it) },
            family = lead.family,
            enabled = true,
            speed = base.speed,
            reverbRoom = reverbRoom,
            reverbWet = round(reverbWet, 2),
            bassBoostDb = round(bassBoostDb, 1),
            midGainDb = lead.midGainDb,
            trebleGainDb = lead.trebleGainDb,
            highPassHz = max(base.highPassHz, ambiences.maxOf { it.highPassHz }),
            lowPassHz = min(base.lowPassHz, ambiences.minOf { it.lowPassHz }),
            saturation = min(MAX_SATURATION, max(base.saturation, ambiences.maxOf { it.saturation })),
            pan8dEnabled = panSource.pan8dEnabled,
            preservePitch = base.preservePitch,
            pitchSemitones = base.pitchSemitones,
        )
    }

    /** Nome da mistura, ex.: "Bass Boosted + Chuva". */
    fun label(ambienceId: String, secondAmbienceId: String?, catalog: List<NativePresetSettings>): String =
        mixForBubble(ambienceId, secondAmbienceId, catalog).let { mix ->
            if (mix.id.contains('+')) mix.label else mix.shortLabel
        }

    private fun round(value: Float, decimals: Int): Float {
        var factor = 1f
        repeat(decimals) { factor *= 10f }
        return (value * factor).roundToInt() / factor
    }
}

package com.slowcore.studio.audiofx

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Ajustes de um preset como vêm do catálogo oficial (packages/audio-presets,
 * exportado em assets/audio-presets.json). Aqui não se define nenhum valor de preset.
 */
data class NativePresetSettings(
    val id: String,
    val label: String,
    val family: String,
    val enabled: Boolean,
    val speed: Float,
    val reverbRoom: String,
    val reverbWet: Float,
    val bassBoostDb: Float,
    val midGainDb: Float,
    val trebleGainDb: Float,
    val highPassHz: Float,
    val lowPassHz: Float,
    val saturation: Float,
    val pan8dEnabled: Boolean,
    /** true = mudar a velocidade não muda o tom (só a Camada B usa, para o tom ao vivo). */
    val preservePitch: Boolean = true,
    val pitchSemitones: Float = 0f,
    /** Nome curto do catálogo (ex.: "Bass Boosted"), usado no nome da mistura da Bolha. */
    val shortLabel: String = label,
)

/** Parâmetros de sala para EnvironmentalReverb (com PresetReverb como plano B). */
data class ReverbPlan(
    val roomLevelMb: Int,
    val roomHfLevelMb: Int,
    val decayTimeMs: Int,
    val decayHfRatioPermille: Int,
    val reflectionsLevelMb: Int,
    val reverbLevelMb: Int,
    val reverbDelayMs: Int,
    val diffusionPermille: Int,
    val densityPermille: Int,
    /** Constante de android.media.audiofx.PresetReverb (1 = SMALLROOM ... 6 = PLATE). */
    val presetFallback: Short,
)

/** Plano completo de efeitos nativos para uma sessão de áudio de outro app. */
data class NativeEffectPlan(
    val presetId: String,
    val active: Boolean,
    /** Ganhos (dB) nas frequências de [AudioEffectPresetMapper.BAND_CENTERS_HZ] — caminho com limiter (API 28+). */
    val bandGainsDb: List<Float>,
    /** Ganho de entrada (dB, <= 0) antes do EQ para dar folga ao limiter. */
    val inputGainDb: Float,
    val limiterThresholdDb: Float,
    /** Ganhos normalizados (máximo 0 dB) para aparelhos sem limiter (API 26–27). */
    val fallbackBandGainsDb: List<Float>,
    /** Força do BassBoost (0–1000), usado só se o Equalizer do aparelho falhar. */
    val bassBoostStrength: Int,
    val reverb: ReverbPlan?,
    /** Preset muda velocidade: fora do player SlowCore só Reverb + EQ são aplicados. */
    val ignoresSpeed: Boolean,
    /** Partes do preset sem equivalente nativo (mostradas na UI da Bolha). */
    val ignoredFeatures: List<String>,
)

/**
 * Traduz ajustes do catálogo em parâmetros dos efeitos oficiais do Android
 * (DynamicsProcessing / Equalizer / BassBoost / EnvironmentalReverb / PresetReverb).
 * Funções puras, sem classes do Android, para testes JUnit.
 */
object AudioEffectPresetMapper {
    val BAND_CENTERS_HZ: List<Float> =
        listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)

    /** Limites anti-clipping: nenhum reforço passa de +10 dB nem corte de -24 dB. */
    const val MAX_BAND_GAIN_DB = 10f
    const val MIN_BAND_GAIN_DB = -24f
    const val LIMITER_THRESHOLD_DB = -1f
    private const val FILTER_SLOPE_DB_PER_OCTAVE = 12f
    private const val SPEED_TOLERANCE = 0.01f

    fun map(settings: NativePresetSettings): NativeEffectPlan {
        val bypass = !settings.enabled || settings.id == "normal"
        val gains = if (bypass) {
            BAND_CENTERS_HZ.map { 0f }
        } else {
            BAND_CENTERS_HZ.map { hz -> bandGainDb(settings, hz) }
        }
        val reverb = if (bypass) null else reverbPlan(settings.reverbRoom, settings.reverbWet)
        val maxBoost = max(0f, gains.maxOrNull() ?: 0f)
        val active = !bypass && (gains.any { abs(it) >= 0.1f } || reverb != null)

        val ignored = buildList {
            if (abs(settings.speed - 1f) >= SPEED_TOLERANCE) add("velocidade")
            if (settings.saturation > 0.05f) add("saturação")
            if (settings.pan8dEnabled) add("8D")
        }

        return NativeEffectPlan(
            presetId = settings.id,
            active = active,
            bandGainsDb = gains,
            inputGainDb = if (maxBoost > 0f) -(maxBoost * 0.5f) else 0f,
            limiterThresholdDb = LIMITER_THRESHOLD_DB,
            fallbackBandGainsDb = gains.map { it - maxBoost },
            bassBoostStrength = if (bypass) 0 else bassBoostStrength(settings.bassBoostDb),
            reverb = reverb,
            ignoresSpeed = !bypass && abs(settings.speed - 1f) >= SPEED_TOLERANCE,
            ignoredFeatures = if (bypass) emptyList() else ignored,
        )
    }

    /** Curva de EQ: prateleira de graves, sino de médios, prateleira de agudos e filtros de corte. */
    fun bandGainDb(settings: NativePresetSettings, hz: Float): Float {
        var gain = 0f
        gain += settings.bassBoostDb * shelfWeight(hz, fullAtOrBelow = 100f, zeroAt = 400f)
        gain += settings.midGainDb * bellWeight(hz, centerHz = 1000f, octavesToZero = 2f)
        gain += settings.trebleGainDb * shelfWeightHigh(hz, zeroAtOrBelow = 2000f, fullAt = 8000f)

        if (settings.highPassHz > 25f && hz < settings.highPassHz) {
            gain -= FILTER_SLOPE_DB_PER_OCTAVE * log2(settings.highPassHz / hz)
        }
        if (settings.lowPassHz < 19000f && hz > settings.lowPassHz) {
            gain -= FILTER_SLOPE_DB_PER_OCTAVE * log2(hz / settings.lowPassHz)
        }
        return gain.coerceIn(MIN_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    /** Interpola (em escala logarítmica de frequência) o ganho para bandas de outro aparelho. */
    fun interpolateGainDb(hz: Float, gains: List<Float>): Float {
        val centers = BAND_CENTERS_HZ
        require(gains.size == centers.size) { "gains deve ter ${centers.size} bandas" }
        if (hz <= centers.first()) return gains.first()
        if (hz >= centers.last()) return gains.last()
        for (i in 0 until centers.size - 1) {
            val lo = centers[i]
            val hi = centers[i + 1]
            if (hz in lo..hi) {
                val t = log2(hz / lo) / log2(hi / lo)
                return gains[i] + (gains[i + 1] - gains[i]) * t
            }
        }
        return gains.last()
    }

    /** Frequência de corte superior de cada banda (para as bandas do DynamicsProcessing). */
    fun bandCutoffsHz(): List<Float> = BAND_CENTERS_HZ.mapIndexed { i, center ->
        if (i == BAND_CENTERS_HZ.lastIndex) 20000f else sqrt(center * BAND_CENTERS_HZ[i + 1])
    }

    fun reverbPlan(room: String, wet: Float): ReverbPlan? {
        if (room == "none" || wet <= 0.01f) return null
        val level = wetToMillibels(wet)
        return when (room) {
            "room" -> ReverbPlan(level, -600, 600, 500, -1200, 0, 10, 700, 600, (if (wet > 0.2f) 2 else 1).toShort())
            "hall" -> ReverbPlan(level, -400, 1800, 600, -1500, 0, 25, 850, 800, 4.toShort())
            "cathedral" -> ReverbPlan(level, -500, 3500, 700, -1800, 0, 40, 1000, 1000, 5.toShort())
            "dream" -> ReverbPlan(level, -1200, 4500, 400, -2000, 0, 60, 1000, 1000, 6.toShort())
            else -> ReverbPlan(level, -600, 1200, 500, -1500, 0, 20, 800, 800, 2.toShort())
        }
    }

    /** Proporção de eco (0–0,8) para nível em milibéis (-9000..0). */
    fun wetToMillibels(wet: Float): Int {
        if (wet <= 0f) return -9000
        return (2000f * log10(min(1f, wet))).roundToInt().coerceIn(-9000, 0)
    }

    fun bassBoostStrength(bassBoostDb: Float): Int =
        ((bassBoostDb / MAX_BAND_GAIN_DB) * 1000f).roundToInt().coerceIn(0, 1000)

    private fun shelfWeight(hz: Float, fullAtOrBelow: Float, zeroAt: Float): Float = when {
        hz <= fullAtOrBelow -> 1f
        hz >= zeroAt -> 0f
        else -> 1f - log2(hz / fullAtOrBelow) / log2(zeroAt / fullAtOrBelow)
    }

    private fun shelfWeightHigh(hz: Float, zeroAtOrBelow: Float, fullAt: Float): Float = when {
        hz <= zeroAtOrBelow -> 0f
        hz >= fullAt -> 1f
        else -> log2(hz / zeroAtOrBelow) / log2(fullAt / zeroAtOrBelow)
    }

    private fun bellWeight(hz: Float, centerHz: Float, octavesToZero: Float): Float =
        max(0f, 1f - abs(log2(hz / centerHz)) / octavesToZero)
}

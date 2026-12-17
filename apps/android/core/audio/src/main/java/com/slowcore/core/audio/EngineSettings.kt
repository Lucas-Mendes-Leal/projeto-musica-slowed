package com.slowcore.core.audio

/**
 * Tudo o que muda ao vivo no motor (N4.2b + N4.3b), na mesma linguagem do `AudioSettings` do motor
 * web: velocidade e tom; e, com os efeitos ligados (um preset, não o Normal), os 5 filtros e a
 * saturação (0 a 1). Desligado, o som passa intacto, como o caminho "bypass" do motor web.
 */
data class EngineSettings(
    val speed: Float = 1f,
    val detuneCents: Float = 0f,
    val effectsOn: Boolean = false,
    val highPassHz: Float = 20f,
    val lowPassHz: Float = 20000f,
    val bassBoostDb: Float = 0f,
    val midGainDb: Float = 0f,
    val trebleGainDb: Float = 0f,
    /** Em `Double`, como no catálogo: a curva sai igual à do motor web. */
    val saturation: Double = 0.0,
) {
    /** Ritmo (velocidade × tom): o quanto a música anda por segundo de som. */
    val rate: Double get() = EngineSpeed.rateFor(speed, detuneCents)

    /** Mesmos filtros, mesma saturação e mesmo liga/desliga (a velocidade não conta). */
    fun sameEffects(other: EngineSettings): Boolean =
        effectsOn == other.effectsOn && highPassHz == other.highPassHz && lowPassHz == other.lowPassHz &&
            bassBoostDb == other.bassBoostDb && midGainDb == other.midGainDb && trebleGainDb == other.trebleGainDb &&
            saturation == other.saturation
}

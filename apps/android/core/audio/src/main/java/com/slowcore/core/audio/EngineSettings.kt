package com.slowcore.core.audio

/**
 * Tudo o que muda ao vivo no motor (N4.2b a N4.6c), na mesma linguagem do `AudioSettings` do motor
 * web: velocidade e tom; e, com os efeitos ligados (um preset, não o Normal), os 5 filtros, a
 * saturação (0 a 1), o reverb (sala e quantidade), o 8D, a fita e a chuva. Desligado, o som passa intacto, como o caminho
 * "bypass" do motor web (só a cauda do reverb que ainda soa termina).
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
    /** "none", "room", "hall", "cathedral" ou "dream", como `reverbRoom` no catálogo. */
    val reverbRoom: String = "none",
    /** Quantidade de reverb, 0 a 1 (`reverbWet`). */
    val reverbWet: Double = 0.0,
    /** 8D: o som passeia de um lado para o outro (`pan8dEnabled`), no ritmo `pan8dRateHz`. */
    val pan8d: Boolean = false,
    val pan8dRateHz: Double = 0.14,
    /** Fita: o som ondula (`wowFlutter`, 0 a 1) e chia (`tapeHiss`, 0 a 1). */
    val wowFlutter: Double = 0.0,
    val tapeHiss: Double = 0.0,
    /** Chuva e tempestade (`rainLevel`, `stormLevel`, 0 a 1): o volume segue o da música. */
    val rainLevel: Double = 0.0,
    val stormLevel: Double = 0.0,
) {
    /** A sala como o motor C++ entende: 0 = sem reverb, 1 = sala, 2 = salão, 3 = catedral, 4 = sonho. */
    val reverbRoomCode: Int get() = ROOMS.indexOf(reverbRoom).coerceAtLeast(0)

    /** Ritmo (velocidade × tom): o quanto a música anda por segundo de som. */
    val rate: Double get() = EngineSpeed.rateFor(speed, detuneCents)

    /** Mesmos filtros, saturação, reverb, 8D, fita, chuva e liga/desliga (a velocidade não conta). */
    fun sameEffects(other: EngineSettings): Boolean =
        effectsOn == other.effectsOn && highPassHz == other.highPassHz && lowPassHz == other.lowPassHz &&
            bassBoostDb == other.bassBoostDb && midGainDb == other.midGainDb && trebleGainDb == other.trebleGainDb &&
            saturation == other.saturation && reverbRoom == other.reverbRoom && reverbWet == other.reverbWet &&
            pan8d == other.pan8d && pan8dRateHz == other.pan8dRateHz &&
            wowFlutter == other.wowFlutter && tapeHiss == other.tapeHiss &&
            rainLevel == other.rainLevel && stormLevel == other.stormLevel

    private companion object {
        val ROOMS = listOf("none", "room", "hall", "cathedral", "dream")
    }
}

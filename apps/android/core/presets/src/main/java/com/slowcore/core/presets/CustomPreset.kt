package com.slowcore.core.presets

/** N5.3c: um preset salvo pela pessoa, com os campos do app antigo (`CustomPreset` de `packages/audio-presets`). */
data class CustomPreset(
    val id: String,
    val name: String,
    /** A categoria escolhida; null nos que vieram sem ela (aí vale a da velocidade). */
    val family: String?,
    /** ISO 8601, como no app antigo. */
    val createdAt: String,
    val settings: AudioSettings,
) {
    /** `resolveCustomPresetFamily`. */
    val kind: String get() = family ?: inferFamily(settings)

    /** `isSpeedCustomPreset`: só os de Slowed e os Acelerados misturam com ambiente. */
    val canMix: Boolean get() = kind == SLOWED || kind == NIGHTCORE

    /** Com até 2 ambientes por cima; sem nenhum, é o que foi salvo (`customBaseSettings`). */
    fun settingsWith(ambiences: List<String>): AudioSettings = AudioClamp.clamp(
        if (ambiences.isEmpty() || !canMix) pure(settings) else AmbienceMix.mixIntoCustom(settings, ambiences[0], ambiences.getOrNull(1)),
    )

    companion object {
        const val MAX_NAME_LENGTH = 60
        const val SLOWED = "slowed"
        const val NIGHTCORE = "nightcore"
        const val ATMOSPHERIC = "atmospheric"
        val families = listOf(SLOWED, NIGHTCORE, ATMOSPHERIC)

        /** `inferCustomPresetFamily`. */
        fun inferFamily(settings: AudioSettings): String = when {
            settings.speed < 0.96 -> SLOWED
            settings.speed > 1.04 -> NIGHTCORE
            else -> ATMOSPHERIC
        }

        /** Sem as marcas de mistura: o som é o mesmo, some só o "de onde veio". */
        fun pure(settings: AudioSettings): AudioSettings =
            settings.copy(presetId = AudioClamp.CUSTOM, enabled = true, ambienceId = null, secondAmbienceId = null)
    }
}

package com.slowcore.nativo.playback

import kotlin.math.roundToInt

/**
 * N4.7c3: a passagem suave entre as músicas, como a "Transição suave" do app antigo
 * (`DEFAULT_CROSSFADE_CONFIG`: desligada, 4 s, de 2 a 12 s em segundos inteiros). A mistura em si é
 * do motor (`EngineProcessor`); aqui ficam o ajuste e as regras de quando ela pode acontecer.
 */
data class CrossfadeSetting(val enabled: Boolean = false, val seconds: Int = DEFAULT_SECONDS) {
    /** O mesmo ajuste com a duração dentro do permitido. */
    fun normalized(): CrossfadeSetting = copy(seconds = clampSeconds(seconds.toDouble()))

    /** "Passagem suave: 4 s" ou "Passagem suave: não". */
    val label: String get() = if (enabled) "Passagem suave: $seconds s" else "Passagem suave: não"

    companion object {
        const val DEFAULT_SECONDS = 4
        const val MIN_SECONDS = 2
        const val MAX_SECONDS = 12

        /** O app antigo começa a preparar a próxima 30 s antes da passagem (`PRELOAD_LEAD_SECONDS`). */
        const val PREPARE_LEAD_SECONDS = 30.0

        fun clampSeconds(value: Double): Int =
            if (value.isNaN()) DEFAULT_SECONDS else value.roundToInt().coerceIn(MIN_SECONDS, MAX_SECONDS)

        /**
         * A passagem só acontece indo para outra música da fila, e não com a música repetindo, com o timer
         * "fim da música" (ele para no fim) ou com um trecho repetindo (a música não chega ao fim).
         */
        fun allowed(
            setting: CrossfadeSetting,
            hasNext: Boolean,
            repeatTrack: Boolean,
            sleepAtEndOfTrack: Boolean,
            sectionActive: Boolean,
        ): Boolean = setting.enabled && hasNext && !repeatTrack && !sleepAtEndOfTrack && !sectionActive

        /** Hora de preparar o começo da próxima: faltam até 30 s (no tempo real) para a passagem começar. */
        fun timeToPrepare(remainingRealSeconds: Double, setting: CrossfadeSetting): Boolean =
            remainingRealSeconds <= PREPARE_LEAD_SECONDS + setting.seconds

        /**
         * Quanto do começo da próxima decodificar: ela toca a passagem inteira e mais outro tanto enquanto o
         * Media3 a alcança (no ritmo de agora), com folga para o desvio e para o ritmo subir um pouco.
         */
        fun headSeconds(setting: CrossfadeSetting, rate: Double): Double =
            2.0 * setting.seconds * maxOf(1.0, rate) * 1.25 + 2.0
    }
}

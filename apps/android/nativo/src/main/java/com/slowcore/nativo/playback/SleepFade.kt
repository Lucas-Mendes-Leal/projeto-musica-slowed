package com.slowcore.nativo.playback

import com.slowcore.studio.SleepTimerLogic

/**
 * N4.1c: o volume baixa aos poucos nos últimos segundos do timer para dormir (regra do app antigo,
 * `SleepTimerLogic`: até 20 s de fade). Curva em "S" suave para não parecer um corte.
 */
object SleepFade {
    /** Volume (0 a 1) depois de `elapsedMs` de um fade que dura `durationMs`. */
    fun volumeAt(elapsedMs: Long, durationMs: Long): Float {
        if (durationMs <= 0) return 0f
        val t = (elapsedMs.toDouble() / durationMs).coerceIn(0.0, 1.0)
        val s = t * t * (3 - 2 * t) // smoothstep
        return (1 - s).toFloat()
    }

    /** Quanto dura o fade quando ele começa com `remainingMs` faltando (entre 1 s e 20 s). */
    fun durationFor(remainingMs: Long): Long = SleepTimerLogic.fadeSecondsFor(remainingMs) * 1000L
}

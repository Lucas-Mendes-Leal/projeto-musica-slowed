package com.slowcore.nativo.playback

import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerMode
import com.slowcore.studio.SleepTimerSnapshot

/**
 * N4.9: de quanto em quanto tempo o serviço acorda. Guardar a posição e preparar a passagem suave pedem só
 * uma olhada por segundo; só o volume baixando no fim do timer para dormir precisa de 10 por segundo.
 */
object TickPacing {
    const val IDLE_MS = 1_000L
    const val FADE_MS = 100L

    /** Espera até a próxima olhada, ou null quando não há nada para acompanhar. */
    fun nextDelayMs(sleep: SleepTimerSnapshot, isPlaying: Boolean, nowElapsedMs: Long): Long? = when {
        sleep.mode == SleepTimerMode.DURATION && sleep.fadeStarted -> FADE_MS
        // acorda bem na hora de o volume começar a baixar
        sleep.mode == SleepTimerMode.DURATION ->
            (sleep.remainingMs(nowElapsedMs) - SleepTimerLogic.FADE_DURATION_MS).coerceIn(FADE_MS, IDLE_MS)
        isPlaying -> IDLE_MS
        else -> null
    }
}

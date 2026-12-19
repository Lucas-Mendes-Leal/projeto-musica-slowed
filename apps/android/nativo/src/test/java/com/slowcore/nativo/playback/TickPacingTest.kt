package com.slowcore.nativo.playback

import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerSnapshot
import com.slowcore.studio.SleepTimerTickAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TickPacingTest {
    @Test
    fun wakesOncePerSecondWhilePlayingAndNeverWhenStopped() {
        assertEquals(1_000L, TickPacing.nextDelayMs(SleepTimerSnapshot.OFF, isPlaying = true, nowElapsedMs = 0))
        assertNull(TickPacing.nextDelayMs(SleepTimerSnapshot.OFF, isPlaying = false, nowElapsedMs = 0))
        val endOfTrack = SleepTimerLogic.startEndOfTrack("música")
        assertEquals(1_000L, TickPacing.nextDelayMs(endOfTrack, isPlaying = true, nowElapsedMs = 0))
        assertNull(TickPacing.nextDelayMs(endOfTrack, isPlaying = false, nowElapsedMs = 0))
    }

    /** Roda o timer de 1 minuto inteiro com as esperas escolhidas. */
    @Test
    fun theSleepTimerStillFadesAndStopsOnTime() {
        var sleep = SleepTimerLogic.startMinutes(1, 137L)!!
        var now = 137L
        var fadeAt = -1L
        var fadeTicks = 0
        var wakeups = 0
        while (true) {
            val (next, action) = SleepTimerLogic.evaluateTick(sleep, now)
            sleep = next
            wakeups++
            if (action == SleepTimerTickAction.START_FADE) fadeAt = now
            if (action == SleepTimerTickAction.FINISH_PAUSE) break
            if (fadeAt >= 0) fadeTicks++
            now += TickPacing.nextDelayMs(sleep, isPlaying = true, nowElapsedMs = now)!!
        }
        assertEquals("o volume começa a baixar aos 40 s", 40_137.0, fadeAt.toDouble(), 100.0)
        assertEquals("para em 1 minuto", 60_137.0, now.toDouble(), 100.0)
        assertTrue("o volume baixa em degraus pequenos: $fadeTicks", fadeTicks >= 199)
        assertTrue("antes disso, uma olhada por segundo: ${wakeups - fadeTicks}", wakeups - fadeTicks <= 42)
    }
}

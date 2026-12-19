package com.slowcore.studio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerStateTest {

    @Test
    fun startsWithinValidBoundsAndRunsFadeThenPauseUsingMonotonicClock() {
        assertNull(SleepTimerLogic.startMinutes(0, 1_000L))
        assertNull(SleepTimerLogic.startMinutes(-5, 1_000L))
        assertNull(SleepTimerLogic.startMinutes(481, 1_000L))
        assertNotNull(SleepTimerLogic.startMinutes(480, 1_000L))

        val start = SleepTimerLogic.startMinutes(15, 10_000L)!!
        assertEquals(SleepTimerMode.DURATION, start.mode)
        assertTrue(start.active)
        assertEquals(900_000L, start.remainingMs(10_000L))

        // Antes dos últimos 20 s -> segue contando
        val (midState, midAction) = SleepTimerLogic.evaluateTick(start, 10_000L + 870_000L)
        assertEquals(SleepTimerTickAction.NONE, midAction)
        assertFalse(midState.fadeStarted)

        // Exatamente nos 20 s finais -> dispara START_FADE uma única vez
        val fadeNow = 10_000L + 880_000L
        val (fadeState, fadeAction) = SleepTimerLogic.evaluateTick(midState, fadeNow)
        assertEquals(SleepTimerTickAction.START_FADE, fadeAction)
        assertTrue(fadeState.fadeStarted)
        assertEquals(20, SleepTimerLogic.fadeSecondsFor(fadeState.remainingMs(fadeNow)))

        // Tick seguinte durante o fade -> NONE (não reinicia fade)
        val (fadingAgain, againAction) = SleepTimerLogic.evaluateTick(fadeState, fadeNow + 2_000L)
        assertEquals(SleepTimerTickAction.NONE, againAction)
        assertTrue(fadingAgain.fadeStarted)

        // Zera o tempo -> FINISH_PAUSE e volta para OFF
        val (endedState, endAction) = SleepTimerLogic.evaluateTick(fadingAgain, 10_000L + 900_000L)
        assertEquals(SleepTimerTickAction.FINISH_PAUSE, endAction)
        assertFalse(endedState.active)
        assertEquals(SleepTimerMode.OFF, endedState.mode)

        // Exporta JSON válido para WebView
        val json = JSONObject(fadeState.toJson(fadeNow))
        assertEquals("duration", json.getString("mode"))
        assertTrue(json.getBoolean("active"))
        assertTrue(json.getBoolean("fadeStarted"))
        assertEquals(20_000L, json.getLong("remainingMs"))
    }

    @Test
    fun handlesEndOfTrackOnEndedOrTitleChangeAndFormatsClock() {
        val armed = SleepTimerLogic.startEndOfTrack("Música Atual")
        assertEquals(SleepTimerMode.END_OF_TRACK, armed.mode)

        // Mesmo título continua aguardando
        val (sameTrack, stopSame) = SleepTimerLogic.evaluateTrackTitleChanged(armed, "Música Atual")
        assertFalse(stopSame)
        assertEquals(SleepTimerMode.END_OF_TRACK, sameTrack.mode)

        // Trocou de faixa no stream contínuo -> encerra timer
        val (changedTrack, stopChanged) = SleepTimerLogic.evaluateTrackTitleChanged(sameTrack, "Outra Música")
        assertTrue(stopChanged)
        assertFalse(changedTrack.active)

        // Fim natural da faixa -> encerra timer
        val (endedTrack, stopEnded) = SleepTimerLogic.evaluateTrackEnded(armed)
        assertTrue(stopEnded)
        assertFalse(endedTrack.active)

        assertEquals("00:18", SleepTimerLogic.formatRemaining(17_200L))
        assertEquals("14:59", SleepTimerLogic.formatRemaining(899_000L))
        assertEquals("1:00:00", SleepTimerLogic.formatRemaining(3_600_000L))
    }

    @Test
    fun readsTypedMinutes() {
        for (bad in listOf("", "0", "-10", "481", "15.5", "99999999999")) assertNull(bad, SleepTimerLogic.parseCustomMinutes(bad))
        assertEquals(45, SleepTimerLogic.parseCustomMinutes(" 45 "))
        assertEquals(480, SleepTimerLogic.parseCustomMinutes("480"))
    }
}

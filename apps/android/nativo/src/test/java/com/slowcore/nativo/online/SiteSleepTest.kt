package com.slowcore.nativo.online

import com.slowcore.studio.SleepTimerLogic
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteSleepTest {
    @Test
    fun wakesRarelyFarFromTheEndAndEverySecondNearIt() {
        val thirty = SleepTimerLogic.startMinutes(30, nowElapsedMs = 0)!!
        assertEquals(60_000L, sleepTickDelay(thirty, now = 0))
        // a 50 s do fim: acorda a tempo de começar a abaixar o som aos 20 s
        assertEquals(30_000L, sleepTickDelay(thirty, now = thirty.endAtElapsedMs - 50_000))
        assertEquals(1_000L, sleepTickDelay(thirty, now = thirty.endAtElapsedMs - 20_000))
        assertEquals(1_000L, sleepTickDelay(thirty.copy(fadeStarted = true), now = thirty.endAtElapsedMs - 5_000))
    }

    @Test
    fun theSiteNameIsNotASong() {
        assertEquals(false, isSongTitle("YouTube Music"))
        assertEquals(false, isSongTitle(" "))
        assertEquals(true, isSongTitle("Never Gonna Give You Up | YouTube Music"))
    }
}

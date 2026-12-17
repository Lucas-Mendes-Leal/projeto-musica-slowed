package com.slowcore.nativo.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepFadeTest {
    @Test
    fun goesFromFullToSilenceSmoothly() {
        assertEquals(1f, SleepFade.volumeAt(0, 20_000), 0f)
        assertEquals(0.5f, SleepFade.volumeAt(10_000, 20_000), 1e-6f)
        assertEquals(0f, SleepFade.volumeAt(20_000, 20_000), 0f)
        assertEquals(0f, SleepFade.volumeAt(99_000, 20_000), 0f)
        assertEquals(0f, SleepFade.volumeAt(0, 0), 0f)
        var last = 1f
        for (t in 0..20_000 step 100) {
            val v = SleepFade.volumeAt(t.toLong(), 20_000)
            assertTrue("o volume nunca sobe", v <= last)
            last = v
        }
    }

    @Test
    fun fadeLengthFollowsTheOldApp() {
        assertEquals(20_000L, SleepFade.durationFor(20_000))
        assertEquals(20_000L, SleepFade.durationFor(60_000))
        assertEquals(5_000L, SleepFade.durationFor(4_200))
        assertEquals(1_000L, SleepFade.durationFor(0))
    }
}

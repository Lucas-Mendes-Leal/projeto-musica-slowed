package com.slowcore.nativo.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossfadeSettingTest {
    @Test
    fun startsOffWithFourSecondsLikeTheOldApp() {
        val s = CrossfadeSetting()
        assertFalse(s.enabled)
        assertEquals(4, s.seconds)
        assertEquals("Passagem suave: não", s.label)
        assertEquals("Passagem suave: 4 s", s.copy(enabled = true).label)
    }

    @Test
    fun secondsStayBetweenTwoAndTwelve() {
        assertEquals(2, CrossfadeSetting.clampSeconds(0.0))
        assertEquals(12, CrossfadeSetting.clampSeconds(40.0))
        assertEquals(7, CrossfadeSetting.clampSeconds(6.6))
        assertEquals(4, CrossfadeSetting.clampSeconds(Double.NaN))
        assertEquals(12, CrossfadeSetting(true, 99).normalized().seconds)
    }

    @Test
    fun onlyBetweenDifferentSongsThatReachTheEnd() {
        val on = CrossfadeSetting(enabled = true)
        assertTrue(CrossfadeSetting.allowed(on, hasNext = true, repeatTrack = false, sleepAtEndOfTrack = false, sectionActive = false))
        assertFalse(CrossfadeSetting.allowed(CrossfadeSetting(), true, false, false, false))
        assertFalse("última da fila", CrossfadeSetting.allowed(on, false, false, false, false))
        assertFalse("repetir a música", CrossfadeSetting.allowed(on, true, true, false, false))
        assertFalse("timer no fim da música", CrossfadeSetting.allowed(on, true, false, true, false))
        assertFalse("trecho repetindo", CrossfadeSetting.allowed(on, true, false, false, true))
    }

    @Test
    fun preparesThirtySecondsBeforeTheMix() {
        val s = CrossfadeSetting(true, 4)
        assertFalse(CrossfadeSetting.timeToPrepare(60.0, s))
        assertTrue(CrossfadeSetting.timeToPrepare(34.0, s))
        assertTrue(CrossfadeSetting.timeToPrepare(1.0, s))
    }

    @Test
    fun headCoversTheMixAndTheCatchUp() {
        assertEquals(12.0, CrossfadeSetting.headSeconds(CrossfadeSetting(true, 4), 0.8), 1e-9)
        assertEquals(2.0 * 4 * 1.5 * 1.25 + 2, CrossfadeSetting.headSeconds(CrossfadeSetting(true, 4), 1.5), 1e-9)
    }
}

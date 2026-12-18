package com.slowcore.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class EngineSpeedTest {
    @Test
    fun rateIsTheSameMathAsTheEngine() {
        assertEquals(1.0, EngineSpeed.rateFor(1f, 0f), 0.0)
        assertEquals(0.85f.toDouble(), EngineSpeed.rateFor(0.85f, 0f), 0.0) // velocidade entra como float
        assertEquals(0.5, EngineSpeed.rateFor(1f, -1200f), 0.0)
        assertEquals(Math.pow(2.0, -0.25), EngineSpeed.rateFor(1f, -300f), 1e-15)
        assertEquals(EngineSpeed.MIN_RATE, EngineSpeed.rateFor(0.1f, 0f), 0.0)
        assertEquals(EngineSpeed.MAX_RATE, EngineSpeed.rateFor(9f, 0f), 0.0)
        assertEquals(EngineSpeed.MIN_RATE, EngineSpeed.rateFor(Float.NaN, 0f), 0.0)
    }

    @Test
    fun mapFollowsEachSpeedFromWhereItStarted() {
        val map = SpeedMap()
        map.reset(1.0)
        assertEquals(44100.0, map.inputFramesAt(44100), 0.0)
        // a partir do quadro 44.100 de saída, 0,85x
        map.change(44100, 44100.0, 0.85)
        assertEquals(44100.0 + 0.85 * 44100, map.inputFramesAt(88200), 1e-9)
        // quadros de antes da troca continuam no ritmo antigo (o som que ainda está saindo)
        assertEquals(22050.0, map.inputFramesAt(22050), 0.0)
        // depois, 1,28x, a partir da posição que o motor informou
        map.change(88200, 81585.0, 1.28)
        assertEquals(81585.0 + 1.28 * 1000, map.inputFramesAt(89200), 1e-9)
        assertEquals(3, map.segments)
    }

    @Test
    fun aChangeBeforeAnyOutputReplacesTheStart() {
        val map = SpeedMap()
        map.reset(1.0)
        map.change(0, 0.0, 0.85)
        assertEquals(1, map.segments)
        assertEquals(0.85 * 1000, map.inputFramesAt(1000), 1e-9)
        map.reset(1.28) // flush: recomeça
        assertEquals(1280.0, map.inputFramesAt(1000), 1e-9)
    }

    @Test
    fun manyChangesKeepWorking() {
        val map = SpeedMap()
        map.reset(1.0)
        var input = 0.0
        for (i in 1..100) {
            input += 1000 * (if (i % 2 == 0) 0.85 else 1.0)
            map.change(i * 1000L, input, if (i % 2 == 0) 1.0 else 0.85)
        }
        assertEquals(101, map.segments)
        assertEquals(input + 500 * 1.0, map.inputFramesAt(100_500), 1e-6) // a última troca (100, par) foi para 1x
    }

    @Test
    fun settingsCompareEffectsWithoutSpeed() {
        val a = EngineSettings(speed = 0.85f, effectsOn = true, lowPassHz = 14000f)
        assertTrue(a.sameEffects(a.copy(speed = 1.28f, detuneCents = -300f)))
        assertFalse(a.sameEffects(a.copy(lowPassHz = 16000f)))
        assertFalse(a.sameEffects(a.copy(effectsOn = false)))
        assertFalse(a.sameEffects(a.copy(saturation = 0.22)))
        assertFalse(a.sameEffects(a.copy(reverbRoom = "hall")))
        assertFalse(a.sameEffects(a.copy(reverbWet = 0.36)))
        assertFalse(a.sameEffects(a.copy(pan8d = true)))
        assertFalse(a.sameEffects(a.copy(pan8dRateHz = 0.3)))
        assertFalse(a.sameEffects(a.copy(wowFlutter = 0.5)))
        assertFalse(a.sameEffects(a.copy(tapeHiss = 0.45)))
        assertFalse(a.sameEffects(a.copy(rainLevel = 0.5)))
        assertFalse(a.sameEffects(a.copy(stormLevel = 0.5)))
        // a sala como o motor C++ entende
        assertEquals(0, EngineSettings().reverbRoomCode)
        assertEquals(listOf(1, 2, 3, 4, 0), listOf("room", "hall", "cathedral", "dream", "outra").map { EngineSettings(reverbRoom = it).reverbRoomCode })
        assertEquals(EngineSpeed.rateFor(0.85f, 0f), a.rate, 0.0)
    }
}

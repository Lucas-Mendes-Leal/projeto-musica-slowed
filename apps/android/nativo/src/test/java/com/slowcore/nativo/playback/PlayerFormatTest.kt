package com.slowcore.nativo.playback

import com.slowcore.studio.LoopSection
import com.slowcore.studio.LoopState
import com.slowcore.studio.SleepTimerMode
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerFormatTest {
    @Test
    fun timeLikeTheOldApp() {
        assertEquals("0:00", PlayerFormat.time(0))
        assertEquals("0:00", PlayerFormat.time(-5))
        assertEquals("3:07", PlayerFormat.time(187_400))
        assertEquals("1:02:05", PlayerFormat.time(3_725_000))
    }

    @Test
    fun titleDropsOnlyAudioExtensions() {
        assertEquals("Minha música", PlayerFormat.titleFromFileName("Minha música.mp3"))
        assertEquals("faixa 2", PlayerFormat.titleFromFileName("faixa 2.FLAC"))
        assertEquals("Ao vivo v1.2", PlayerFormat.titleFromFileName("Ao vivo v1.2"))
        assertEquals("Música sem nome", PlayerFormat.titleFromFileName(null))
        assertEquals("Música sem nome", PlayerFormat.titleFromFileName("  "))
        assertEquals(".mp3", PlayerFormat.titleFromFileName(".mp3"))
    }

    @Test
    fun queueLabel() {
        assertEquals("", PlayerUiState().queueLabel)
        assertEquals("2 de 3", PlayerUiState(index = 1, queueTitles = listOf("a", "b", "c")).queueLabel)
    }

    @Test
    fun buttonLabels() {
        val s = PlayerUiState()
        assertEquals("Normal · 1x", s.effectLabel)
        val mixed = s.copy(speedPresetId = "slowed-reverb", ambienceIds = listOf("rain"), rate = 0.8)
        assertEquals(com.slowcore.core.presets.AmbienceMix.label("slowed-reverb", "rain") + " · 0,8x", mixed.effectLabel)
        assertEquals(252_400L, s.copy(durationMs = 200_000, rate = 0.8, tailSeconds = 2.4).effectDurationMs)
        assertEquals(0L, s.copy(tailSeconds = 2.4).effectDurationMs)
        assertEquals(null, s.moreActive)
        assertEquals("timer ligado", s.copy(sleepMode = SleepTimerMode.END_OF_TRACK).moreActive)
        assertEquals(false, s.copy(queueTitles = listOf("a")).canShuffle)
        assertEquals("Fila (2)", s.copy(queueTitles = listOf("a", "b")).queueButtonLabel)
        assertEquals("Trecho: Escolher", s.sectionLabel)
        assertEquals("Trecho: 0:10–0:30 · ligado", s.copy(loop = LoopState(section = LoopSection(10.0, 30.0), sectionActive = true)).sectionLabel)
        assertEquals("Timer", s.sleepLabel(0))
        assertEquals("Timer: fim da música", s.copy(sleepMode = SleepTimerMode.END_OF_TRACK).sleepLabel(0))
        val running = s.copy(sleepMode = SleepTimerMode.DURATION, sleepEndElapsedMs = 1_000_000)
        assertEquals("Timer 14:32", running.sleepLabel(1_000_000 - 872_000))
        assertEquals("Timer 00:00", running.sleepLabel(2_000_000))
    }

    @Test
    fun sleepModeFromTheService() {
        assertEquals(SleepTimerMode.DURATION, PlayerFormat.sleepMode("duration"))
        assertEquals(SleepTimerMode.END_OF_TRACK, PlayerFormat.sleepMode("end-of-track"))
        assertEquals(SleepTimerMode.OFF, PlayerFormat.sleepMode("off"))
        assertEquals(SleepTimerMode.OFF, PlayerFormat.sleepMode(null))
    }
}

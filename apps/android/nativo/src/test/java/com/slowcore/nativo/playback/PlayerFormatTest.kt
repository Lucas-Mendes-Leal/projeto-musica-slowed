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
        assertEquals("0,8x", mixed.rateLabel)
    }

    @Test
    fun sleepAndCrossfadeStatus() {
        val s = PlayerUiState()
        assertEquals("Desligado", s.sleepStatus(0))
        val endOfTrack = s.copy(sleepMode = SleepTimerMode.END_OF_TRACK)
        assertEquals("Pausa no fim desta música", endOfTrack.sleepStatus(0))
        assertEquals(null, endOfTrack.sleepTotalMinutes)
        val running = s.copy(sleepMode = SleepTimerMode.DURATION, sleepEndElapsedMs = 1_000_000, sleepTotalMs = 900_000)
        assertEquals("Faltam 14:32", running.sleepStatus(1_000_000 - 872_000))
        assertEquals("Faltam 00:00", running.sleepStatus(2_000_000))
        assertEquals("Abaixando o volume · 00:12", running.copy(sleepFading = true).sleepStatus(1_000_000 - 12_000))
        assertEquals(15, running.sleepTotalMinutes)

        assertEquals("Passagem direta, sem silêncio entre as músicas", s.crossfadeStatus)
        val on = s.copy(crossfade = CrossfadeSetting(enabled = true, seconds = 4))
        assertEquals("Mistura as músicas por 4 s, com proteção de volume", on.crossfadeStatus)
        assertEquals("Parada enquanto a música estiver repetindo", on.copy(repeatTrack = true).crossfadeStatus)
        val section = LoopState(section = LoopSection(10.0, 30.0), sectionActive = true)
        assertEquals("Parada enquanto o trecho estiver repetindo", on.copy(loop = section).crossfadeStatus)
        assertEquals("Parada: o timer vai pausar no fim desta música", on.copy(sleepMode = SleepTimerMode.END_OF_TRACK).crossfadeStatus)
    }

    @Test
    fun sleepModeFromTheService() {
        assertEquals(SleepTimerMode.DURATION, PlayerFormat.sleepMode("duration"))
        assertEquals(SleepTimerMode.END_OF_TRACK, PlayerFormat.sleepMode("end-of-track"))
        assertEquals(SleepTimerMode.OFF, PlayerFormat.sleepMode("off"))
        assertEquals(SleepTimerMode.OFF, PlayerFormat.sleepMode(null))
    }
}

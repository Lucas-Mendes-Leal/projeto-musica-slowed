package com.slowcore.nativo.playback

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
}

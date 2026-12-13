package com.slowcore.studio.bubble

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleAutoShowTest {

    @Test
    fun showsOnlyWithOptionPermissionMusicScreenOnAndNonYouTubeSource() {
        // Arquivo Local (ou Minha Playlist) tocando: aparece mesmo se a aba web tiver um vídeo
        assertTrue(
            BubbleAutoShow.shouldShow(
                autoShowEnabled = true,
                hasOverlayPermission = true,
                alreadyRunning = false,
                appPlaying = true,
                screenInteractive = true,
                playingFromWeb = false,
                webPageUrl = "https://m.youtube.com/watch?v=abc123",
            ),
        )

        // SoundCloud e Bandcamp tocando: aparece
        assertTrue(
            BubbleAutoShow.shouldShow(
                autoShowEnabled = true,
                hasOverlayPermission = true,
                alreadyRunning = false,
                appPlaying = true,
                screenInteractive = true,
                playingFromWeb = true,
                webPageUrl = "https://soundcloud.com/artista/faixa",
            ),
        )
        assertTrue(
            BubbleAutoShow.shouldShow(
                autoShowEnabled = true,
                hasOverlayPermission = true,
                alreadyRunning = false,
                appPlaying = true,
                screenInteractive = true,
                playingFromWeb = true,
                webPageUrl = "https://bandcamp.com",
            ),
        )

        // YouTube e YouTube Music param ao sair do app: nunca abre sozinha
        assertFalse(
            BubbleAutoShow.shouldShow(
                autoShowEnabled = true,
                hasOverlayPermission = true,
                alreadyRunning = false,
                appPlaying = true,
                screenInteractive = true,
                playingFromWeb = true,
                webPageUrl = "https://m.youtube.com/watch?v=abc123",
            ),
        )
        assertFalse(
            BubbleAutoShow.shouldShow(
                autoShowEnabled = true,
                hasOverlayPermission = true,
                alreadyRunning = false,
                appPlaying = true,
                screenInteractive = true,
                playingFromWeb = true,
                webPageUrl = "https://music.youtube.com/watch?v=abc123",
            ),
        )

        // Opção desligada, sem permissão, já rodando, pausado ou tela apagada: não abre
        assertFalse(BubbleAutoShow.shouldShow(false, true, false, true, true, false, null))
        assertFalse(BubbleAutoShow.shouldShow(true, false, false, true, true, false, null))
        assertFalse(BubbleAutoShow.shouldShow(true, true, true, true, true, false, null))
        assertFalse(BubbleAutoShow.shouldShow(true, true, false, false, true, false, null))
        assertFalse(BubbleAutoShow.shouldShow(true, true, false, true, false, false, null))
    }

    @Test
    fun closesOnReturnOrPlaybackEndOnlyWhenOpenedAutomatically() {
        assertTrue(BubbleAutoShow.shouldCloseOnReturn(openedAutomatically = true, isRunning = true))
        assertFalse(BubbleAutoShow.shouldCloseOnReturn(openedAutomatically = false, isRunning = true))
        assertFalse(BubbleAutoShow.shouldCloseOnReturn(openedAutomatically = true, isRunning = false))

        assertTrue(BubbleAutoShow.shouldCloseOnPlaybackEnded(openedAutomatically = true, hasAppSession = false))
        assertFalse(BubbleAutoShow.shouldCloseOnPlaybackEnded(openedAutomatically = true, hasAppSession = true))
        assertFalse(BubbleAutoShow.shouldCloseOnPlaybackEnded(openedAutomatically = false, hasAppSession = false))
    }
}

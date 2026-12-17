package com.slowcore.studio.bubble

import com.slowcore.studio.YouTubeLeaveNotice

/**
 * Fase 11 (Etapa 11.4): regras puras para abrir a Bolha sozinha ao sair do app com música
 * tocando e fechá-la ao voltar ou quando a música termina (testável em JUnit).
 */
object BubbleAutoShow {

    fun shouldShow(
        autoShowEnabled: Boolean,
        hasOverlayPermission: Boolean,
        alreadyRunning: Boolean,
        appPlaying: Boolean,
        screenInteractive: Boolean,
        playingFromWeb: Boolean,
        webPageUrl: String?,
    ): Boolean {
        if (!autoShowEnabled || !hasOverlayPermission || alreadyRunning) return false
        if (!appPlaying || !screenInteractive) return false
        if (playingFromWeb && YouTubeLeaveNotice.isYouTubePage(webPageUrl)) return false
        return true
    }

    fun shouldCloseOnReturn(openedAutomatically: Boolean, isRunning: Boolean): Boolean =
        openedAutomatically && isRunning

    fun shouldCloseOnPlaybackEnded(openedAutomatically: Boolean, hasAppSession: Boolean): Boolean =
        openedAutomatically && !hasAppSession
}

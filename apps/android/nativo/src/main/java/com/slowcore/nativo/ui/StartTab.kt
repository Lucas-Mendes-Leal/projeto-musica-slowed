package com.slowcore.nativo.ui

/**
 * N7.1b: a aba ao abrir o app, como no antigo: Playlists quando há músicas guardadas; sem elas, o Player.
 * Se algo já está tocando (o app foi fechado e voltou pela notificação), abre onde a música está.
 */
object StartTab {
    fun choose(appPlaying: Boolean, sitePlaying: Boolean, hasTracks: Boolean): AppTab = when {
        appPlaying -> AppTab.Player
        sitePlaying -> AppTab.Online
        hasTracks -> AppTab.Playlists
        else -> AppTab.Player
    }
}

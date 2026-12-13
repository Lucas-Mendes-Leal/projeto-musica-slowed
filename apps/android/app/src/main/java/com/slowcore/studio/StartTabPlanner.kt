package com.slowcore.studio

enum class InitialAppTab {
    PLAYLISTS,
    LOCAL,
}

/**
 * Etapa 14.3: escolhe a tela inicial ao abrir o app.
 * Abre em Playlists quando há músicas salvas no aparelho; sem músicas salvas, abre no Arquivo Local.
 */
object StartTabPlanner {
    fun choose(hasSavedTracks: Boolean): InitialAppTab {
        return if (hasSavedTracks) InitialAppTab.PLAYLISTS else InitialAppTab.LOCAL
    }
}

package com.slowcore.nativo.ui

import androidx.annotation.DrawableRes
import com.slowcore.nativo.R

/**
 * As 4 abas de baixo, na ordem do app antigo (docs/design.md §9.1):
 * Player é para ouvir, Playlists guarda as músicas, Estúdio mexe no som e Online abre os sites.
 */
enum class AppTab(
    val label: String,
    @DrawableRes val icon: Int,
    val emptyTitle: String,
    val emptyText: String,
) {
    Player(
        label = "Player",
        icon = R.drawable.ic_tab_player,
        emptyTitle = "Nada tocando ainda",
        emptyText = "Escolha músicas do celular para ouvir com o motor de som nativo.",
    ),
    Playlists(
        label = "Playlists",
        icon = R.drawable.ic_tab_playlists,
        emptyTitle = "Suas playlists vêm para cá",
        emptyText = "As músicas e playlists do app antigo serão trazidas para cá.",
    ),
    Studio(
        label = "Estúdio",
        icon = R.drawable.ic_tab_studio,
        emptyTitle = "Presets e ajustes",
        emptyText = "Os mesmos presets do app antigo, com o som igual, conferido por teste.",
    ),
    Online(
        label = "Online",
        icon = R.drawable.ic_tab_online,
        emptyTitle = "Sites de música",
        emptyText = "YouTube, YouTube Music, SoundCloud e Bandcamp abrem aqui.",
    ),
}

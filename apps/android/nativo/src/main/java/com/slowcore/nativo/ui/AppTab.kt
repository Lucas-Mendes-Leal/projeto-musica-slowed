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
        icon = R.drawable.ic_music_note,
        emptyTitle = "Nenhuma música tocando",
        emptyText = "Abra suas playlists ou escolha uma música do celular.",
    ),
    Playlists(
        label = "Playlists",
        icon = R.drawable.ic_tab_playlists,
        emptyTitle = "Nenhuma música no celular ainda",
        emptyText = "Adicione arquivos de música do celular ou baixe do YouTube. O app guarda uma cópia.",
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

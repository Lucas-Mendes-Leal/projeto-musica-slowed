package com.slowcore.nativo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.online.OnlineWeb
import com.slowcore.nativo.playback.PlayerConnection

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppScaffold() {
    var selected by rememberSaveable { mutableTabState() }
    val context = LocalContext.current
    val player = remember { PlayerConnection(context) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    val library = remember { MusicLibrary.get(context) }
    val tabs = rememberSaveableStateHolder() // a playlist aberta e o ponto da lista continuam ao trocar de aba
    // N5.6a: uma música por vez entre o tocador do app e o site; o site fica montado depois da primeira visita
    var onlineOpened by rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (selected == AppTab.Online) onlineOpened = true
    val nativePlaying = player.state.isPlaying
    LaunchedEffect(nativePlaying) { if (nativePlaying) OnlineWeb.pauseSite() }
    DisposableEffect(player) {
        OnlineWeb.onSitePlaying = { player.pause() }
        OnlineWeb.playerEffect = { player.state.effect }
        OnlineWeb.onSwitchTab = { tab ->
            selected = when (tab) {
                "playlists" -> AppTab.Playlists
                "studio", "editor" -> AppTab.Studio
                "online" -> AppTab.Online
                else -> AppTab.Player
            }
        }
        // N5.7d: a Bolha abriu o app direto na aba Online
        OnlineWeb.pendingTab?.let { tab ->
            OnlineWeb.pendingTab = null
            OnlineWeb.onSwitchTab?.invoke(tab)
        }
        onDispose {
            OnlineWeb.onSitePlaying = null
            OnlineWeb.onSwitchTab = null
            OnlineWeb.playerEffect = null
        }
    }
    Scaffold(
        containerColor = StudioColors.Bg,
        bottomBar = {
            Column {
                HorizontalDivider(color = StudioColors.Border, thickness = 1.dp)
                NavigationBar(containerColor = StudioColors.Card, tonalElevation = 0.dp) {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == selected,
                            onClick = { selected = tab },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = { Text(tab.label, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = StudioColors.VioletLight,
                                selectedTextColor = StudioColors.VioletLight,
                                indicatorColor = StudioColors.Violet.copy(alpha = 0.22f),
                                unselectedIconColor = StudioColors.Muted,
                                unselectedTextColor = StudioColors.Muted,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(), // a lista termina em cima do teclado
        ) {
            val tab = selected
            if (onlineOpened) OnlineScreen(visible = tab == AppTab.Online)
            tabs.SaveableStateProvider(tab.name) {
                when (tab) {
                    AppTab.Player -> Column {
                        BubbleBar()
                        Box(Modifier.weight(1f)) { PlayerScreen(player, library, onOpenPlaylists = { selected = AppTab.Playlists }, onOpenStudio = { selected = AppTab.Studio }) }
                    }
                    AppTab.Playlists -> Column {
                        if (!WindowInsets.isImeVisible) BubbleBar()
                        Box(Modifier.weight(1f)) { LibraryScreen(library, player) }
                        // com o teclado aberto, o lugar é dos resultados da busca
                        if (!WindowInsets.isImeVisible) MiniPlayer(player, onOpen = { selected = AppTab.Player })
                    }
                    AppTab.Studio -> Column {
                        if (!WindowInsets.isImeVisible) BubbleBar()
                        Box(Modifier.weight(1f)) { StudioScreen(player, library, onOpenPlaylists = { selected = AppTab.Playlists }) }
                        if (!WindowInsets.isImeVisible) MiniPlayer(player, onOpen = { selected = AppTab.Player })
                    }
                    AppTab.Online -> Unit // a página fica fora, em OnlineScreen
                }
            }
        }
    }
    SharedLinkSheets(onTab = { selected = it })
    SiteAddToPlaylistSheet(library)
}

private fun mutableTabState() = androidx.compose.runtime.mutableStateOf(AppTab.Player)

/** Tela vazia no padrão do app (docs/design.md §9.3): ícone em caixa violeta, título e frase. */
@Composable
private fun EmptyState(tab: AppTab) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "SlowCore Nativo",
            color = StudioColors.Muted,
            fontSize = 13.sp,
            letterSpacing = 1.sp,
        )
        Spacer(Modifier.height(20.dp))
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(StudioColors.Violet.copy(alpha = 0.18f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(tab.icon),
                contentDescription = null,
                tint = StudioColors.VioletLight,
                modifier = Modifier.size(32.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = tab.emptyTitle,
            color = StudioColors.Text,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = tab.emptyText,
            color = StudioColors.Muted,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Surface(
            color = StudioColors.Card,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, StudioColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Versão de construção (Fase 18). O app antigo continua instalado e funcionando.",
                color = StudioColors.Muted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

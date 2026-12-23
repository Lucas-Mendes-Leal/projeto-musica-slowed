package com.slowcore.nativo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.online.OnlineWeb
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.ui.backdrop.PlayerBackdrop
import com.slowcore.nativo.ui.backdrop.PlayerPet
import com.slowcore.nativo.ui.backdrop.petTouch
import com.slowcore.nativo.ui.backdrop.rememberPlayerScene
import com.slowcore.studio.playlist.PersonalPlaylistManager

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppScaffold() {
    val context = LocalContext.current
    var selected by rememberSaveable {
        val hasTracks = PersonalPlaylistManager.getStore(context).list().isNotEmpty()
        mutableStateOf(StartTab.choose(PlayerConnection.isPlayingNow, OnlineWeb.isPlaying, hasTracks))
    }
    val player = remember { PlayerConnection(context) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    val library = remember { MusicLibrary.get(context) }
    val tabs = rememberSaveableStateHolder() // a playlist aberta e o ponto da lista continuam ao trocar de aba
    // N5.6a: uma música por vez entre o tocador do app e o site; o site fica montado depois da primeira visita
    var onlineOpened by rememberSaveable { mutableStateOf(false) }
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
    // N7.2b: a letra em tela cheia tira as barras do app; sair do Player fecha
    var stageOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(selected) { if (selected != AppTab.Player) stageOpen = false }
    val stage = stageOpen && selected == AppTab.Player && player.state.hasQueue
    Scaffold(
        containerColor = StudioColors.Bg,
        bottomBar = {
            if (!stage) Column {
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
        // N7.2: o fundo do Player vai até o topo da tela, atrás do relógio e da barra da Bolha
        var playerCovered by remember { mutableStateOf(false) }
        val scene = if (selected == AppTab.Player && player.state.hasQueue) rememberPlayerScene(player.state, { player.time }, covered = playerCovered, favorite = library.isFavorite(player.state.currentUri)) else null
        // a cena ocupa o lugar do botão do efeito, que sobe para a linha da Bolha (N7.4)
        val effectOnTop = (scene?.scenic == true || scene?.pet != null) && LocalConfiguration.current.let { it.screenHeightDp >= it.screenWidthDp || it.screenHeightDp >= 640 }
        if (scene != null) PlayerBackdrop(scene, Modifier.fillMaxSize().padding(bottom = if (stage) 0.dp else padding.calculateBottomPadding()))
        // os versos apagados precisam de um fundo mais escuro
        if (stage) Spacer(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (scene?.busy == true) 0.6f else 0.4f)))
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
                    AppTab.Player -> Column(Modifier.petTouch(scene.takeUnless { stage })) {
                        if (!stage) BubbleBar {
                            if (effectOnTop) {
                                Box(Modifier.weight(1f)) { EffectButton(player.state) { selected = AppTab.Studio } }
                                Spacer(Modifier.width(8.dp))
                            }
                        }
                        Box(Modifier.weight(1f)) { PlayerScreen(player, library, scene, stage, effectOnTop, onStage = { stageOpen = it }, onOpenPlaylists = { selected = AppTab.Playlists }, onOpenStudio = { selected = AppTab.Studio }, onCovered = { playerCovered = it }) }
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
        if (scene != null && !stage) PlayerPet(scene, Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()))
    }
    SharedLinkSheets(onTab = { selected = it })
    SiteAddToPlaylistSheet(library)
}

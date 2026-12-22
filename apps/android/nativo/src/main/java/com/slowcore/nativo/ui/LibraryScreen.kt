package com.slowcore.nativo.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.download.Downloads
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.LibrarySearch
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.playback.PlayerConnection

/** A aba Playlists (N5.2c): "Todas as músicas", Favoritas e as criadas; tocar numa abre as músicas dela. */
@Composable
fun LibraryScreen(library: MusicLibrary, player: PlayerConnection) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var discovering by rememberSaveable { mutableStateOf(false) }
    var downloading by rememberSaveable { mutableStateOf(false) }
    // guardado: com pouca memória, o Android pode fechar o app enquanto o seletor está aberto
    var importTo by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        library.import(uris, importTo)
    }
    val pick = { playlistId: String? ->
        importTo = playlistId
        picker.launch(AUDIO_TYPES)
    }
    val grid = rememberLazyGridState()

    val tracks = library.tracks ?: return // lendo do disco: uma fração de segundo, sem piscar a tela vazia
    val playlists = library.playlists
    val favorites = remember(playlists) { playlists.firstOrNull { it.isFavorites }?.tracks.orEmpty().mapTo(HashSet()) { it.id } }
    val all = remember(tracks) { Collection.all(tracks) }
    // uma playlist que acabou de ser excluída volta sozinha para a lista
    val detail = if (opened == Collection.ALL) all else playlists.firstOrNull { it.id == opened }?.let(Collection::of)

    // N5.5a: as partes da aba e o "+", no alto das duas
    val header: @Composable () -> Unit = {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTabs(listOf("Playlists", "Descobrir"), if (discovering) 1 else 0, Modifier.weight(1f)) { discovering = it == 1 }
            IconButton(
                onClick = { adding = true },
                colors = IconButtonDefaults.iconButtonColors(containerColor = StudioColors.Violet, contentColor = Color.White),
                modifier = Modifier.size(48.dp),
            ) { Icon(painterResource(R.drawable.ic_add), "Nova playlist ou música") }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (library.importing > 0) ImportingRow(library.importing)
        if (Downloads.status.busy) DownloadRow(Downloads.status, onOpen = { downloading = true })
        when {
            detail != null -> {
                BackHandler { opened = null }
                key(detail.id) {
                    PlaylistDetail(detail, library, player, onBack = { opened = null }, onPick = { pick(detail.playlist?.id) }, onEdit = { editor = detail.id }, favorites)
                }
            }
            tracks.isEmpty() && playlists.all { it.isFavorites } -> EmptyMessage(
                icon = AppTab.Playlists.icon,
                title = AppTab.Playlists.emptyTitle,
                text = AppTab.Playlists.emptyText,
                action = "Adicionar do celular",
                enabled = library.importing == 0,
                onAction = { pick(null) },
                secondary = {
                    Spacer(Modifier.height(8.dp))
                    SmallButton("Baixar do YouTube", icon = R.drawable.ic_download) { downloading = true }
                    // N6.1c: quem vem do app antigo começa por aqui, e com a biblioteca vazia não há a parte Descobrir
                    Spacer(Modifier.height(24.dp))
                    OldAppCard()
                },
            )
            discovering -> {
                BackHandler { discovering = false }
                DiscoverScreen(tracks, favorites, library, player, header)
            }
            else -> Collections(
                listOf(all) + playlists.map(Collection::of),
                favorites,
                library,
                player,
                grid,
                query,
                onQuery = { query = it },
                header,
                onOpen = { opened = it },
                onEdit = { editor = it },
                onPlay = { player.playTracks(it.tracks, effect = it.effect) },
            )
        }
    }

    if (adding) {
        Sheet("Adicionar", onDismiss = { adding = false }) {
            OptionRow(R.drawable.ic_tab_playlists, "Nova playlist", "Com nome, cor e capa") {
                adding = false
                editor = NEW_PLAYLIST
            }
            OptionRow(R.drawable.ic_folder, "Adicionar do celular", "O app guarda uma cópia da música") {
                adding = false
                pick(null)
            }
            OptionRow(R.drawable.ic_download, "Baixar do YouTube", "Com o link do vídeo") {
                adding = false
                downloading = true
            }
        }
    }
    if (downloading) DownloadSheet(library, onDismiss = { downloading = false })
    editor?.let { id ->
        val editing = playlists.firstOrNull { it.id == id }
        if (id == NEW_PLAYLIST || editing != null) {
            PlaylistForm(
                editing,
                tracks,
                library,
                // a playlist nova já abre, para escolher as músicas dela
                onSaved = { saved ->
                    editor = null
                    if (id == NEW_PLAYLIST) opened = saved
                },
                onDismiss = { editor = null },
            )
        }
    }
}

private const val NEW_PLAYLIST = "new"

@Composable
private fun Collections(
    collections: List<Collection>,
    favorites: Set<String>,
    library: MusicLibrary,
    player: PlayerConnection,
    state: LazyGridState,
    query: String,
    onQuery: (String) -> Unit,
    header: @Composable () -> Unit,
    onOpen: (String) -> Unit,
    onEdit: (String) -> Unit,
    onPlay: (Collection) -> Unit,
) {
    val asGrid = library.asGrid
    val tracks = collections[0].tracks // "Todas as músicas"
    val search = remember(query) { LibrarySearch.Query(query) }
    // na busca: as playlists com o nome ou com uma música encontrada e, embaixo, as músicas, como no app antigo
    val shown = remember(collections, search) { if (search.isEmpty) collections else collections.filter { it.playlist?.let(search::matches) == true } }
    val found = remember(tracks, search) { if (search.isEmpty) emptyList() else tracks.filter(search::matches) }
    val currentUri by remember(player) { derivedStateOf { player.state.currentUri } }
    var actionsFor by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(query.isNotEmpty()) { onQuery("") }
    val focus = LocalFocusManager.current
    LazyVerticalGrid(
        // em pé: 2 capas por linha ou 1 linha de lista; deitado, cabem mais
        columns = GridCells.Adaptive(if (asGrid) 150.dp else 300.dp),
        state = state,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
        item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tracks.isEmpty()) Spacer(Modifier.weight(1f)) else SearchField(query, "Buscar na biblioteca", Modifier.weight(1f), onQuery)
                SmallButton(
                    if (asGrid) "Lista" else "Capas",
                    icon = if (asGrid) R.drawable.ic_list else R.drawable.ic_grid,
                    spoken = if (asGrid) "Ver como lista" else "Ver como capas",
                ) { library.showAsGrid(!asGrid) }
            }
        }
        items(shown, key = { it.id }) { collection ->
            CollectionCard(collection, asGrid, onOpen = { onOpen(collection.id) }, onEdit = { onEdit(collection.id) }, onPlay = {
                focus.clearFocus()
                onPlay(collection)
            })
        }
        if (!search.isEmpty) {
            item(key = "found", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    if (found.isEmpty()) LibrarySearch.nothingFound(query) else "Músicas encontradas (${found.size})",
                    color = StudioColors.Muted,
                    fontSize = 14.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            items(found.size, key = { "track-${found[it].id}" }, span = { GridItemSpan(maxLineSpan) }) { i ->
                val track = found[i]
                TrackRow(track, track.uri == currentUri, track.id in favorites, onPlay = { player.playTracks(found, i) }, onMore = { actionsFor = track.id })
            }
        }
    }
    tracks.firstOrNull { it.id == actionsFor }?.let { track ->
        TrackActions(track, track.id in favorites, playlistId = null, library, player, onDismiss = { actionsFor = null })
    }
}

@Composable
private fun CollectionCard(collection: Collection, asGrid: Boolean, onOpen: () -> Unit, onEdit: () -> Unit, onPlay: () -> Unit) {
    val border = if (collection.playlist == null || collection.playlist.isFavorites) StudioColors.Border else collection.color.copy(alpha = 0.35f)
    Surface(color = StudioColors.Card, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, border)) {
        val open = Modifier.clickable(onClickLabel = "abrir", role = Role.Button, onClick = onOpen)
        if (asGrid) {
            Column {
                Column(open.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaylistCover(collection, Modifier.fillMaxWidth())
                    CardText(collection)
                }
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    CardButtons(collection, onEdit, onPlay)
                }
            }
        } else {
            Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    open
                        .weight(1f)
                        .heightIn(min = 72.dp)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlaylistCover(collection, Modifier.size(56.dp))
                    CardText(collection)
                }
                CardButtons(collection, onEdit, onPlay)
            }
        }
    }
}

@Composable
private fun CardText(collection: Collection) = Column {
    Text(collection.name, color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(LibraryFormat.count(collection.tracks.size), color = StudioColors.Muted, fontSize = 13.sp)
    collection.playlist?.effectLabel?.let {
        Text(it, color = StudioColors.VioletLight, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CardButtons(collection: Collection, onEdit: () -> Unit, onPlay: () -> Unit) {
    if (collection.playlist != null) {
        IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_edit), "Editar ${collection.name}", tint = StudioColors.Muted, modifier = Modifier.size(20.dp))
        }
    }
    IconButton(
        onClick = onPlay,
        enabled = collection.tracks.isNotEmpty(),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = StudioColors.Violet,
            contentColor = Color.White,
            disabledContainerColor = StudioColors.Violet.copy(alpha = 0.3f),
            disabledContentColor = Color.White.copy(alpha = 0.4f),
        ),
        modifier = Modifier.size(48.dp).padding(2.dp),
    ) { Icon(painterResource(R.drawable.ic_play), "Tocar ${collection.name}") }
}

@Composable
private fun ImportingRow(count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), color = StudioColors.VioletLight, strokeWidth = 2.dp)
        Text(LibraryFormat.importing(count), color = StudioColors.Text, fontSize = 14.sp)
    }
}
